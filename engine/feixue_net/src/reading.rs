//! 選字: how well a few characters answer typed bopomofo behind some text.
//!
//! A transformer that sees a tree of tokens. Each token sees itself and those it hangs from, so what the
//! questions of a run have in common at the front is worked out once.

use crate::file::Reader;
use crate::kernel::{GROUP, ROWS};
use crate::math::{add, attend, gelu, log_sum_exp, sin_cos, Norm};
use crate::matrix::{Matrix, Scratch};
use crate::{all_below, Error, Numbers, Result, Stop};

/// Kinds of tokens. A reading is made of a syllable and a tone, the others are characters or marks.
const KINDS: usize = 3;
const READING: i32 = 1;
/// Tokens in one run. The keyboard asks for some hundred.
const MOST_TOKENS: usize = 4096;
const MOST_ROWS: usize = 1024;
const MOST_CHARACTERS: usize = 64;

/// Tokens 0, 1, 2, 3, 5 and 7 are marks that the network never answers with.
const NEVER_ANSWERS: [usize; 6] = [0, 1, 2, 3, 5, 7];

/// What the keyboard sends, as 32-bit numbers one after the other: the number of tokens, of places asked, of
/// rows, of characters per row; then the fields below in their order.
pub struct Input<'a> {
    /// Per token, its character, syllable, tone and kind, the ones it has no use for being 0.
    characters: &'a [i32],
    syllables: &'a [i32],
    tones: &'a [i32],
    kinds: &'a [i32],
    /// The earlier token that it hangs from, or -1.
    parents: &'a [i32],
    /// Tokens after which a character is asked for.
    asked: &'a [i32],
    /// Row after row, where in `asked` each character of the answer is asked for, and which it is.
    asked_at: &'a [i32],
    answers: &'a [i32],
    row: usize,
}

impl<'a> Input<'a> {
    pub fn parse(numbers: &'a [i32]) -> Result<Self> {
        let mut numbers = Numbers::new(numbers);
        let tokens = numbers.size(MOST_TOKENS)?;
        let places = numbers.size(tokens)?;
        let rows = numbers.size(MOST_ROWS)?;
        let row = numbers.size(MOST_CHARACTERS)?;
        let input = Input {
            characters: numbers.take(tokens)?,
            syllables: numbers.take(tokens)?,
            tones: numbers.take(tokens)?,
            kinds: numbers.take(tokens)?,
            parents: numbers.take(tokens)?,
            asked: numbers.take(places)?,
            asked_at: numbers.take(rows * row)?,
            answers: numbers.take(rows * row)?,
            row,
        };
        numbers.end()?;
        all_below(input.kinds, KINDS)?;
        all_below(input.asked, tokens)?;
        all_below(input.asked_at, places)?;
        for (token, &parent) in input.parents.iter().enumerate() {
            if parent < -1 || parent >= token as i32 {
                return Err(Error::BadInput);
            }
        }
        Ok(input)
    }
}

pub struct Reading {
    width: usize,
    head: usize,
    /// How far each pair of a head turns per place.
    turns: Vec<f32>,
    /// Both the characters that go in and those that come out.
    characters: Matrix,
    known: usize,
    bias: Vec<f32>,
    syllables: Vec<f32>,
    tones: Vec<f32>,
    kinds: Vec<f32>,
    first: Norm,
    layers: Vec<Layer>,
    last: Norm,
    dense: Matrix,
    answer: Norm,
}

struct Layer {
    /// The first layer has none.
    before_attention: Option<Norm>,
    queries: Matrix,
    keys: Matrix,
    values: Matrix,
    mix: Matrix,
    before_gate: Norm,
    up: Matrix,
    down: Matrix,
    gate: usize,
}

