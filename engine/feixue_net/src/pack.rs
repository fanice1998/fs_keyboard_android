//! Turns the networks as they are published into the files [`crate::file`] describes.
//!
//! - 選字 comes as an ONNX file with 32-bit floats. The matrices become 8 bits.
//! - 會意 comes as BopoMola's SJTL0006 (see its docs/spec/models.md), which has 8 bits and a scale per input already.

use crate::file::{Scales, Writer, READING, TEXT};
use std::collections::HashMap;

/// Inputs that share a scale, see [`crate::matrix`]. More of them make a run faster and its scores less exact:
/// at 128, 選字 is off by a third more, and 會意 by next to nothing.
const READING_BLOCK: usize = 64;
const TEXT_BLOCK: usize = 128;

type Failure = String;

/// A tensor of the ONNX file.
struct Tensor<'a> {
    shape: Vec<usize>,
    raw: &'a [u8],
    kind: u64,
}

impl Tensor<'_> {
    fn floats(&self) -> Vec<f32> {
        assert_eq!(self.kind, 1, "not 32-bit floats");
        self.raw.chunks_exact(4).map(|b| f32::from_le_bytes(b.try_into().unwrap())).collect()
    }

    fn integers(&self) -> Vec<i64> {
        assert_eq!(self.kind, 7, "not 64-bit integers");
        self.raw.chunks_exact(8).map(|b| i64::from_le_bytes(b.try_into().unwrap())).collect()
    }
}

/// The fields of a protobuf message: number, value of a number, bytes of anything longer.
fn fields(mut message: &[u8]) -> Vec<(u64, u64, &[u8])> {
    fn number(message: &mut &[u8]) -> u64 {
        let mut value = 0;
        for shift in (0..64).step_by(7) {
            let byte = message[0];
            *message = &message[1..];
            value |= ((byte & 127) as u64) << shift;
            if byte < 128 {
                break;
            }
        }
        value
    }
    let mut fields = vec![];
    while !message.is_empty() {
        let key = number(&mut message);
        let (value, size) = match key & 7 {
            0 => (number(&mut message), 0),
            1 => (0, 8),
            2 => (0, number(&mut message) as usize),
            5 => (0, 4),
            other => panic!("field of kind {other}"),
        };
        let (bytes, rest) = message.split_at(size);
        fields.push((key >> 3, value, bytes));
        message = rest;
    }
    fields
}

fn tensor(message: &[u8]) -> (&str, Tensor<'_>) {
    let (mut name, mut tensor) = ("", Tensor { shape: vec![], raw: &[], kind: 0 });
    for (field, value, bytes) in fields(message) {
        match field {
            1 if bytes.is_empty() => tensor.shape.push(value as usize),
            1 => tensor.shape.extend(fields_of_numbers(bytes)),
            2 => tensor.kind = value,
            8 => name = std::str::from_utf8(bytes).unwrap(),
            9 => tensor.raw = bytes,
            _ => {}
        }
    }
    (name, tensor)
}

/// Numbers written without a key in between.
fn fields_of_numbers(bytes: &[u8]) -> Vec<usize> {
    let mut numbers = vec![0];
    let mut shift = 0;
    for &byte in bytes {
        *numbers.last_mut().unwrap() |= ((byte & 127) as usize) << shift;
        shift += 7;
        if byte < 128 {
            numbers.push(0);
            shift = 0;
        }
    }
    numbers.pop();
    numbers
}

