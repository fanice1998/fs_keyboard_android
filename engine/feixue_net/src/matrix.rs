//! Multiplies rows of floats with a matrix of 8-bit weights.
//!
//! The weights lie in panels of [`PANEL`] outputs. In a panel, [`GROUP`] inputs of the first output come first,
//! then the same inputs of the next output: the order in which the kernels read them.
//!
//! The row is rounded to 8 bits as well, with one scale for every `block` inputs, so one large value costs
//! precision only next to itself. No scale depends on another row, so what else is in a run changes no score.

use crate::kernel::{self, GROUP, PANEL, ROWS};

pub struct Matrix {
    inputs: usize,
    outputs: usize,
    block: usize,
    /// Per output, or empty.
    output_scales: Vec<f32>,
    /// Per input, or empty.
    input_scales: Vec<f32>,
    weights: *const i8,
}

// The weights are only read.
unsafe impl Send for Matrix {}
unsafe impl Sync for Matrix {}

/// Memory that is used again by every multiplication of a run.
#[derive(Default)]
pub struct Scratch {
    small: Vec<i8>,
    scales: Vec<f32>,
    row: Vec<f32>,
}

impl Matrix {
    /// Keeps the address of `weights`. [`crate::Network::open`] makes its caller promise that they stay.
    pub(crate) fn new(
        inputs: usize,
        outputs: usize,
        block: usize,
        input_scales: Vec<f32>,
        output_scales: Vec<f32>,
        weights: &[u8],
    ) -> Option<Matrix> {
        if inputs == 0 || inputs % GROUP != 0 || block == 0 || block % GROUP != 0 {
            return None;
        }
        if weights.len() != Self::bytes(inputs, outputs) || input_scales.iter().chain(&output_scales).any(|scale| !scale.is_finite()) {
            return None;
        }
        let weights = weights.as_ptr() as *const i8;
        Some(Matrix { inputs, outputs, block: block.min(inputs), output_scales, input_scales, weights })
    }

    pub fn bytes(inputs: usize, outputs: usize) -> usize {
        outputs.div_ceil(PANEL) * PANEL * inputs
    }

    fn place(inputs: usize, input: usize, output: usize) -> usize {
        output / PANEL * PANEL * inputs + (input / GROUP * PANEL + output % PANEL) * GROUP + input % GROUP
    }

    pub fn lay_out(inputs: usize, outputs: usize, at: impl Fn(usize, usize) -> i8) -> Vec<i8> {
        let mut weights = vec![0; Self::bytes(inputs, outputs)];
        for output in 0..outputs {
            for input in 0..inputs {
                weights[Self::place(inputs, input, output)] = at(input, output);
            }
        }
        weights
    }

    /// All weights of one output. An embedding is this, where input and output share a table.
    pub fn output(&self, output: usize, into: &mut [f32]) {
        assert!(output < self.outputs && into.len() == self.inputs);
        let scale = self.output_scales.get(output).copied().unwrap_or(1.0);
        for (input, into) in into.iter_mut().enumerate() {
            // In bounds: `place` is below `bytes` for an input and an output of this matrix.
            *into = unsafe { *self.weights.add(Self::place(self.inputs, input, output)) } as f32 * scale;
        }
        into.iter_mut().zip(&self.input_scales).for_each(|(into, scale)| *into *= scale);
    }

    /// `into` gets a row of outputs for every row of inputs in `x`.
    pub fn multiply(&self, x: &[f32], into: &mut Vec<f32>, scratch: &mut Scratch) {
        let inputs = self.inputs;
        assert_eq!(x.len() % inputs, 0);
        let rows = x.len() / inputs;
        into.clear();
        into.resize(rows * self.outputs, 0.0);
        self.round(x, scratch);
        let blocks = inputs.div_ceil(self.block);
        let kernel = kernel::best();
        let mut sums = [[0i32; PANEL]; ROWS];
        for panel in 0..self.outputs.div_ceil(PANEL) {
            let first = panel * PANEL;
            let width = PANEL.min(self.outputs - first);
            for row in (0..rows).step_by(ROWS) {
                let count = ROWS.min(rows - row);
                let mut totals = [[0f32; PANEL]; ROWS];
                for block in 0..blocks {
                    let from = block * self.block;
                    let length = self.block.min(inputs - from);
                    // In bounds: `count` rows of `length` inputs from `from`, and that part of the panel.
                    unsafe {
                        let small = scratch.small.as_ptr().add(row * inputs + from);
                        let weights = self.weights.add((panel * inputs + from) * PANEL);
                        kernel(small, count, inputs, length, weights, &mut sums);
                    }
                    for k in 0..count {
                        let scale = scratch.scales[(row + k) * blocks + block];
                        for (total, &sum) in totals[k].iter_mut().zip(&sums[k]) {
                            *total += sum as f32 * scale;
                        }
                    }
                }
                for (k, totals) in totals[..count].iter().enumerate() {
                    let into = &mut into[(row + k) * self.outputs + first..][..width];
                    if self.output_scales.is_empty() {
                        into.copy_from_slice(&totals[..width]);
                    } else {
                        for ((into, total), scale) in into.iter_mut().zip(totals).zip(&self.output_scales[first..]) {
                            *into = total * scale;
                        }
                    }
                }
            }
        }
    }

    /// Rounds the inputs to 8 bits.
    fn round(&self, x: &[f32], scratch: &mut Scratch) {
        /// Added to a small number, it leaves the number rounded in the lowest bits.
        const SHIFT: f32 = 12582912.0;
        let Scratch { small, scales, row } = scratch;
        small.resize(x.len(), 0);
        scales.clear();
        for (x, small) in x.chunks_exact(self.inputs).zip(small.chunks_exact_mut(self.inputs)) {
            row.clear();
            row.extend_from_slice(x);
            if !self.input_scales.is_empty() {
                row.iter_mut().zip(&self.input_scales).for_each(|(x, scale)| *x *= scale);
            }
            for (row, small) in row.chunks(self.block).zip(small.chunks_mut(self.block)) {
                let mut largest = [0f32; 8]; // blocks are whole groups of 8
                for eight in row.chunks_exact(8) {
                    for (most, x) in largest.iter_mut().zip(eight) {
                        *most = if x.abs() > *most { x.abs() } else { *most };
                    }
                }
                let largest = largest.iter().fold(1e-12f32, |most, &x| most.max(x));
                let factor = 127.0 / largest;
                scales.push(largest / 127.0);
                for (small, x) in small.iter_mut().zip(row) {
                    *small = (x * factor + SHIFT).to_bits() as u8 as i8;
                }
            }
        }
    }
}
