//! A small engine for only the keyboard's two networks.
use nn::*;
use std::fs;

const P: usize = 16; // outputs per panel

/// `y = x · W`. Quantized weights lie in panels of 16 outputs, `group` inputs next to each other.
struct Mat {
    n_in: usize,
    n_out: usize,
    f: Vec<f32>, // [in][out], or empty
    q: Vec<i8>,
    group: usize,
    out_scale: Vec<f32>,
    in_scale: Vec<f32>,
}

#[cfg(target_arch = "aarch64")]
fn group_size() -> usize { if std::arch::is_aarch64_feature_detected!("i8mm") && std::env::var("NOI8MM").is_err() { 8 } else { 4 } }
#[cfg(not(target_arch = "aarch64"))]
fn group_size() -> usize { 4 }

impl Mat {
    fn float(n_in: usize, n_out: usize, f: Vec<f32>) -> Mat {
        assert_eq!(f.len(), n_in * n_out);
        Mat { n_in, n_out, f, q: vec![], group: 0, out_scale: vec![], in_scale: vec![] }
    }
    /// `at(i, o)` is the weight from input i to output o.
    fn int8(n_in: usize, n_out: usize, at: impl Fn(usize, usize) -> i8, out_scale: Vec<f32>, in_scale: Vec<f32>) -> Mat {
        if std::env::var("FLOAT").is_ok() {
            let mut f = vec![0f32; n_in * n_out];
            for i in 0..n_in { for o in 0..n_out { f[i * n_out + o] = at(i, o) as f32 * out_scale.get(o).unwrap_or(&1.0) * in_scale.get(i).unwrap_or(&1.0); } }
            return Mat::float(n_in, n_out, f);
        }
        let g = group_size();
        assert_eq!(n_in % g, 0);
        let mut q = vec![0i8; n_out.div_ceil(P) * P * n_in];
        for o in 0..n_out {
            for i in 0..n_in {
                let w = at(i, o);
                q[(o / P) * P * n_in + (i / g) * P * g + (o % P) * g + i % g] = w;
            }
        }
        Mat { n_in, n_out, f: vec![], q, group: g, out_scale, in_scale }
    }
    /// The weights of one output: the embedding, when input and output share it.
    fn output(&self, o: usize, y: &mut [f32]) {
        if !self.f.is_empty() { for i in 0..self.n_in { y[i] = self.f[i * self.n_out + o]; } return; }
        let g = self.group;
        for i in 0..self.n_in { y[i] = self.q[(o / P) * P * self.n_in + (i / g) * P * g + (o % P) * g + i % g] as f32 * self.out_scale[o]; }
    }
    fn run(&self, x: &[f32], y: &mut Vec<f32>) {
        let rows = x.len() / self.n_in;
        y.clear();
        y.resize(rows * self.n_out, 0.0);
        if !self.f.is_empty() {
            unsafe {
                gemm::gemm(rows, self.n_out, self.n_in, y.as_mut_ptr(), 1, self.n_out as isize, false,
                    x.as_ptr(), 1, self.n_in as isize, self.f.as_ptr(), 1, self.n_out as isize,
                    0.0, 1.0, false, false, false, gemm::Parallelism::None);
            }
            return;
        }
        // Each row gets scales of its own, so what else is in a run never changes a score, and one for every
        // BLOCK inputs, so one big value costs precision only next to it.
        let block = std::env::var("BLOCK").map_or(128, |b| b.parse().unwrap()).min(self.n_in);
        let blocks = self.n_in.div_ceil(block);
        let mut xq = vec![0i8; x.len()];
        let mut scales = vec![0f32; rows * blocks];
        let mut t = vec![0f32; self.n_in];
        for r in 0..rows {
            let row = &x[r * self.n_in..][..self.n_in];
            if self.in_scale.is_empty() { t.copy_from_slice(row); } else { for ((t, x), s) in t.iter_mut().zip(row).zip(&self.in_scale) { *t = x * s; } }
            for ((t, q), s) in t.chunks(block).zip(xq[r * self.n_in..][..self.n_in].chunks_mut(block)).zip(&mut scales[r * blocks..]) {
                let mut lanes = [0f32; 16];
                for c in t.chunks_exact(16) { for (l, v) in lanes.iter_mut().zip(c) { let v = v.abs(); *l = if v > *l { v } else { *l }; } }
                let top = lanes.iter().fold(1e-12f32, |a, &b| a.max(b));
                let k = 127.0 / top;
                *s = top / 127.0;
                for (q, v) in q.iter_mut().zip(t) { *q = (v * k + 12582912.0).to_bits() as u8 as i8; }
            }
        }
        let panels = self.n_out.div_ceil(P);
        let mut acc = [[0i32; P]; 4];
        for p in 0..panels {
            let wide = P.min(self.n_out - p * P);
            let mut r = 0;
            while r < rows {
                let n = 4.min(rows - r);
                let mut sum = [[0f32; P]; 4];
                for b in 0..blocks {
                    let len = block.min(self.n_in - b * block);
                    let w = &self.q[(p * self.n_in + b * block) * P..][..len * P];
                    unsafe { kernel(&xq[r * self.n_in + b * block..], n, self.n_in, len, w, self.group, &mut acc); }
                    for k in 0..n { let s = scales[(r + k) * blocks + b]; for (y, a) in sum[k].iter_mut().zip(&acc[k]) { *y += *a as f32 * s; } }
                }
                for k in 0..n {
                    let out = &mut y[(r + k) * self.n_out + p * P..][..wide];
                    if self.out_scale.is_empty() { out.copy_from_slice(&sum[k][..wide]); }
                    else { for ((o, a), s) in out.iter_mut().zip(&sum[k]).zip(&self.out_scale[p * P..]) { *o = a * s; } }
                }
                r += n;
            }
        }
    }
}

