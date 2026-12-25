//! 會意 (SJ-SR-10-31M of BopoMola): how well sentences follow the text in front of them, character by character.
//!
//! A transformer in which every character sees itself and those before it. The text in front is worked out once
//! for all sentences.

use crate::file::Reader;
use crate::kernel::{GROUP, ROWS};
use crate::math::{add, attend, gelu_tanh, log_sum_exp, Norm};
use crate::matrix::{Matrix, Scratch};
use crate::{all_below, Error, Numbers, Result, Stop};

const MOST_SENTENCES: usize = 1024;

/// What the keyboard sends, as 32-bit numbers one after the other: how many characters are in front, how many
/// sentences there are and how long each is; then the characters in front, then the sentences.
pub struct Input<'a> {
    before: &'a [i32],
    sentences: &'a [i32],
    length: usize,
}

impl<'a> Input<'a> {
    pub fn parse(numbers: &'a [i32]) -> Result<Self> {
        let mut numbers = Numbers::new(numbers);
        let before = numbers.size(1 << 12)?;
        let sentences = numbers.size(MOST_SENTENCES)?;
        let length = numbers.size(1 << 12)?;
        let input = Input { before: numbers.take(before)?, sentences: numbers.take(sentences * length)?, length };
        numbers.end()?;
        Ok(input)
    }
}

pub struct Text {
    width: usize,
    heads: usize,
    /// Both the characters that go in and those that come out.
    characters: Matrix,
    known: usize,
    /// Per place in the text, what is added to its character.
    places: Vec<f32>,
    layers: Vec<Layer>,
    last: Norm,
}

/// A matrix and what is added to its outputs.
struct Linear {
    matrix: Matrix,
    bias: Vec<f32>,
}

impl Linear {
    fn apply(&self, x: &[f32], into: &mut Vec<f32>, scratch: &mut Scratch) {
        self.matrix.multiply(x, into, scratch);
        into.chunks_exact_mut(self.bias.len()).for_each(|row| add(row, &self.bias));
    }
}

struct Layer {
    before_attention: Norm,
    /// Queries, keys and values next to each other.
    three: Linear,
    mix: Linear,
    before_middle: Norm,
    up: Linear,
    down: Linear,
}

/// Memory of a run that every layer uses again.
#[derive(Default)]
struct Space {
    scratch: Scratch,
    normed: Vec<f32>,
    three: Vec<f32>,
    mixed: Vec<f32>,
    out: Vec<f32>,
    middle: Vec<f32>,
    shares: Vec<f32>,
}

impl Text {
    /// The order of the file.
    pub fn read(file: &mut Reader) -> Result<Text> {
        let block = file.size(GROUP)?;
        let width = file.size(GROUP)?;
        let heads = file.size(1)?;
        let layers = file.size(1)?;
        let known = file.size(1)?;
        let longest = file.size(1)?;
        if width % heads != 0 || layers > 64 {
            return Err(Error::BadFile);
        }
        let norm = |file: &mut Reader| Ok(Norm { weights: file.floats(width)?, bias: Some(file.floats(width)?) });
        let linear = |file: &mut Reader, inputs, outputs| {
            Ok(Linear { matrix: file.matrix(inputs, outputs, block)?, bias: file.floats(outputs)? })
        };
        Ok(Text {
            width,
            heads,
            characters: file.matrix(width, known, block)?,
            known,
            places: file.floats(longest * width)?,
            last: norm(file)?,
            layers: (0..layers)
                .map(|_| {
                    Ok(Layer {
                        before_attention: norm(file)?,
                        three: linear(file, width, 3 * width)?,
                        mix: linear(file, width, width)?,
                        before_middle: norm(file)?,
                        up: linear(file, width, 4 * width)?,
                        down: linear(file, 4 * width, width)?,
                    })
                })
                .collect::<Result<_>>()?,
        })
    }

