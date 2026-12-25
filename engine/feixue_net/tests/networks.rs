//! Both networks at a tiny size with made-up weights: what they do with a run, not what they know.

use feixue_net::file::{Scales, Writer, READING, TEXT};
use feixue_net::{Error, Network};

struct Random(u32);

impl Random {
    fn next(&mut self) -> u32 {
        self.0 = self.0.wrapping_mul(1664525).wrapping_add(1013904223);
        self.0 >> 16
    }

    fn floats(&mut self, count: usize) -> Vec<f32> {
        (0..count).map(|_| self.next() as f32 / 32768.0 - 1.0).collect()
    }
}

const WIDTH: usize = 16;
const KNOWN: usize = 21;

fn floats(writer: &mut Writer, random: &mut Random, count: usize) {
    writer.floats(&random.floats(count));
}

/// Scales per input, per output or both.
#[derive(Clone, Copy, PartialEq)]
enum By {
    Input,
    Output,
    Both,
}

fn matrix(writer: &mut Writer, random: &mut Random, inputs: usize, outputs: usize, by: By) {
    let mut some = |count: usize| -> Vec<f32> { random.floats(count).iter().map(|x| x.abs() / 14.0 + 0.03).collect() };
    let (by_input, by_output) = (some(inputs), some(outputs));
    let weights: Vec<i8> = (0..inputs * outputs).map(|_| random.next() as u8 as i8).collect();
    let input_scales = if by == By::Output { Scales::None(inputs) } else { Scales::Each(&by_input) };
    let output_scales = if by == By::Input { Scales::None(outputs) } else { Scales::Each(&by_output) };
    writer.matrix(input_scales, output_scales, |input, output| weights[input * outputs + output]);
}

fn reading() -> Vec<u8> {
    let (mut writer, mut random) = (Writer::new(READING), Random(1));
    let (w, r) = (&mut writer, &mut random);
    let (syllables, tones, gate) = (5, 6, 24);
    for size in [8, WIDTH, 8, 2, KNOWN, syllables, tones, gate] {
        w.number(size);
    }
    floats(w, r, 4);
    matrix(w, r, WIDTH, KNOWN, By::Both);
    floats(w, r, KNOWN);
    floats(w, r, syllables * WIDTH);
    floats(w, r, tones * WIDTH);
    floats(w, r, 3 * WIDTH);
    floats(w, r, WIDTH);
    for layer in 0..2 {
        if layer > 0 {
            floats(w, r, WIDTH);
        }
        for _ in 0..4 {
            matrix(w, r, WIDTH, WIDTH, By::Output);
        }
        floats(w, r, WIDTH);
        matrix(w, r, WIDTH, 2 * gate, By::Output);
        matrix(w, r, gate, WIDTH, By::Output);
    }
    floats(w, r, WIDTH);
    matrix(w, r, WIDTH, WIDTH, By::Output);
    floats(w, r, WIDTH);
    writer.0
}

fn text() -> Vec<u8> {
    let (mut writer, mut random) = (Writer::new(TEXT), Random(2));
    let (w, r) = (&mut writer, &mut random);
    let longest = 9;
    for size in [8, WIDTH, 2, 2, KNOWN, longest] {
        w.number(size);
    }
    matrix(w, r, WIDTH, KNOWN, By::Both);
    floats(w, r, longest * WIDTH);
    floats(w, r, WIDTH);
    floats(w, r, WIDTH);
    for _ in 0..2 {
        for (inputs, outputs, norm) in [(1, 3, true), (1, 1, false), (1, 4, true), (4, 1, false)] {
            if norm {
                floats(w, r, WIDTH);
                floats(w, r, WIDTH);
            }
            matrix(w, r, inputs * WIDTH, outputs * WIDTH, By::Input);
            floats(w, r, outputs * WIDTH);
        }
    }
    writer.0
}

fn open(file: &[u8]) -> Result<Network, Error> {
    // Every test keeps its file until the end.
    unsafe { Network::open(file.as_ptr(), file.len()) }
}

/// Tokens as (character, syllable, tone, kind, parent), places asked, and rows of (index in asked, character).
fn question(tokens: &[[i32; 5]], asked: &[i32], rows: &[&[(i32, i32)]]) -> Vec<i32> {
    let mut input = vec![tokens.len() as i32, asked.len() as i32, rows.len() as i32, rows[0].len() as i32];
    for field in 0..5 {
        input.extend(tokens.iter().map(|token| token[field]));
    }
    input.extend(asked);
    input.extend(rows.iter().flat_map(|row| row.iter()).map(|pair| pair.0));
    input.extend(rows.iter().flat_map(|row| row.iter()).map(|pair| pair.1));
    input
}

