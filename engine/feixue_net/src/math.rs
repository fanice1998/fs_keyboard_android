//! The parts between the matrices. Written so that the compiler can work on 16 numbers at once, and with the
//! same steps everywhere, so the results do not depend on the processor. That is why nothing here calls the
//! system's sine or logarithm, which differ in the last bit from one system to the next.

const LANES: usize = 16;

#[inline(always)]
fn exp(x: f32) -> f32 {
    let x = if x < -87.0 { -87.0 } else if x > 88.0 { 88.0 } else { x };
    let shifted = x * std::f32::consts::LOG2_E + 12582912.0;
    let n = shifted - 12582912.0;
    let r = x - n * 0.693359375 + n * 2.12194440e-4;
    let p = 1.0 + r * (1.0 + r * (0.5 + r * (0.166666667 + r * (0.0416666667 + r * (0.00833333333 + r * 0.00138888889)))));
    p * f32::from_bits((shifted.to_bits() << 23).wrapping_add(0x3f80_0000))
}

/// Sine and cosine of an angle that is not huge.
pub fn sin_cos(angle: f32) -> (f32, f32) {
    let quarter = (angle as f64 / std::f64::consts::FRAC_PI_2).round();
    let x = angle as f64 - quarter * std::f64::consts::FRAC_PI_2;
    // Taylor's series, for at most an eighth of a turn.
    let series = |first: f64, from: u32| {
        let (mut term, mut sum) = (first, first);
        for k in (from..from + 14).step_by(2) {
            term *= -x * x / (k * (k + 1)) as f64;
            sum += term;
        }
        sum
    };
    let (sin, cos) = (series(x, 2), series(1.0, 1));
    let (sin, cos) = match (quarter as i64).rem_euclid(4) {
        0 => (sin, cos),
        1 => (cos, -sin),
        2 => (-sin, -cos),
        _ => (-cos, sin),
    };
    (sin as f32, cos as f32)
}

/// The natural logarithm of an ordinary number above 0.
fn ln(x: f32) -> f32 {
    let bits = (x as f64).to_bits();
    let power = (bits >> 52) as i64 - 1023;
    let part = f64::from_bits(bits & ((1 << 52) - 1) | 1023 << 52); // 1 to 2
    // The series of the inverse hyperbolic tangent. A third at most, so 16 terms are more than a float holds.
    let t = (part - 1.0) / (part + 1.0);
    let (mut term, mut sum) = (t, t);
    for k in 1..16 {
        term *= t * t;
        sum += term / (2 * k + 1) as f64;
    }
    (2.0 * sum + power as f64 * std::f64::consts::LN_2) as f32
}