#[cfg(target_arch = "x86_64")]
#[target_feature(enable = "avx512f,avx512bw,avx512vnni")]
unsafe fn vnni(x: &[i8], n: usize, stride: usize, len: usize, w: &[i8], out: &mut [[i32; P]; 4]) {
    use std::arch::x86_64::*;
    let mut acc = [_mm512_setzero_si512(); 4];
    let mut all = _mm512_setzero_si512();
    let ones = _mm512_set1_epi8(1);
    let flip = _mm512_set1_epi8(-128);
    for g in 0..len / 4 {
        let w = _mm512_loadu_si512(w.as_ptr().add(g * 64) as *const _);
        all = _mm512_dpbusd_epi32(all, ones, w);
        for r in 0..n {
            let v = _mm512_set1_epi32((x.as_ptr().add(r * stride + g * 4) as *const i32).read_unaligned());
            acc[r] = _mm512_dpbusd_epi32(acc[r], _mm512_xor_si512(v, flip), w);
        }
    }
    let less = _mm512_slli_epi32(all, 7);
    for r in 0..n { _mm512_storeu_si512(out[r].as_mut_ptr() as *mut _, _mm512_sub_epi32(acc[r], less)); }
}
#[cfg(target_arch = "x86_64")]
unsafe fn kernel(x: &[i8], n: usize, stride: usize, len: usize, w: &[i8], group: usize, out: &mut [[i32; P]; 4]) {
    if std::is_x86_feature_detected!("avx512vnni") { return vnni(x, n, stride, len, w, out); }
    plain(x, n, stride, len, w, group, out)
}
#[allow(dead_code)]
fn plain(x: &[i8], n: usize, stride: usize, len: usize, w: &[i8], group: usize, out: &mut [[i32; P]; 4]) {
    for r in 0..n {
        out[r] = [0; P];
        for g in 0..len / group { for o in 0..P { for i in 0..group {
            out[r][o] += x[r * stride + g * group + i] as i32 * w[g * P * group + o * group + i] as i32;
        } } }
    }
}

