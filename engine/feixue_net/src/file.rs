//! The model files. `pack_models` writes them and [`Reader`] reads them in the same order:
//! the mark, the kind of network, its sizes, then its tables one after the other. All little endian.
//!
//! - sizes and counts: u32
//! - floats: their count, then f32 each
//! - matrix: inputs, outputs, a scale per input and one per output, both as floats and one of them maybe
//!   empty, then the weights in the order that [`crate::matrix`] multiplies them

use crate::matrix::Matrix;
use crate::{Error, Result};

pub const MARK: &[u8; 8] = b"FSNET\0\0\x01";
pub const READING: usize = 1;
pub const TEXT: usize = 2;

/// Reads a file from front to back. Weights stay where they are; the few floats are copied.
pub struct Reader<'a> {
    rest: &'a [u8],
}

impl<'a> Reader<'a> {
    pub fn new(file: &'a [u8]) -> Result<Self> {
        let rest = file.strip_prefix(MARK).ok_or(Error::BadFile)?;
        Ok(Reader { rest })
    }

    fn take(&mut self, bytes: usize) -> Result<&'a [u8]> {
        if bytes > self.rest.len() {
            return Err(Error::BadFile);
        }
        let (front, rest) = self.rest.split_at(bytes);
        self.rest = rest;
        Ok(front)
    }

    pub fn number(&mut self) -> Result<usize> {
        let bytes = self.take(4)?;
        Ok(u32::from_le_bytes([bytes[0], bytes[1], bytes[2], bytes[3]]) as usize)
    }

    /// A size that is a multiple of `step`, not zero and not absurd.
    pub fn size(&mut self, step: usize) -> Result<usize> {
        let size = self.number()?;
        if size == 0 || size % step != 0 || size > 1 << 20 {
            return Err(Error::BadFile);
        }
        Ok(size)
    }

    pub fn floats(&mut self, count: usize) -> Result<Vec<f32>> {
        let floats = self.floats_or_none(count)?;
        if floats.len() != count {
            return Err(Error::BadFile);
        }
        Ok(floats)
    }

    fn floats_or_none(&mut self, count: usize) -> Result<Vec<f32>> {
        let there = self.number()?;
        if there != count && there != 0 {
            return Err(Error::BadFile);
        }
        let bytes = self.take(4 * there)?;
        Ok(bytes.chunks_exact(4).map(|b| f32::from_le_bytes([b[0], b[1], b[2], b[3]])).collect())
    }

    pub fn matrix(&mut self, inputs: usize, outputs: usize, block: usize) -> Result<Matrix> {
        if self.number()? != inputs || self.number()? != outputs {
            return Err(Error::BadFile);
        }
        let input_scales = self.floats_or_none(inputs)?;
        let output_scales = self.floats_or_none(outputs)?;
        let weights = self.take(Matrix::bytes(inputs, outputs))?;
        Matrix::new(inputs, outputs, block, input_scales, output_scales, weights).ok_or(Error::BadFile)
    }

    pub fn end(&self) -> Result<()> {
        if self.rest.is_empty() {
            Ok(())
        } else {
            Err(Error::BadFile)
        }
    }
}

/// One for each input or output of a matrix, or only how many there are.
#[derive(Clone, Copy)]
pub enum Scales<'a> {
    Each(&'a [f32]),
    None(usize),
}

impl<'a> Scales<'a> {
    fn count(self) -> usize {
        match self {
            Scales::Each(values) => values.len(),
            Scales::None(count) => count,
        }
    }

    fn values(self) -> &'a [f32] {
        match self {
            Scales::Each(values) => values,
            Scales::None(_) => &[],
        }
    }
}

/// Writes what [`Reader`] reads.
pub struct Writer(pub Vec<u8>);

impl Writer {
    pub fn new(kind: usize) -> Self {
        let mut writer = Writer(MARK.to_vec());
        writer.number(kind);
        writer
    }

    pub fn number(&mut self, number: usize) {
        self.0.extend((number as u32).to_le_bytes());
    }

    pub fn floats(&mut self, values: &[f32]) {
        self.number(values.len());
        for value in values {
            self.0.extend(value.to_le_bytes());
        }
    }

    /// `at(input, output)` is a weight before scaling. Either kind of scale may be left out.
    pub fn matrix(&mut self, input_scales: Scales, output_scales: Scales, at: impl Fn(usize, usize) -> i8) {
        self.number(input_scales.count());
        self.number(output_scales.count());
        self.floats(input_scales.values());
        self.floats(output_scales.values());
        let weights = Matrix::lay_out(input_scales.count(), output_scales.count(), at);
        self.0.extend(weights.iter().map(|&weight| weight as u8));
    }
}