    /// Per sentence, the logarithm to base 10 of its chance after the text in front.
    pub fn score(&self, input: &Input, stop: &Stop) -> Result<Vec<f32>> {
        let (width, length) = (self.width, input.length);
        all_below(input.before, self.known)?;
        all_below(input.sentences, self.known)?;
        if input.before.len() + length > self.places.len() / width {
            return Err(Error::BadInput);
        }
        let mut space = Space::default();
        let mut front = vec![];
        let x = self.pass(input.before, input.before.len(), None, &mut front, &mut space, stop)?;
        // The last character in front predicts the first of each sentence, which predicts the second, ...
        let mut scores = vec![0f32; input.sentences.len() / length];
        let sentences = input.sentences.chunks_exact(length);
        let mut chances = vec![];
        self.chances(&x[x.len() - width..], &mut chances, &mut space);
        let total = log_sum_exp(&chances);
        for (score, sentence) in scores.iter_mut().zip(sentences.clone()) {
            *score = chances[sentence[0] as usize] - total;
        }
        if length > 1 {
            // The last character of a sentence predicts nothing, so it is left out.
            let short: Vec<i32> = sentences.clone().flat_map(|one| &one[..length - 1]).copied().collect();
            let x = self.pass(&short, length - 1, Some(input.before.len()), &mut front, &mut space, stop)?;
            stop.check()?;
            let nexts: Vec<i32> = sentences.flat_map(|one| &one[1..]).copied().collect();
            // A few places at a time: one has a number for every character there is.
            for (part, (x, nexts)) in x.chunks(ROWS * width).zip(nexts.chunks(ROWS)).enumerate() {
                self.chances(x, &mut chances, &mut space);
                for (k, (chances, &next)) in chances.chunks_exact(self.known).zip(nexts).enumerate() {
                    scores[(part * ROWS + k) / (length - 1)] += chances[next as usize] - log_sum_exp(chances);
                }
            }
        }
        Ok(scores.iter().map(|score| score / std::f32::consts::LN_10).collect())
    }

    /// Runs the layers over texts of `length` characters each. With `after`, they follow that many characters in
    /// front, whose queries, keys and values are in `front`, per layer. Without, they are put there.
    fn pass(
        &self,
        characters: &[i32],
        length: usize,
        after: Option<usize>,
        front: &mut Vec<Vec<f32>>,
        space: &mut Space,
        stop: &Stop,
    ) -> Result<Vec<f32>> {
        let (width, head) = (self.width, self.width / self.heads);
        let mut x = vec![0f32; characters.len() * width];
        for (at, (&character, x)) in characters.iter().zip(x.chunks_exact_mut(width)).enumerate() {
            self.characters.output(character as usize, x);
            add(x, &self.places[(after.unwrap_or(0) + at % length) * width..][..width]);
        }
        let scale = 1.0 / (head as f32).sqrt();
        let Space { scratch, normed, three, mixed, out, middle, shares } = space;
        for (at, layer) in self.layers.iter().enumerate() {
            stop.check()?;
            layer.before_attention.apply(&x, normed);
            layer.three.apply(normed, three, scratch);
            let before: &[f32] = if after.is_some() { &front[at] } else { &[] };
            mixed.resize(x.len(), 0.0);
            for (place, mixed) in mixed.chunks_exact_mut(width).enumerate() {
                let own = &three[place / length * length * 3 * width..(place + 1) * 3 * width];
                for (number, mixed) in mixed.chunks_exact_mut(head).enumerate() {
                    let part = |row: usize, kind: usize| (row * 3 + kind) * width + number * head;
                    let pairs = before.chunks_exact(3 * width).chain(own.chunks_exact(3 * width)).map(|row| {
                        (&row[part(0, 1)..][..head], &row[part(0, 2)..][..head])
                    });
                    attend(&three[part(place, 0)..][..head], pairs, scale, shares, mixed);
                }
            }
            layer.mix.apply(mixed, out, scratch);
            add(&mut x, out);
            layer.before_middle.apply(&x, normed);
            layer.up.apply(normed, middle, scratch);
            gelu_tanh(middle);
            layer.down.apply(middle, out, scratch);
            add(&mut x, out);
            if after.is_none() {
                front.push(std::mem::take(three));
            }
        }
        Ok(x)
    }

    /// Per row of `x`, a number for every character, before the softmax.
    fn chances(&self, x: &[f32], into: &mut Vec<f32>, space: &mut Space) {
        self.last.apply(x, &mut space.normed);
        self.characters.multiply(&space.normed, into, &mut space.scratch);
    }
}