#[cfg(target_arch = "aarch64")]
unsafe fn kernel(x: &[i8], n: usize, stride: usize, len: usize, w: &[i8], group: usize, out: &mut [[i32; P]; 4]) {
    if group == 8 { return mm(x, n, stride, len, w, out); }
    if std::arch::is_aarch64_feature_detected!("dotprod") { return dot(x, n, stride, len, w, out); }
    plain(x, n, stride, len, w, group, out)
}
#[cfg(target_arch = "aarch64")]
#[target_feature(enable = "neon,dotprod")]
unsafe fn dot(x: &[i8], n: usize, stride: usize, len: usize, w: &[i8], out: &mut [[i32; P]; 4]) {
    use std::arch::aarch64::*;
    use std::arch::asm;
    let mut acc = [[vdupq_n_s32(0); 4]; 4];
    for g in 0..len / 4 {
        let w = vld1q_s8_x4(w.as_ptr().add(g * 64));
        let w = [w.0, w.1, w.2, w.3];
        for r in 0..n {
            let v = vdupq_n_s32((x.as_ptr().add(r * stride + g * 4) as *const i32).read_unaligned());
            for k in 0..4 {
                asm!("sdot {a:v}.4s, {b:v}.16b, {c:v}.16b", a = inout(vreg) acc[r][k], b = in(vreg) w[k], c = in(vreg) v, options(pure, nomem, nostack));
            }
        }
    }
    for r in 0..n { for k in 0..4 { vst1q_s32(out[r].as_mut_ptr().add(4 * k), acc[r][k]); } }
}
#[cfg(target_arch = "aarch64")]
#[target_feature(enable = "neon,i8mm")]
unsafe fn mm(x: &[i8], n: usize, stride: usize, len: usize, w: &[i8], out: &mut [[i32; P]; 4]) {
    if n > 2 { mm_rows::<2>(x, n, stride, len, w, out) } else { mm_rows::<1>(x, n, stride, len, w, out) }
}
#[cfg(target_arch = "aarch64")]
#[target_feature(enable = "neon,i8mm")]
unsafe fn mm_rows<const PAIRS: usize>(x: &[i8], n: usize, stride: usize, len: usize, w: &[i8], out: &mut [[i32; P]; 4]) {
    use std::arch::aarch64::*;
    use std::arch::asm;
    let mut acc = [[vdupq_n_s32(0); 8]; PAIRS];
    let row = |r: usize| x.as_ptr().add(r.min(n - 1) * stride); // an odd last row is done twice
    for g in 0..len / 8 {
        let mut v = [vdupq_n_s8(0); PAIRS];
        for p in 0..PAIRS { v[p] = vcombine_s8(vld1_s8(row(2 * p).add(g * 8)), vld1_s8(row(2 * p + 1).add(g * 8))); }
        for k in 0..8 {
            let w = vld1q_s8(w.as_ptr().add(g * 128 + k * 16));
            for p in 0..PAIRS {
                asm!("smmla {a:v}.4s, {b:v}.16b, {c:v}.16b", a = inout(vreg) acc[p][k], b = in(vreg) v[p], c = in(vreg) w, options(pure, nomem, nostack));
            }
        }
    }
    for p in 0..PAIRS { for k in 0..8 {
        vst1_s32(out[2 * p].as_mut_ptr().add(2 * k), vget_low_s32(acc[p][k]));
        vst1_s32(out[2 * p + 1].as_mut_ptr().add(2 * k), vget_high_s32(acc[p][k]));
    } }
}