impl Reading {
    /// The order of the file.
    pub fn read(file: &mut Reader) -> Result<Reading> {
        let block = file.size(GROUP)?;
        let width = file.size(GROUP)?;
        let head = file.size(2)?;
        let layers = file.size(1)?;
        let known = file.size(1)?;
        let syllables = file.size(1)?;
        let tones = file.size(1)?;
        let gate = file.size(GROUP)?;
        if width % head != 0 || known <= NEVER_ANSWERS[5] || layers > 64 {
            return Err(Error::BadFile);
        }
        let norm = |file: &mut Reader| Ok(Norm { weights: file.floats(width)?, bias: None });
        Ok(Reading {
            width,
            head,
            turns: file.floats(head / 2)?,
            characters: file.matrix(width, known, block)?,
            known,
            bias: file.floats(known)?,
            syllables: file.floats(syllables * width)?,
            tones: file.floats(tones * width)?,
            kinds: file.floats(KINDS * width)?,
            first: norm(file)?,
            layers: (0..layers)
                .map(|layer| {
                    Ok(Layer {
                        before_attention: if layer == 0 { None } else { Some(norm(file)?) },
                        queries: file.matrix(width, width, block)?,
                        keys: file.matrix(width, width, block)?,
                        values: file.matrix(width, width, block)?,
                        mix: file.matrix(width, width, block)?,
                        before_gate: norm(file)?,
                        up: file.matrix(width, 2 * gate, block)?,
                        down: file.matrix(gate, width, block)?,
                        gate,
                    })
                })
                .collect::<Result<_>>()?,
            last: norm(file)?,
            dense: file.matrix(width, width, block)?,
            answer: norm(file)?,
        })
    }

    /// Per row, the logarithm of the chance of its characters.
    pub fn score(&self, input: &Input, stop: &Stop) -> Result<Vec<f32>> {
        let width = self.width;
        all_below(input.characters, self.known)?;
        all_below(input.syllables, self.syllables.len() / width)?;
        all_below(input.tones, self.tones.len() / width)?;
        all_below(input.answers, self.known)?;

        let seen = seen(input.parents);
        let turned: Vec<Vec<(f32, f32)>> = seen
            .iter()
            .map(|seen| self.turns.iter().map(|turn| sin_cos((seen.len() - 1) as f32 * turn)).collect())
            .collect();
        let every: Vec<usize> = (0..seen.len()).collect();
        let asked: Vec<usize> = input.asked.iter().map(|&token| token as usize).collect();

        let mut x = vec![];
        self.first.apply(&self.tokens(input), &mut x);
        let mut scratch = Scratch::default();
        let (mut normed, mut queries, mut keys, mut values, mut out) = (vec![], vec![], vec![], vec![], vec![]);
        let (mut mixed, mut gated, mut shares) = (vec![], vec![], vec![]);
        for (at, layer) in self.layers.iter().enumerate() {
            stop.check()?;
            // What the last layer adds to other places would go nowhere.
            let last = at + 1 == self.layers.len();
            let places = if last { &asked } else { &every };
            let before = match &layer.before_attention {
                Some(norm) => {
                    norm.apply(&x, &mut normed);
                    &normed
                }
                None => &x,
            };
            layer.queries.multiply(before, &mut queries, &mut scratch);
            layer.keys.multiply(before, &mut keys, &mut scratch);
            layer.values.multiply(before, &mut values, &mut scratch);
            self.turn(&mut queries, &turned);
            self.turn(&mut keys, &turned);
            mixed.resize(places.len() * width, 0.0);
            let scale = 1.0 / (self.head as f32).sqrt();
            for (&place, mixed) in places.iter().zip(mixed.chunks_exact_mut(width)) {
                for (head, mixed) in mixed.chunks_exact_mut(self.head).enumerate() {
                    let part = |place: usize| place * width + head * self.head..place * width + (head + 1) * self.head;
                    let pairs = seen[place].iter().map(|&other| (&keys[part(other)], &values[part(other)]));
                    attend(&queries[part(place)], pairs, scale, &mut shares, mixed);
                }
            }
            layer.mix.multiply(&mixed, &mut out, &mut scratch);
            if last {
                x = pick(&x, places, width);
            }
            add(&mut x, &out);

            stop.check()?;
            layer.before_gate.apply(&x, &mut normed);
            layer.up.multiply(&normed, &mut out, &mut scratch);
            gated.resize(places.len() * layer.gate, 0.0);
            for (gated, out) in gated.chunks_exact_mut(layer.gate).zip(out.chunks_exact_mut(2 * layer.gate)) {
                let (gate, value) = out.split_at_mut(layer.gate);
                gelu(gate);
                for ((gated, gate), value) in gated.iter_mut().zip(gate).zip(value) {
                    *gated = *gate * *value;
                }
            }
            layer.down.multiply(&gated, &mut out, &mut scratch);
            add(&mut x, &out);
        }
        stop.check()?;
        self.last.apply(&x, &mut normed);
        self.dense.multiply(&normed, &mut out, &mut scratch);
        gelu(&mut out);
        self.answer.apply(&out, &mut normed);

        // Per place asked, the rows that want a character there.
        let mut wanted = vec![vec![]; asked.len()];
        for (at, (&place, &answer)) in input.asked_at.iter().zip(input.answers).enumerate() {
            wanted[place as usize].push((at / input.row, answer as usize));
        }
        let mut scores = vec![0f32; input.answers.len() / input.row];
        // A few places at a time: one has a number for every character there is.
        for (x, wanted) in normed.chunks(ROWS * width).zip(wanted.chunks(ROWS)) {
            self.characters.multiply(x, &mut out, &mut scratch);
            for (chances, wanted) in out.chunks_exact_mut(self.known).zip(wanted) {
                add(chances, &self.bias);
                for never in NEVER_ANSWERS {
                    chances[never] = -1e30;
                }
                let total = log_sum_exp(chances);
                for &(row, answer) in wanted {
                    scores[row] += chances[answer] - total;
                }
            }
        }
        Ok(scores)
    }

