//! The inner loop: up to [`ROWS`] rows of 8-bit inputs times one panel of weights.
//!
//! Every processor gets the fastest version it has. All give exactly the same sums.

/// Outputs in a panel.
pub const PANEL: usize = 16;
/// Inputs that lie next to each other for one output.
pub const GROUP: usize = 8;
/// Most rows in one call.
pub const ROWS: usize = 4;

pub type Sums = [[i32; PANEL]; ROWS];

/// `(x, rows, stride, length, weights, sums)`: row r is the `length` inputs from `x + r * stride`, `length` is
/// whole groups, and `weights` has `length * PANEL` bytes. No input is -128. Rows past `rows` in `sums` hold rubbish.
pub type Kernel = unsafe fn(*const i8, usize, usize, usize, *const i8, &mut Sums);

/// The fastest one here.
pub fn best() -> Kernel {
    use std::sync::OnceLock;
    static BEST: OnceLock<Kernel> = OnceLock::new();
    *BEST.get_or_init(|| all()[0].1)
}

/// The ones this processor can run, the fastest first.
pub fn all() -> Vec<(&'static str, Kernel)> {
    let mut kernels: Vec<(&'static str, Kernel)> = vec![];
    #[cfg(target_arch = "aarch64")]
    {
        use std::arch::is_aarch64_feature_detected;
        if is_aarch64_feature_detected!("i8mm") {
            kernels.push(("i8mm", arm::i8mm));
        }
        if is_aarch64_feature_detected!("dotprod") {
            kernels.push(("dotprod", arm::dotprod));
        }
        kernels.push(("neon", arm::neon));
    }
    #[cfg(target_arch = "x86_64")]
    {
        if is_x86_feature_detected!("avx512vnni") && is_x86_feature_detected!("avx512bw") {
            kernels.push(("avx512vnni", x86::vnni));
        }
        if is_x86_feature_detected!("avx2") {
            kernels.push(("avx2", x86::avx2));
        }
    }
    kernels.push(("plain", plain));
    kernels
}

unsafe fn plain(x: *const i8, rows: usize, stride: usize, length: usize, weights: *const i8, sums: &mut Sums) {
    for (row, sums) in sums[..rows].iter_mut().enumerate() {
        *sums = [0; PANEL];
        for group in 0..length / GROUP {
            for (output, sum) in sums.iter_mut().enumerate() {
                for i in 0..GROUP {
                    let x = *x.add(row * stride + group * GROUP + i) as i32;
                    *sum += x * *weights.add((group * PANEL + output) * GROUP + i) as i32;
                }
            }
        }
    }
}

#[cfg(target_arch = "aarch64")]
mod arm {
    use super::*;
    use std::arch::aarch64::*;
    use std::arch::asm;

    /// Two rows and two outputs per instruction, on phones since about 2021.
    #[target_feature(enable = "neon,i8mm")]
    pub unsafe fn i8mm(x: *const i8, rows: usize, stride: usize, length: usize, weights: *const i8, sums: &mut Sums) {
        if rows > 2 {
            pairs::<2>(x, rows, stride, length, weights, sums)
        } else {
            pairs::<1>(x, rows, stride, length, weights, sums)
        }
    }

    #[target_feature(enable = "neon,i8mm")]
    unsafe fn pairs<const PAIRS: usize>(
        x: *const i8,
        rows: usize,
        stride: usize,
        length: usize,
        weights: *const i8,
        sums: &mut Sums,
    ) {
        // An odd last row is worked out twice.
        let row = |r: usize| x.add(r.min(rows - 1) * stride);
        let mut totals = [[vdupq_n_s32(0); PANEL / 2]; PAIRS];
        for group in 0..length / GROUP {
            let mut both = [vdupq_n_s8(0); PAIRS];
            for (pair, both) in both.iter_mut().enumerate() {
                let at = group * GROUP;
                *both = vcombine_s8(vld1_s8(row(2 * pair).add(at)), vld1_s8(row(2 * pair + 1).add(at)));
            }
            for two in 0..PANEL / 2 {
                let w = vld1q_s8(weights.add((group * PANEL + two * 2) * GROUP));
                for pair in 0..PAIRS {
                    // vmmlaq_s32, which stable Rust does not have yet.
                    asm!("smmla {t:v}.4s, {x:v}.16b, {w:v}.16b", t = inout(vreg) totals[pair][two],
                        x = in(vreg) both[pair], w = in(vreg) w, options(pure, nomem, nostack, preserves_flags));
                }
            }
        }
        for (pair, totals) in totals.iter().enumerate() {
            for (two, total) in totals.iter().enumerate() {
                vst1_s32(sums[2 * pair].as_mut_ptr().add(2 * two), vget_low_s32(*total));
                vst1_s32(sums[2 * pair + 1].as_mut_ptr().add(2 * two), vget_high_s32(*total));
            }
        }
    }

    /// Four products per sum and instruction, on phones since about 2018.
    #[target_feature(enable = "neon,dotprod")]
    pub unsafe fn dotprod(x: *const i8, rows: usize, stride: usize, length: usize, weights: *const i8, sums: &mut Sums) {
        for (two, sums) in sums[..rows].chunks_mut(2).enumerate() {
            let x = x.add(2 * two * stride);
            if sums.len() == 2 {
                dots::<2>(x, stride, length, weights, sums)
            } else {
                dots::<1>(x, stride, length, weights, sums)
            }
        }
    }

    #[target_feature(enable = "neon,dotprod")]
    unsafe fn dots<const N: usize>(
        x: *const i8,
        stride: usize,
        length: usize,
        weights: *const i8,
        sums: &mut [[i32; PANEL]],
    ) {
        let mut totals = [[vdupq_n_s32(0); PANEL / 2]; N];
        for group in 0..length / GROUP {
            let mut twice = [vdupq_n_s8(0); N];
            for (row, twice) in twice.iter_mut().enumerate() {
                let eight = vld1_s8(x.add(row * stride + group * GROUP));
                *twice = vcombine_s8(eight, eight);
            }
            for two in 0..PANEL / 2 {
                let w = vld1q_s8(weights.add((group * PANEL + two * 2) * GROUP));
                for row in 0..N {
                    // vdotq_s32, for Rust versions without it.
                    asm!("sdot {t:v}.4s, {x:v}.16b, {w:v}.16b", t = inout(vreg) totals[row][two],
                        x = in(vreg) twice[row], w = in(vreg) w, options(pure, nomem, nostack, preserves_flags));
                }
            }
        }
        for (totals, sums) in totals.iter().zip(sums) {
            for four in 0..PANEL / 4 {
                let sum = vpaddq_s32(totals[2 * four], totals[2 * four + 1]);
                vst1q_s32(sums.as_mut_ptr().add(4 * four), sum);
            }
        }
    }

    /// For every other 64-bit phone.
    #[target_feature(enable = "neon")]
    pub unsafe fn neon(x: *const i8, rows: usize, stride: usize, length: usize, weights: *const i8, sums: &mut Sums) {
        for (row, sums) in sums[..rows].iter_mut().enumerate() {
            let mut totals = [vdupq_n_s32(0); PANEL];
            for group in 0..length / GROUP {
                let eight = vld1_s8(x.add(row * stride + group * GROUP));
                for (output, total) in totals.iter_mut().enumerate() {
                    let w = vld1_s8(weights.add((group * PANEL + output) * GROUP));
                    *total = vpadalq_s16(*total, vmull_s8(eight, w));
                }
            }
            for (sum, total) in sums.iter_mut().zip(totals) {
                *sum = vaddvq_s32(total);
            }
        }
    }
}

/// Only for tests and tools on a computer.
#[cfg(target_arch = "x86_64")]
mod x86 {
    use super::*;
    use std::arch::x86_64::*;

    #[target_feature(enable = "avx512f,avx512bw,avx512vnni")]
    pub unsafe fn vnni(x: *const i8, rows: usize, stride: usize, length: usize, weights: *const i8, sums: &mut Sums) {
        const HALF: usize = PANEL / 2 * GROUP;
        let ones = _mm512_set1_epi8(1);
        let flip = _mm512_set1_epi8(-128);
        let mut totals = [[_mm512_setzero_si512(); 2]; ROWS];
        // The instruction wants the inputs without a sign: 128 is added, and 128 times the weights taken off again.
        let mut extra = [_mm512_setzero_si512(); 2];
        for group in 0..length / GROUP {
            for half in 0..2 {
                let w = _mm512_loadu_si512(weights.add((group * 2 + half) * HALF) as *const _);
                extra[half] = _mm512_dpbusd_epi32(extra[half], ones, w);
                for (row, total) in totals[..rows].iter_mut().enumerate() {
                    let eight = (x.add(row * stride + group * GROUP) as *const i64).read_unaligned();
                    let x = _mm512_xor_si512(_mm512_set1_epi64(eight), flip);
                    total[half] = _mm512_dpbusd_epi32(total[half], x, w);
                }
            }
        }
        for (sums, total) in sums.iter_mut().zip(&totals[..rows]) {
            let mut parts = [0i32; 2 * PANEL];
            for half in 0..2 {
                let sum = _mm512_sub_epi32(total[half], _mm512_slli_epi32(extra[half], 7));
                _mm512_storeu_si512(parts.as_mut_ptr().add(half * PANEL) as *mut _, sum);
            }
            for (sum, part) in sums.iter_mut().zip(parts.chunks_exact(2)) {
                *sum = part[0] + part[1];
            }
        }
    }

    #[target_feature(enable = "avx2")]
    pub unsafe fn avx2(x: *const i8, rows: usize, stride: usize, length: usize, weights: *const i8, sums: &mut Sums) {
        for (row, sums) in sums[..rows].iter_mut().enumerate() {
            let mut totals = [_mm256_setzero_si256(); PANEL / 2];
            for group in 0..length / GROUP {
                let eight = (x.add(row * stride + group * GROUP) as *const i64).read_unaligned();
                let x = _mm256_cvtepi8_epi16(_mm_set1_epi64x(eight));
                for (two, total) in totals.iter_mut().enumerate() {
                    let w = _mm_loadu_si128(weights.add((group * PANEL + two * 2) * GROUP) as *const _);
                    *total = _mm256_add_epi32(*total, _mm256_madd_epi16(x, _mm256_cvtepi8_epi16(w)));
                }
            }
            for (sums, total) in sums.chunks_exact_mut(2).zip(totals) {
                let mut parts = [0i32; 8];
                _mm256_storeu_si256(parts.as_mut_ptr() as *mut _, total);
                sums[0] = parts[..4].iter().sum();
                sums[1] = parts[4..].iter().sum();
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn every_kernel_gives_the_same_sums() {
        let mut state = 7u32;
        let mut random = || {
            state = state.wrapping_mul(1664525).wrapping_add(1013904223);
            (state >> 24) as u8 as i8
        };
        for (rows, length) in [(1, 8), (2, 64), (3, 64), (4, 128), (4, 768)] {
            let stride = length + 24;
            for extreme in [false, true] {
                let x: Vec<i8> = (0..rows * stride).map(|_| if extreme { 127 } else { random().max(-127) }).collect();
                let weights: Vec<i8> = (0..length * PANEL).map(|i| if extreme { [-128, 127][i / 8 % 2] } else { random() }).collect();
                let mut right = [[0; PANEL]; ROWS];
                unsafe { plain(x.as_ptr(), rows, stride, length, weights.as_ptr(), &mut right) };
                for (name, kernel) in all() {
                    let mut sums = [[1; PANEL]; ROWS];
                    unsafe { kernel(x.as_ptr(), rows, stride, length, weights.as_ptr(), &mut sums) };
                    assert_eq!(sums[..rows], right[..rows], "{name}, {rows} rows of {length}");
                }
            }
        }
    }
}