#[inline(always)]
fn exp(x: f32) -> f32 {
    let x = if x < -87.0 { -87.0 } else if x > 88.0 { 88.0 } else { x };
    let shifted = x * std::f32::consts::LOG2_E + 12582912.0;
    let n = shifted - 12582912.0;
    let r = x - n * 0.693359375 + n * 2.12194440e-4;
    let p = 1.0 + r * (1.0 + r * (0.5 + r * (0.166666667 + r * (0.0416666667 + r * (0.00833333333 + r * 0.00138888889)))));
    p * f32::from_bits((shifted.to_bits() << 23).wrapping_add(0x3f80_0000))
}
#[inline(always)]
fn erf(x: f32) -> f32 {
    let a = x.abs();
    let t = 1.0 / (1.0 + 0.3275911 * a);
    let y = 1.0 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * exp(-a * a);
    if x < 0.0 { -y } else { y }
}
fn gelu_erf(v: &mut [f32]) { for x in v { *x *= 0.5 * (1.0 + erf(*x * std::f32::consts::FRAC_1_SQRT_2)); } }
fn gelu_tanh(v: &mut [f32]) {
    for x in v {
        let i = 0.7978845608 * (*x + 0.044715 * *x * *x * *x);
        *x *= 1.0 - 1.0 / (1.0 + exp(2.0 * i)); // half of 1 + tanh
    }
}
#[inline(always)]
fn dot8(a: &[f32], b: &[f32]) -> f32 {
    let mut s = [0f32; 16];
    let (x, y) = (a.chunks_exact(16), b.chunks_exact(16));
    let rest: f32 = x.remainder().iter().zip(y.remainder()).map(|(p, q)| p * q).sum();
    for (p, q) in x.zip(y) { for k in 0..16 { s[k] += p[k] * q[k]; } }
    s.iter().sum::<f32>() + rest
}
fn sum16(a: &[f32]) -> f32 {
    let mut s = [0f32; 16];
    let c = a.chunks_exact(16);
    let rest: f32 = c.remainder().iter().sum();
    for p in c { for k in 0..16 { s[k] += p[k]; } }
    s.iter().sum::<f32>() + rest
}
struct Norm { w: Vec<f32>, b: Vec<f32> }
impl Norm {
    fn run(&self, x: &[f32], y: &mut Vec<f32>) {
        let d = self.w.len();
        y.clear();
        y.extend_from_slice(x);
        for row in y.chunks_exact_mut(d) {
            let mean = sum16(row) / d as f32;
            for v in row.iter_mut() { *v -= mean; }
            let k = 1.0 / (dot8(row, row) / d as f32 + 1e-5).sqrt();
            if self.b.is_empty() { for (v, w) in row.iter_mut().zip(&self.w) { *v *= k * w; } }
            else { for ((v, w), b) in row.iter_mut().zip(&self.w).zip(&self.b) { *v = *v * k * w + b; } }
        }
    }
}
/// Turns logits into the log of a chance for the wanted numbers.
fn log_softmax_at(l: &[f32], wanted: impl Iterator<Item = usize>) -> Vec<f32> {
    let mut m = [f32::MIN; 16];
    for c in l.chunks_exact(16) { for k in 0..16 { m[k] = if c[k] > m[k] { c[k] } else { m[k] }; } }
    let top = l.chunks_exact(16).remainder().iter().chain(&m).fold(f32::MIN, |a, &b| a.max(b));
    let mut s = [0f32; 16];
    for c in l.chunks_exact(16) { for k in 0..16 { s[k] += exp(c[k] - top); } }
    let all = s.iter().sum::<f32>() + l.chunks_exact(16).remainder().iter().map(|&x| exp(x - top)).sum::<f32>();
    wanted.map(|i| l[i] - top - all.ln()).collect()
}

/// One head of one row of attention over the keys that `sees` allows.
#[inline(always)]
fn attend(q: &[f32], keys: &[&[f32]], values: &[&[f32]], scale: f32, share: &mut Vec<f32>, y: &mut [f32]) {
    share.clear();
    for k in keys { share.push(dot8(q, k) * scale); }
    let top = share.iter().fold(f32::MIN, |a, &b| a.max(b));
    let mut sum = 0.0;
    for s in share.iter_mut() { *s = exp(*s - top); sum += *s; }
    y.fill(0.0);
    for (s, v) in share.iter().zip(values) { let s = s / sum; for (y, v) in y.iter_mut().zip(*v) { *y += s * v; } }
}

struct Reader { b: Vec<u8>, at: usize }
impl Reader {
    fn int(&mut self) -> usize { let v = u32::from_le_bytes(self.b[self.at..self.at + 4].try_into().unwrap()); self.at += 4; v as usize }
    fn f(&mut self, n: usize) -> Vec<f32> { let v = self.b[self.at..self.at + 4 * n].chunks_exact(4).map(|c| f32::from_le_bytes(c.try_into().unwrap())).collect(); self.at += 4 * n; v }
    fn i8(&mut self, n: usize) -> &[i8] { let s = &self.b[self.at..self.at + n]; self.at += n; unsafe { std::slice::from_raw_parts(s.as_ptr() as *const i8, n) } }
    /// kind 0 float, 1 half, 2 int8 with a scale per output; [in][out]
    fn mat(&mut self) -> Mat {
        let (kind, i, o) = (self.int(), self.int(), self.int());
        match kind {
            0 => { let f = self.f(i * o); Mat::float(i, o, f) }
            1 => {
                let v = self.b[self.at..self.at + 2 * i * o].chunks_exact(2).map(|c| half(u16::from_le_bytes(c.try_into().unwrap()))).collect();
                self.at += 2 * i * o; Mat::float(i, o, v)
            }
            _ => { let s = self.f(o); let w = self.i8(i * o); Mat::int8(i, o, |a, b| w[a * o + b], s, vec![]) }
        }
    }
}
fn half(h: u16) -> f32 {
    let (s, e, m) = ((h as u32 & 0x8000) << 16, (h as u32 >> 10) & 31, h as u32 & 1023);
    if e == 0 { let v = m as f32 * 5.9604645e-8; return if s != 0 { -v } else { v }; }
    f32::from_bits(s | ((e + 112) << 23) | (m << 13))
}

