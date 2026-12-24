//! Shared by the programs under test: reads the keyboard's model inputs, answers with scores, and measures.
use std::io::{Read, Write};
use std::time::Instant;

pub enum Data { I64(Vec<i64>), U8(Vec<u8>) }
pub struct Tensor { pub name: String, pub dims: Vec<usize>, pub data: Data }
impl Tensor {
    pub fn i64(&self) -> &[i64] { match &self.data { Data::I64(v) => v, _ => panic!() } }
    pub fn u8(&self) -> &[u8] { match &self.data { Data::U8(v) => v, _ => panic!() } }
}
pub type Input = Vec<Tensor>;

pub fn parse(b: &[u8]) -> Input {
    let mut at = 0;
    let mut int = |at: &mut usize| { let v = i32::from_le_bytes(b[*at..*at + 4].try_into().unwrap()); *at += 4; v as usize };
    let n = int(&mut at);
    (0..n).map(|_| {
        let name = String::from_utf8(b[at..at + 16].iter().copied().take_while(|&c| c != 0).collect()).unwrap();
        at += 16;
        let flag = int(&mut at) == 1;
        let rank = int(&mut at);
        let dims: Vec<usize> = (0..rank).map(|_| int(&mut at)).collect();
        let size: usize = dims.iter().product();
        let data = if flag { let v = b[at..at + size].to_vec(); at += size; Data::U8(v) } else {
            let v = b[at..at + 8 * size].chunks_exact(8).map(|c| i64::from_le_bytes(c.try_into().unwrap())).collect();
            at += 8 * size; Data::I64(v) };
        Tensor { name, dims, data }
    }).collect()
}
pub fn get<'a>(i: &'a Input, n: &str) -> &'a Tensor { i.iter().find(|t| t.name == n).unwrap() }

fn status(key: &str) -> f64 {
    let s = std::fs::read_to_string("/proc/self/status").unwrap_or_default();
    s.lines().find(|l| l.starts_with(key)).and_then(|l| l.split_whitespace().nth(1)).and_then(|v| v.parse::<f64>().ok()).unwrap_or(0.0) / 1024.0
}

/// `serve MODEL`, or `bench MODEL FOLDER PREFIX`: each input three times, the best time counts.
pub fn main_loop(name: &str, open: impl Fn(&str) -> Box<dyn FnMut(&Input) -> Vec<f32>>) {
    let a: Vec<String> = std::env::args().collect();
    let start = Instant::now();
    let mut run = open(&a[2]);
    let load = start.elapsed().as_secs_f64() * 1e3;
    if a[1] == "serve" {
        let (mut i, mut o) = (std::io::stdin().lock(), std::io::stdout().lock());
        let mut n = [0u8; 4];
        while i.read_exact(&mut n).is_ok() {
            let mut b = vec![0u8; i32::from_le_bytes(n) as usize];
            i.read_exact(&mut b).unwrap();
            let s = run(&parse(&b));
            o.write_all(&(s.len() as i32).to_le_bytes()).unwrap();
            for v in s { o.write_all(&v.to_le_bytes()).unwrap(); }
            o.flush().unwrap();
        }
        return;
    }
    let mut files: Vec<_> = std::fs::read_dir(&a[3]).unwrap().map(|f| f.unwrap().path())
        .filter(|p| p.extension().map_or(false, |e| e == "bin") && p.file_name().unwrap().to_str().unwrap().starts_with(&a[4])).collect();
    files.sort();
    let (mut times, mut worst, mut sum, mut count, mut flips, mut first) = (vec![], 0f32, 0f64, 0, 0, 0.0);
    for (k, f) in files.iter().enumerate() {
        let input = parse(&std::fs::read(f).unwrap());
        let mut best = f64::MAX;
        let mut scores = vec![];
        for _ in 0..3 {
            let t = Instant::now(); scores = run(&input); let t = t.elapsed().as_secs_f64() * 1e3;
            if k == 0 && first == 0.0 { first = t; }
            best = best.min(t);
        }
        times.push(best);
        if let Ok(r) = std::fs::read(f.with_extension("ref")) {
            let r: Vec<f32> = r.chunks_exact(4).map(|c| f32::from_le_bytes(c.try_into().unwrap())).collect();
            for (x, y) in scores.iter().zip(&r) { worst = worst.max((x - y).abs()); sum += (x - y).abs() as f64; count += 1; }
            let top = |v: &[f32]| v.iter().enumerate().max_by(|p, q| p.1.total_cmp(q.1)).unwrap().0;
            if top(&scores) != top(&r) { flips += 1; }
        }
    }
    let mean = times.iter().sum::<f64>() / times.len() as f64;
    times.sort_by(f64::total_cmp);
    println!("{name}\t{}\tn={}\tload={load:.0}ms\tfirst={first:.0}ms\tp50={:.1}\tp95={:.1}\tmean={mean:.1}ms\tmaxdiff={worst:.4}\tmeandiff={:.5}\ttop1 changed={flips}\tpeak={:.0}MB anon={:.0}MB",
        a[4], times.len(), times[times.len() / 2], times[times.len() * 95 / 100], sum / count.max(1) as f64, status("VmHWM"), status("RssAnon"));
}