    fn tokens(&self, input: &Input) -> Vec<f32> {
        let width = self.width;
        let row = |at: i32| at as usize * width..(at as usize + 1) * width;
        let mut x = vec![0f32; input.kinds.len() * width];
        for (token, x) in x.chunks_exact_mut(width).enumerate() {
            let kind = input.kinds[token];
            if kind == READING {
                add(x, &self.syllables[row(input.syllables[token])]);
                add(x, &self.tones[row(input.tones[token])]);
            } else {
                self.characters.output(input.characters[token] as usize, x);
            }
            add(x, &self.kinds[row(kind)]);
        }
        x
    }

    /// Turns each pair of numbers in a head by an angle that grows with the place.
    fn turn(&self, x: &mut [f32], turned: &[Vec<(f32, f32)>]) {
        for (x, angles) in x.chunks_exact_mut(self.width).zip(turned) {
            for head in x.chunks_exact_mut(self.head) {
                let (a, b) = head.split_at_mut(self.head / 2);
                for ((a, b), &(sin, cos)) in a.iter_mut().zip(b).zip(angles) {
                    (*a, *b) = (*a * cos - *b * sin, *b * cos + *a * sin);
                }
            }
        }
    }
}

/// Per token the ones it sees, from the front, itself last. So its place is their number less one.
fn seen(parents: &[i32]) -> Vec<Vec<usize>> {
    let mut seen: Vec<Vec<usize>> = Vec::with_capacity(parents.len());
    for (token, &parent) in parents.iter().enumerate() {
        let mut all = if parent < 0 { vec![] } else { seen[parent as usize].clone() };
        all.push(token);
        seen.push(all);
    }
    seen
}

fn pick(x: &[f32], places: &[usize], width: usize) -> Vec<f32> {
    places.iter().flat_map(|place| &x[place * width..][..width]).copied().collect()
}