struct Block { n1: Option<Norm>, q: Mat, k: Mat, v: Mat, o: Mat, n2: Norm, up: Mat, down: Mat }
struct Select { turns: Vec<f32>, emb: Mat, bias: Vec<f32>, base: Vec<f32>, tone: Vec<f32>, kind: Vec<f32>, n0: Norm, blocks: Vec<Block>, last: Norm, dense: Mat, head: Norm }
const D: usize = 512;
const H: usize = 8;
const HD: usize = 64;

fn pick(x: &[f32], rows: &[usize]) -> Vec<f32> { rows.iter().flat_map(|&r| x[r * D..][..D].iter().copied()).collect() }

impl Select {
    fn open(path: &str) -> Select {
        let mut r = Reader { b: fs::read(path).unwrap(), at: 0 };
        let n = |r: &mut Reader| Norm { w: r.f(D), b: vec![] };
        let turns = r.f(HD / 2);
        let emb = r.mat();
        let bias = r.f(emb.n_out);
        let (base, tone, kind) = (r.f(418 * D), r.f(6 * D), r.f(3 * D));
        let n0 = n(&mut r);
        let blocks = (0..8).map(|l| Block {
            n1: if l == 0 { None } else { Some(n(&mut r)) },
            q: r.mat(), k: r.mat(), v: r.mat(), o: r.mat(), n2: n(&mut r), up: r.mat(), down: r.mat(),
        }).collect();
        let (last, dense, head) = (n(&mut r), r.mat(), n(&mut r));
        assert_eq!(r.at, r.b.len());
        Select { turns, emb, bias, base, tone, kind, n0, blocks, last, dense, head }
    }
    fn run(&self, i: &Input) -> Vec<f32> {
        let g = |n: &str| get(i, n).i64();
        let (ids, bases, tones, types, pos, mask, asked) = (g("ids"), g("bases"), g("tones"), g("types"), g("positions"), get(i, "mask").u8(), g("proj_pos"));
        let l = ids.len();
        let mut e = vec![0f32; l * D];
        for t in 0..l {
            let y = &mut e[t * D..][..D];
            if types[t] == 1 { for k in 0..D { y[k] = self.base[bases[t] as usize * D + k] + self.tone[tones[t] as usize * D + k]; } }
            else { self.emb.output(ids[t] as usize, y); }
            for k in 0..D { y[k] += self.kind[types[t] as usize * D + k]; }
        }
        let mut x = vec![];
        self.n0.run(&e, &mut x);
        let sees: Vec<Vec<usize>> = (0..l).map(|t| (0..l).filter(|&o| mask[t * l + o] != 0).collect()).collect();
        let turn: Vec<(Vec<f32>, Vec<f32>)> = pos.iter().map(|&p| {
            (0..HD / 2).map(|k| { let a = p as f32 * self.turns[k]; (a.cos(), a.sin()) }).unzip()
        }).collect();
        let rotate = |v: &mut [f32]| for (t, row) in v.chunks_exact_mut(D).enumerate() {
            let (c, s) = &turn[t];
            for h in row.chunks_exact_mut(HD) {
                let (a, b) = h.split_at_mut(HD / 2);
                for k in 0..HD / 2 { let (p, q) = (a[k], b[k]); a[k] = p * c[k] - q * s[k]; b[k] = q * c[k] + p * s[k]; }
            }
        };
        let (mut h, mut q, mut k, mut v, mut y, mut share) = (vec![], vec![], vec![], vec![], vec![], vec![]);
        let every: Vec<usize> = (0..l).collect();
        let only: Vec<usize> = asked.iter().map(|&a| a as usize).collect();
        for (n, b) in self.blocks.iter().enumerate() {
            // After the last attention only the places that predict something matter.
            let rows = if n == 7 { &only } else { &every };
            match &b.n1 { Some(norm) => norm.run(&x, &mut h), None => { h.clear(); h.extend_from_slice(&x) } }
            b.q.run(&h, &mut q); b.k.run(&h, &mut k); b.v.run(&h, &mut v);
            rotate(&mut q); rotate(&mut k);
            let mut mixed = vec![0f32; rows.len() * D];
            for (at, &t) in rows.iter().enumerate() { for head in 0..H {
                let part = |m: &[f32], o: usize| -> *const [f32] { &m[o * D + head * HD..][..HD] };
                let keys: Vec<&[f32]> = sees[t].iter().map(|&o| unsafe { &*part(&k, o) }).collect();
                let values: Vec<&[f32]> = sees[t].iter().map(|&o| unsafe { &*part(&v, o) }).collect();
                attend(&q[t * D + head * HD..][..HD], &keys, &values, 0.125, &mut share, &mut mixed[at * D + head * HD..][..HD]);
            } }
            b.o.run(&mixed, &mut y);
            if n == 7 { x = pick(&x, rows); }
            for (x, y) in x.iter_mut().zip(&y) { *x += y; }
            b.n2.run(&x, &mut h);
            b.up.run(&h, &mut y);
            let half = b.down.n_in;
            let mut gated = vec![0f32; rows.len() * half];
            for (g, y) in gated.chunks_exact_mut(half).zip(y.chunks_exact_mut(2 * half)) {
                let (a, m) = y.split_at_mut(half);
                gelu_erf(a);
                for ((g, a), m) in g.iter_mut().zip(a).zip(m) { *g = *a * *m; }
            }
            b.down.run(&gated, &mut y);
            for (x, y) in x.iter_mut().zip(&y) { *x += y; }
        }
        self.last.run(&x, &mut h);
        self.dense.run(&h, &mut y);
        gelu_erf(&mut y);
        self.head.run(&y, &mut h);
        self.emb.run(&h, &mut y);
        let (nodes, ids) = (get(i, "target_node"), g("target_ids"));
        let width = nodes.dims[1];
        let mut scores = vec![0f32; nodes.dims[0]];
        let vocab = self.emb.n_out;
        for p in 0..only.len() {
            let l = &mut y[p * vocab..][..vocab];
            for (l, b) in l.iter_mut().zip(&self.bias) { *l += b; }
            let who: Vec<usize> = nodes.i64().iter().enumerate().filter(|(_, &n)| n as usize == p).map(|(w, _)| w).collect();
            for never in [0, 1, 2, 3, 5, 7] { l[never] = -1e30; } // not in the model's list of answers
            let s = log_softmax_at(l, who.iter().map(|&w| match ids[w] { 0 => 4, 1 => 6, t => t as usize + 6 }));
            for (w, s) in who.iter().zip(s) { scores[w / width] += s; }
        }
        scores
    }
}