/// Floats [inputs][outputs], or the other way round when `turned`, to 8 bits with a scale per output.
///
/// `inputs_differ` is for the table of characters. A few of its 512 inputs are many times larger than the others for
/// every character, and next to them the others would be rounded to almost nothing, so each input is brought to the
/// same size first. The scores are then off by less than half as much. The other matrices only get worse from it.
fn rounded(writer: &mut Writer, tensor: &Tensor, turned: bool, inputs_differ: bool) {
    let values = tensor.floats();
    let (rows, columns) = (tensor.shape[0], tensor.shape[1]);
    let (inputs, outputs) = if turned { (columns, rows) } else { (rows, columns) };
    let raw = |input: usize, output: usize| values[if turned { output * columns + input } else { input * columns + output }];
    let largest = |sizes: &mut dyn Iterator<Item = f32>| match sizes.fold(0f32, |most, x| most.max(x.abs())) {
        0.0 => 1.0,
        most => most,
    };
    let input_scales: Vec<f32> = (0..inputs)
        .map(|input| if inputs_differ { largest(&mut (0..outputs).map(|output| raw(input, output))) } else { 1.0 })
        .collect();
    let at = |input: usize, output: usize| raw(input, output) / input_scales[input];
    let scales: Vec<f32> =
        (0..outputs).map(|output| largest(&mut (0..inputs).map(|input| at(input, output))) / 127.0).collect();
    let by_input = if inputs_differ { Scales::Each(&input_scales) } else { Scales::None(inputs) };
    writer.matrix(by_input, Scales::Each(&scales), |input, output| {
        (at(input, output) / scales[output]).round_ties_even().clamp(-127.0, 127.0) as i8
    });
}

pub fn reading(onnx: &[u8]) -> Result<Vec<u8>, Failure> {
    let graph = fields(onnx).into_iter().find(|f| f.0 == 7).ok_or("no graph")?.2;
    let parts = fields(graph);
    let tensors: HashMap<&str, Tensor> = parts.iter().filter(|f| f.0 == 5).map(|f| tensor(f.2)).collect();
    let get = |name: &str| tensors.get(name).ok_or(format!("no {name}"));

    // The network must be the one that `reading.rs` works out.
    let answers: Vec<i64> = [4, 6].into_iter().chain(8..27865).collect();
    if get("out_ids")?.integers() != answers {
        return Err("other answers than expected".into());
    }
    let mut matrices = vec![];
    for (_, _, node) in parts.iter().filter(|f| f.0 == 1) {
        let node = fields(node);
        let inputs: Vec<&str> = node.iter().filter(|f| f.0 == 1).map(|f| std::str::from_utf8(f.2).unwrap()).collect();
        if node.iter().any(|f| f.0 == 4 && f.2 == b"MatMul") {
            matrices.extend(tensors.get(inputs[1]));
        }
    }
    let characters = get("m.network.decoder.weight")?;
    let (known, width) = (characters.shape[0], characters.shape[1]);
    if matrices.len() % 6 != 0 || matrices.is_empty() {
        return Err(format!("{} matrices", matrices.len()));
    }
    let turns = get("expand")?.floats();
    let (syllables, tones) = (get("m.base_embedding.weight")?, get("m.tone_embedding.weight")?);

    let mut writer = Writer::new(READING);
    for size in [READING_BLOCK, width, 2 * turns.len(), matrices.len() / 6, known, syllables.shape[0], tones.shape[0], matrices[5].shape[0]] {
        writer.number(size);
    }
    writer.floats(&turns);
    rounded(&mut writer, characters, true, true);
    writer.floats(&get("val_779")?.floats());
    writer.floats(&syllables.floats());
    writer.floats(&tones.floats());
    writer.floats(&get("m.type_embedding.weight")?.floats());
    writer.floats(&get("m.network.model.embeddings.norm.weight")?.floats());
    for (layer, six) in matrices.chunks_exact(6).enumerate() {
        let name = format!("m.network.model.layers.{layer}");
        if layer > 0 {
            writer.floats(&get(&format!("{name}.attn_norm.weight"))?.floats());
        }
        six[..4].iter().for_each(|matrix| rounded(&mut writer, matrix, false, false));
        writer.floats(&get(&format!("{name}.mlp_norm.weight"))?.floats());
        six[4..].iter().for_each(|matrix| rounded(&mut writer, matrix, false, false));
    }
    writer.floats(&get("m.network.model.final_norm.weight")?.floats());
    rounded(&mut writer, get("m.network.lm_head.dense.weight")?, true, false);
    writer.floats(&get("m.network.lm_head.norm.weight")?.floats());
    Ok(writer.0)
}

/// 會意 for the keyboard: the network, the characters it knows, and what else the keyboard has to know about it.
pub struct TextFiles {
    pub network: Vec<u8>,
    pub characters: String,
    pub settings: String,
}