/// Abramowitz and Stegun 7.1.26, off by at most 1.5e-7.
#[inline(always)]
fn erf(x: f32) -> f32 {
    let a = x.abs();
    let t = 1.0 / (1.0 + 0.3275911 * a);
    let tail = ((((1.061405429 * t - 1.453152027) * t + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t;
    let y = 1.0 - tail * exp(-a * a);
    if x < 0.0 { -y } else { y }
}

pub fn gelu(values: &mut [f32]) {
    for x in values {
        *x *= 0.5 * (1.0 + erf(*x * std::f32::consts::FRAC_1_SQRT_2));
    }
}

/// The approximation with tanh, which 會意 was trained with.
pub fn gelu_tanh(values: &mut [f32]) {
    for x in values {
        let inner = 0.7978845608 * (*x + 0.044715 * *x * *x * *x);
        *x *= 1.0 - 1.0 / (1.0 + exp(2.0 * inner)); // half of 1 + tanh
    }
}

#[inline(always)]
fn dot(a: &[f32], b: &[f32]) -> f32 {
    let mut sums = [0f32; LANES];
    let (a, b) = (a.chunks_exact(LANES), b.chunks_exact(LANES));
    let rest: f32 = a.remainder().iter().zip(b.remainder()).map(|(a, b)| a * b).sum();
    for (a, b) in a.zip(b) {
        for k in 0..LANES {
            sums[k] += a[k] * b[k];
        }
    }
    sums.iter().sum::<f32>() + rest
}

fn sum(a: &[f32]) -> f32 {
    let mut sums = [0f32; LANES];
    let a = a.chunks_exact(LANES);
    let rest: f32 = a.remainder().iter().sum();
    for a in a {
        for k in 0..LANES {
            sums[k] += a[k];
        }
    }
    sums.iter().sum::<f32>() + rest
}

pub fn add(to: &mut [f32], values: &[f32]) {
    to.iter_mut().zip(values).for_each(|(to, value)| *to += value);
}

/// Layer normalisation. The bias may be missing.
pub struct Norm {
    pub weights: Vec<f32>,
    pub bias: Option<Vec<f32>>,
}

impl Norm {
    pub fn apply(&self, x: &[f32], into: &mut Vec<f32>) {
        let width = self.weights.len();
        into.clear();
        into.extend_from_slice(x);
        for row in into.chunks_exact_mut(width) {
            let mean = sum(row) / width as f32;
            row.iter_mut().for_each(|x| *x -= mean);
            let factor = 1.0 / (dot(row, row) / width as f32 + 1e-5).sqrt();
            row.iter_mut().zip(&self.weights).for_each(|(x, weight)| *x *= factor * weight);
            if let Some(bias) = &self.bias {
                add(row, bias);
            }
        }
    }
}

/// One head of attention for one place. `pairs` has the key and the value of every place it sees.
#[inline(always)]
pub fn attend<'a>(
    query: &[f32],
    pairs: impl Iterator<Item = (&'a [f32], &'a [f32])> + Clone,
    scale: f32,
    shares: &mut Vec<f32>,
    into: &mut [f32],
) {
    shares.clear();
    shares.extend(pairs.clone().map(|(key, _)| dot(query, key) * scale));
    let top = shares.iter().fold(f32::MIN, |top, &share| top.max(share));
    let mut total = 0.0;
    for share in shares.iter_mut() {
        *share = exp(*share - top);
        total += *share;
    }
    into.fill(0.0);
    for ((_, value), share) in pairs.zip(shares.iter()) {
        let share = share / total;
        into.iter_mut().zip(value).for_each(|(into, value)| *into += share * value);
    }
}

/// What `scores[at]` becomes in a log softmax: `scores[at]` minus this.
pub fn log_sum_exp(scores: &[f32]) -> f32 {
    let mut tops = [f32::MIN; LANES];
    let parts = scores.chunks_exact(LANES);
    let rest = parts.remainder();
    for part in parts.clone() {
        for k in 0..LANES {
            tops[k] = if part[k] > tops[k] { part[k] } else { tops[k] };
        }
    }
    let top = rest.iter().chain(&tops).fold(f32::MIN, |top, &x| top.max(x));
    let mut sums = [0f32; LANES];
    for part in parts {
        for k in 0..LANES {
            sums[k] += exp(part[k] - top);
        }
    }
    let total = sums.iter().sum::<f32>() + rest.iter().map(|&x| exp(x - top)).sum::<f32>();
    top + ln(total)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn near(a: f32, b: f64, off: f64) {
        assert!((a as f64 - b).abs() <= off, "{a} instead of {b}");
    }

    #[test]
    fn exp_is_close() {
        for i in -8000..=800 {
            let x = i as f32 / 100.0;
            let right = (x as f64).exp();
            near(exp(x), right, right * 3e-7 + 1e-38);
        }
    }

    #[test]
    fn sine_cosine_and_logarithm_are_right() {
        for i in -3000i32..3000 {
            let x = i as f32 / 17.0;
            let (sin, cos) = sin_cos(x);
            near(sin, (x as f64).sin(), 6e-8);
            near(cos, (x as f64).cos(), 6e-8);
            let x = 1.013f32.powi(i.abs());
            near(ln(x), (x as f64).ln(), 6e-8 * (x as f64).ln());
        }
        near(ln(1e-3), 1e-3f32.ln() as f64, 1e-6);
    }

    #[test]
    fn both_gelus_are_close() {
        // From the definition, with an integral for erf.
        let normal = |x: f64| {
            let steps = 2000;
            let h = x / steps as f64;
            let f = |t: f64| (-t * t / 2.0).exp();
            let inside: f64 = (1..steps).map(|i| f(i as f64 * h) * if i % 2 == 1 { 4.0 } else { 2.0 }).sum();
            0.5 + (f(0.0) + f(x) + inside) * h / 3.0 / (2.0 * std::f64::consts::PI).sqrt()
        };
        for i in -60..=60 {
            let x = i as f32 / 10.0;
            let (mut a, mut b) = ([x], [x]);
            gelu(&mut a);
            gelu_tanh(&mut b);
            near(a[0], x as f64 * normal(x as f64), 2e-6);
            let inner = (2.0 / std::f64::consts::PI).sqrt() * (x as f64 + 0.044715 * (x as f64).powi(3));
            near(b[0], x as f64 * 0.5 * (1.0 + inner.tanh()), 2e-6);
        }
    }

    #[test]
    fn log_sum_exp_counts_every_number() {
        let scores: Vec<f32> = (0..37).map(|i| (i * 7 % 37) as f32 / 5.0 + 90.0).collect();
        let right = scores.iter().map(|&x| (x as f64 - 90.0).exp()).sum::<f64>().ln() + 90.0;
        near(log_sum_exp(&scores), right, 2e-5);
    }

    #[test]
    fn attention_is_a_weighted_mean() {
        let (keys, values) = ([[1.0f32, 0.0], [0.0, 1.0]], [[2.0f32, 0.0], [0.0, 4.0]]);
        let mut into = [9.0; 2];
        attend(&[2.0, 2.0], keys.iter().zip(&values).map(|(k, v)| (&k[..], &v[..])), 0.5, &mut vec![], &mut into);
        assert_eq!(into, [1.0, 2.0]);
    }
}