const STEM: [[i32; 5]; 2] = [[1, 0, 0, 0, -1], [9, 0, 0, 0, 0]];

/// Two readings behind the same text, the second with two answers to its first place.
fn tree() -> Vec<i32> {
    let tokens = [&STEM[..], &[[0, 2, 1, 1, 1], [3, 0, 0, 0, 2], [0, 4, 5, 1, 1], [3, 0, 0, 0, 4], [11, 0, 0, 2, 3], [12, 0, 0, 2, 5], [13, 0, 0, 2, 5]]].concat();
    question(&tokens, &[3, 5, 6, 7, 8], &[&[(0, 11), (2, 8)], &[(1, 12), (3, 20)], &[(1, 13), (4, 20)]])
}

fn alone(syllable: i32, tone: i32, first: i32, second: i32) -> Vec<i32> {
    let tokens = [&STEM[..], &[[0, syllable, tone, 1, 1], [3, 0, 0, 0, 2], [first, 0, 0, 2, 3]]].concat();
    question(&tokens, &[3, 4], &[&[(0, first), (1, second)]])
}

#[test]
fn questions_of_a_run_do_not_change_each_other() {
    let file = reading();
    let network = open(&file).unwrap();
    let together = network.score(&tree()).unwrap();
    let each = [alone(2, 1, 11, 8), alone(4, 5, 12, 20), alone(4, 5, 13, 20)];
    let each: Vec<f32> = each.iter().map(|input| network.score(input).unwrap()[0]).collect();
    assert_eq!(together, each);
    assert!(together.iter().all(|score| score.is_finite() && *score < 0.0));
}

/// CI runs this on x86 and on ARM. A score that differs in its last bit can put another sentence first.
#[test]
fn scores_are_the_same_on_every_processor() {
    let bits = |file: Vec<u8>, input: &[i32]| -> Vec<u32> {
        let scores = open(&file).unwrap().score(input).unwrap();
        scores.iter().map(|score| score.to_bits()).collect()
    };
    assert_eq!(bits(reading(), &tree()), [3230914499, 3231403002, 3236897148]);
    assert_eq!(bits(text(), &[2, 2, 3, 2, 11, 4, 5, 6, 9, 5, 7]), [3237691646, 3236945428]);
}

#[test]
fn a_reading_and_its_answer_are_read() {
    let file = reading();
    let network = open(&file).unwrap();
    let score = |input: Vec<i32>| network.score(&input).unwrap()[0];
    let one = score(alone(2, 1, 11, 8));
    assert_ne!(one, score(alone(3, 1, 11, 8)));
    assert_ne!(one, score(alone(2, 2, 11, 8)));
    assert_ne!(one, score(alone(2, 1, 12, 8)));
}

#[test]
fn chances_of_all_answers_add_up_to_one() {
    let file = reading();
    let network = open(&file).unwrap();
    let rows: Vec<[(i32, i32); 1]> = [4, 6].into_iter().chain(8..KNOWN as i32).map(|answer| [(0, answer)]).collect();
    let rows: Vec<&[(i32, i32)]> = rows.iter().map(|row| &row[..]).collect();
    let total: f32 = network.score(&question(&STEM, &[1], &rows)).unwrap().iter().map(|score| score.exp()).sum();
    assert!((total - 1.0).abs() < 1e-5, "{total}");

    let file = text();
    let network = open(&file).unwrap();
    let input: Vec<i32> = [3, KNOWN as i32, 1, 2, 7, 5].into_iter().chain(0..KNOWN as i32).collect();
    let total: f32 = network.score(&input).unwrap().iter().map(|score| 10f32.powf(*score)).sum();
    assert!((total - 1.0).abs() < 1e-5, "{total}");
}

#[test]
fn sentences_of_a_run_do_not_change_each_other() {
    let file = text();
    let network = open(&file).unwrap();
    let sentences = [[4, 5, 6], [4, 5, 7], [9, 5, 6], [20, 0, 1], [8, 8, 8]];
    let input: Vec<i32> = [2, 5, 3, 2, 11].into_iter().chain(sentences.concat()).collect();
    let each: Vec<f32> = sentences
        .iter()
        .map(|one| network.score(&[&[2, 1, 3, 2, 11], &one[..]].concat()).unwrap()[0])
        .collect();
    assert_eq!(network.score(&input).unwrap(), each);
    // The text in front counts, and so does the order.
    assert_ne!(network.score(&[2, 1, 3, 11, 2, 4, 5, 6]).unwrap()[0], each[0]);
}