/// What is not read yet of an SJTL0006 file.
struct Rest<'a>(&'a [u8]);

impl<'a> Rest<'a> {
    fn take(&mut self, bytes: usize) -> Result<&'a [u8], Failure> {
        if bytes > self.0.len() {
            return Err("shorter than its header says".into());
        }
        let (front, rest) = self.0.split_at(bytes);
        self.0 = rest;
        Ok(front)
    }

    fn floats(&mut self, count: usize) -> Result<Vec<f32>, Failure> {
        Ok(self.take(4 * count)?.chunks_exact(4).map(|b| f32::from_le_bytes(b.try_into().unwrap())).collect())
    }

    /// Weights and bias.
    fn norm(&mut self, writer: &mut Writer, width: usize) -> Result<(), Failure> {
        writer.floats(&self.floats(width)?);
        writer.floats(&self.floats(width)?);
        Ok(())
    }

    /// A matrix with a scale per input, and a bias.
    fn linear(&mut self, writer: &mut Writer, inputs: usize, outputs: usize) -> Result<(), Failure> {
        let (weights, scales) = (self.take(inputs * outputs)?, self.floats(inputs)?);
        writer.matrix(Scales::Each(&scales), Scales::None(outputs), |input, output| weights[input * outputs + output] as i8);
        writer.floats(&self.floats(outputs)?);
        Ok(())
    }
}

pub fn text(sjtl: &[u8]) -> Result<TextFiles, Failure> {
    const HEADER: usize = 256;
    /// Pad, unknown and beginning in front of the characters, the separator after them.
    const SPECIAL: usize = 4;
    /// Share in the score of a sentence, chosen on typed sentences.
    const WEIGHT: &str = "2.5";
    if sjtl.len() < HEADER || &sjtl[..8] != b"SJTL0006" {
        return Err("not an SJTL0006 file".into());
    }
    let number = |at: usize| u32::from_le_bytes(sjtl[at..at + 4].try_into().unwrap()) as usize;
    let [weight_kind, layers, heads, width, longest, known] = [12, 16, 20, 24, 28, 32].map(number);
    let [before, flags, boundary] = [244, 248, 252].map(number);
    if weight_kind != 1 || flags != 1 {
        return Err("another kind of SJTL0006 file".into());
    }

    let mut rest = Rest(&sjtl[HEADER..]);
    let characters: String = rest
        .take(4 * (known - SPECIAL))?
        .chunks_exact(4)
        .map(|b| char::from_u32(u32::from_le_bytes(b.try_into().unwrap())).ok_or("not a character"))
        .collect::<Result<_, _>>()?;

    let mut writer = Writer::new(TEXT);
    for size in [TEXT_BLOCK, width, heads, layers, known, longest] {
        writer.number(size);
    }
    // One row per character, which is an output here and has the scale.
    let (weights, scales) = (rest.take(known * width)?, rest.floats(known)?);
    writer.matrix(Scales::None(width), Scales::Each(&scales), |input, output| weights[output * width + input] as i8);
    let (weights, scales) = (rest.take(longest * width)?, rest.floats(longest)?);
    let places: Vec<f32> = weights.iter().enumerate().map(|(i, &w)| w as i8 as f32 * scales[i / width]).collect();
    writer.floats(&places);
    rest.norm(&mut writer, width)?;
    for _ in 0..layers {
        rest.norm(&mut writer, width)?;
        rest.linear(&mut writer, width, 3 * width)?;
        rest.linear(&mut writer, width, width)?;
        rest.norm(&mut writer, width)?;
        rest.linear(&mut writer, width, 4 * width)?;
        rest.linear(&mut writer, 4 * width, width)?;
    }
    if !rest.0.is_empty() {
        return Err("longer than its header says".into());
    }
    let settings = format!(
        "{{\"ctx\": {longest}, \"left_len\": {before}, \"boundary_k\": {boundary}, \"vocab_size\": {known}, \
         \"sep_id\": {}, \"bos\": 2, \"unk\": 1, \"pad\": 0, \"format\": 2, \"weight\": {WEIGHT}}}",
        known - 1,
    );
    Ok(TextFiles { network: writer.0, characters, settings })
}