struct TextBlock { n1: Norm, qkv: (Mat, Vec<f32>), proj: (Mat, Vec<f32>), n2: Norm, up: (Mat, Vec<f32>), down: (Mat, Vec<f32>) }
struct Text { emb: Mat, pos: Vec<f32>, last: Norm, blocks: Vec<TextBlock>, heads: usize, d: usize }
impl Text {
    /// BopoMola's own file, int8 with a scale per row.
    fn open(path: &str) -> Text {
        let mut r = Reader { b: fs::read(path).unwrap(), at: 8 };
        let h: Vec<usize> = (0..7).map(|_| r.int()).collect();
        let (layers, heads, d, ctx, vocab) = (h[2], h[3], h[4], h[5], h[6]);
        r.at = 256 + 4 * (vocab - 4);
        let w = r.i8(vocab * d).to_vec();
        let s = r.f(vocab);
        let emb = Mat::int8(d, vocab, |i, o| w[o * d + i], s, vec![]);
        let w = r.i8(ctx * d).to_vec();
        let s = r.f(ctx);
        let pos = w.iter().enumerate().map(|(i, &w)| w as f32 * s[i / d]).collect();
        let norm = |r: &mut Reader| Norm { w: r.f(d), b: r.f(d) };
        let mat = |r: &mut Reader, i: usize, o: usize| {
            let w = r.i8(i * o).to_vec();
            let s = r.f(i);
            (Mat::int8(i, o, |a, b| w[a * o + b], vec![], s), r.f(o))
        };
        let last = norm(&mut r);
        let blocks = (0..layers).map(|_| TextBlock {
            n1: norm(&mut r), qkv: mat(&mut r, d, 3 * d), proj: mat(&mut r, d, d),
            n2: norm(&mut r), up: mat(&mut r, d, 4 * d), down: mat(&mut r, 4 * d, d),
        }).collect();
        assert_eq!(r.at, r.b.len());
        Text { emb, pos, last, blocks, heads, d }
    }
    /// The text in front goes first and stays in `kept`; the sentences see it and themselves.
    fn pass(&self, ids: &[i64], n: usize, from: usize, kept: &mut Vec<Vec<f32>>, keep: bool) -> Vec<f32> {
        let (d, hd) = (self.d, self.d / self.heads);
        let mut x = vec![0f32; ids.len() * d];
        for (t, (&id, x)) in ids.iter().zip(x.chunks_exact_mut(d)).enumerate() {
            self.emb.output(id as usize, x);
            for (x, p) in x.iter_mut().zip(&self.pos[(from + t % n) * d..]) { *x += p; }
        }
        let scale = 1.0 / (hd as f32).sqrt();
        let (mut h, mut y, mut share) = (vec![], vec![], vec![]);
        for (b, block) in self.blocks.iter().enumerate() {
            let add = |x: &mut [f32], y: &[f32], bias: &[f32]| for (x, y) in x.chunks_exact_mut(d).zip(y.chunks_exact(d)) { for ((x, y), b) in x.iter_mut().zip(y).zip(bias) { *x += y + b; } };
            block.n1.run(&x, &mut h);
            block.qkv.0.run(&h, &mut y);
            for y in y.chunks_exact_mut(3 * d) { for (y, b) in y.iter_mut().zip(&block.qkv.1) { *y += b; } }
            if keep { kept.push(y.clone()); }
            let mut mixed = vec![0f32; x.len()];
            for t in 0..ids.len() {
                let start = t / n * n;
                for head in 0..self.heads {
                    let (mut keys, mut values): (Vec<&[f32]>, Vec<&[f32]>) = (vec![], vec![]);
                    let old = if keep { &[][..] } else { &kept[b][..] };
                    for row in old.chunks_exact(3 * d).chain(y[start * 3 * d..(t + 1) * 3 * d].chunks_exact(3 * d)) {
                        keys.push(&row[d + head * hd..][..hd]);
                        values.push(&row[2 * d + head * hd..][..hd]);
                    }
                    attend(&y[t * 3 * d + head * hd..][..hd], &keys, &values, scale, &mut share, &mut mixed[t * d + head * hd..][..hd]);
                }
            }
            let mut z = vec![];
            block.proj.0.run(&mixed, &mut z);
            add(&mut x, &z, &block.proj.1);
            block.n2.run(&x, &mut h);
            block.up.0.run(&h, &mut z);
            for z in z.chunks_exact_mut(4 * d) { for (z, b) in z.iter_mut().zip(&block.up.1) { *z += b; } }
            gelu_tanh(&mut z);
            let mut w = vec![];
            block.down.0.run(&z, &mut w);
            add(&mut x, &w, &block.down.1);
        }
        x
    }
    fn run(&self, i: &Input) -> Vec<f32> {
        let (pre, cand) = (get(i, "pre"), get(i, "cand"));
        let (p, n, d, v) = (pre.dims[1], cand.dims[1], self.d, self.emb.n_out);
        let cand = cand.i64();
        let mut kept = vec![];
        let front = self.pass(pre.i64(), p, 0, &mut kept, true);
        let (mut h, mut y) = (vec![], vec![]);
        self.last.run(&front[(p - 1) * d..], &mut h);
        self.emb.run(&h, &mut y);
        let mut s = log_softmax_at(&y, cand.chunks_exact(n).map(|c| c[0] as usize));
        if n > 1 {
            // The last character predicts nothing, so it is left out.
            let short: Vec<i64> = cand.chunks_exact(n).flat_map(|c| c[..n - 1].iter().copied()).collect();
            let x = self.pass(&short, n - 1, p, &mut kept, false);
            self.last.run(&x, &mut h);
            self.emb.run(&h, &mut y);
            for (k, l) in y.chunks_exact(v).enumerate() {
                let (row, at) = (k / (n - 1), k % (n - 1));
                s[row] += log_softmax_at(l, std::iter::once(cand[row * n + at + 1] as usize))[0];
            }
        }
        s.iter().map(|s| s / std::f32::consts::LN_10).collect()
    }
}

fn main() {
    main_loop("own", |path| {
        if path.ends_with(".sjtl") { let m = Text::open(path); return Box::new(move |i| m.run(i)); }
        let m = Select::open(path);
        Box::new(move |i| m.run(i))
    });
}