#[test]
fn a_stopped_network_says_so_until_it_may_run_again() {
    for (file, input) in [(reading(), tree()), (text(), vec![1, 1, 2, 2, 4, 5])] {
        let network = open(&file).unwrap();
        let scores = network.score(&input).unwrap();
        network.stop.set(true);
        assert_eq!(network.score(&input), Err(Error::Stopped));
        network.stop.set(false);
        assert_eq!(network.score(&input), Ok(scores));
    }
}

#[test]
fn numbers_out_of_range_are_refused() {
    for (file, input) in [(reading(), tree()), (text(), vec![2, 2, 3, 2, 11, 4, 5, 6, 4, 5, 7])] {
        let network = open(&file).unwrap();
        assert!(network.score(&input).is_ok());
        for at in 0..input.len() {
            for wrong in [-2, i32::MIN, KNOWN as i32 + 100, i32::MAX] {
                let mut input = input.clone();
                input[at] = wrong;
                assert_eq!(network.score(&input), Err(Error::BadInput), "{wrong} at {at}");
            }
            assert_eq!(network.score(&input[..at]), Err(Error::BadInput), "cut at {at}");
        }
        assert_eq!(network.score(&[&input[..], &[0]].concat()), Err(Error::BadInput));
    }
    // More than there are places for.
    let file = text();
    assert_eq!(open(&file).unwrap().score(&[7, 1, 3, 2, 3, 4, 5, 6, 7, 8, 1, 2, 3]), Err(Error::BadInput));
}

#[test]
fn a_cut_or_strange_file_does_not_open() {
    for file in [reading(), text()] {
        for length in 0..file.len() {
            assert!(open(&file[..length]).is_err(), "cut at {length}");
        }
        assert!(open(&[&file[..], &[0]].concat()).is_err());
        for at in 0..12 {
            let mut file = file.clone();
            file[at] ^= 64;
            assert!(open(&file).is_err(), "changed at {at}");
        }
        // Sizes nobody meant must not crash either.
        for at in 12..44 {
            for value in [0, 1, 127, 255] {
                let mut file = file.clone();
                file[at] = value;
                let _ = open(&file);
            }
        }
    }
}

/// 會意 going on after [2, 11] with 3 ways of at most 4 characters; 20 is the mark, ids below 3 are never written.
const GO_ON: [i32; 7] = [2, 3, 4, 20, 3, 2, 11];

#[test]
fn ways_to_go_on_are_scored_like_the_sentences_they_write() {
    let file = text();
    let network = open(&file).unwrap();
    let ways = network.go_on(&GO_ON).unwrap();
    assert!(!ways.is_empty() && ways.len() <= 3);
    assert!(ways.windows(2).all(|pair| pair[0].score >= pair[1].score));
    for way in &ways {
        assert!(way.characters.iter().all(|&character| (3..20).contains(&character)), "{way:?}");
        assert!(way.ended || way.characters.len() == 4, "{way:?}");
        let written = if way.ended { [&way.characters[..], &[20]].concat() } else { way.characters.clone() };
        let input = [&[2, 1, written.len() as i32, 2, 11][..], &written].concat();
        let score = network.score(&input).unwrap()[0];
        assert!((score - way.score).abs() < 1e-4, "{score} {way:?}");
    }
    // The same every time.
    assert_eq!(network.go_on(&GO_ON).unwrap(), ways);
}

#[test]
fn going_on_stops_and_refuses_what_does_not_fit() {
    let file = text();
    let network = open(&file).unwrap();
    network.stop.set(true);
    assert_eq!(network.go_on(&GO_ON), Err(Error::Stopped));
    network.stop.set(false);
    assert!(network.go_on(&GO_ON).is_ok());
    // A mark or text the network does not know, more places than it has, a cut input.
    assert_eq!(network.go_on(&[2, 3, 4, KNOWN as i32, 3, 2, 11]), Err(Error::BadInput));
    assert_eq!(network.go_on(&[2, 3, 4, 20, 3, 2, KNOWN as i32]), Err(Error::BadInput));
    assert_eq!(network.go_on(&[2, 3, 8, 20, 3, 2, 11]), Err(Error::BadInput));
    assert_eq!(network.go_on(&GO_ON[..6]), Err(Error::BadInput));
    let file = reading();
    assert_eq!(open(&file).unwrap().go_on(&GO_ON), Err(Error::BadInput));
}
