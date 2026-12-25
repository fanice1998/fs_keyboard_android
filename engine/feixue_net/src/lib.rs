//! Runs the keyboard's two networks: 選字 ([`reading`]) scores how well characters answer typed bopomofo, and
//! 會意 ([`text`]) how well a sentence follows the text in front of it.
//!
//! One thread, weights in 8 bits and read where they are mapped, and only the operations these two need.
//! Integer sums are exact and floats are never fused, so a score is the same on every processor.

pub mod file;
mod jni;
pub mod kernel;
pub mod math;
pub mod matrix;
pub mod pack;
pub mod reading;
pub mod text;

use std::sync::atomic::{AtomicBool, Ordering};

/// Why there are no scores.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Error {
    /// Another thread asked for it.
    Stopped,
    /// The file is not a network this version reads.
    BadFile,
    /// Numbers the network does not know, or that do not fit together.
    BadInput,
}

pub type Result<T> = std::result::Result<T, Error>;

/// Set by another thread to end a run early. Looked at between the layers.
#[derive(Default)]
pub struct Stop(AtomicBool);

impl Stop {
    pub fn set(&self, stop: bool) {
        self.0.store(stop, Ordering::Relaxed);
    }

    pub(crate) fn check(&self) -> Result<()> {
        if self.0.load(Ordering::Relaxed) {
            Err(Error::Stopped)
        } else {
            Ok(())
        }
    }
}

/// A network from a mapped file, and the switch that stops it.
pub struct Network {
    kind: Kind,
    pub stop: Stop,
}

enum Kind {
    Reading(reading::Reading),
    Text(text::Text),
}

impl Network {
    /// # Safety
    /// `file` must stay where it is and unchanged for as long as the network is used.
    pub unsafe fn open(file: *const u8, length: usize) -> Result<Network> {
        let mut reader = file::Reader::new(std::slice::from_raw_parts(file, length))?;
        let kind = match reader.number()? {
            file::READING => Kind::Reading(reading::Reading::read(&mut reader)?),
            file::TEXT => Kind::Text(text::Text::read(&mut reader)?),
            _ => return Err(Error::BadFile),
        };
        reader.end()?;
        Ok(Network { kind, stop: Stop::default() })
    }

    /// One score per row of `input`, higher is better. See the `Input` of each network for its layout.
    pub fn score(&self, input: &[i32]) -> Result<Vec<f32>> {
        match &self.kind {
            Kind::Reading(network) => network.score(&reading::Input::parse(input)?, &self.stop),
            Kind::Text(network) => network.score(&text::Input::parse(input)?, &self.stop),
        }
    }
}

impl Network {
    /// How the text in front may go on, see [`text::Continuation`]. Only 會意 does this.
    pub fn go_on(&self, input: &[i32]) -> Result<Vec<text::Way>> {
        match &self.kind {
            Kind::Text(network) => network.go_on(&text::Continuation::parse(input)?, &self.stop),
            Kind::Reading(_) => Err(Error::BadInput),
        }
    }
}

/// Takes slices off the front of an input.
pub(crate) struct Numbers<'a>(&'a [i32]);

impl<'a> Numbers<'a> {
    pub(crate) fn new(all: &'a [i32]) -> Self {
        Numbers(all)
    }

    pub(crate) fn take(&mut self, count: usize) -> Result<&'a [i32]> {
        if count > self.0.len() {
            return Err(Error::BadInput);
        }
        let (front, rest) = self.0.split_at(count);
        self.0 = rest;
        Ok(front)
    }

    /// A size, from 1 to `most`.
    pub(crate) fn size(&mut self, most: usize) -> Result<usize> {
        match usize::try_from(self.take(1)?[0]) {
            Ok(size) if (1..=most).contains(&size) => Ok(size),
            _ => Err(Error::BadInput),
        }
    }

    pub(crate) fn end(&self) -> Result<()> {
        if self.0.is_empty() {
            Ok(())
        } else {
            Err(Error::BadInput)
        }
    }
}

/// Whether every number is an index into something with `size` places.
pub(crate) fn all_below(numbers: &[i32], size: usize) -> Result<()> {
    if numbers.iter().all(|&n| n >= 0 && (n as usize) < size) {
        Ok(())
    } else {
        Err(Error::BadInput)
    }
}
