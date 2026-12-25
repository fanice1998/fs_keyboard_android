//! What `com.fskeyboard.ime.decoder.FeixueNet` calls. Nothing here may take the keyboard down: bad arguments and
//! panics become a number below zero.

use crate::{Error, Network};
use std::ffi::c_void;
use std::panic::{catch_unwind, AssertUnwindSafe};

/// The table of functions that Java gives. Only two are used, by their fixed places in the JNI specification.
type Environment = *const *const [*const c_void; 233];
type Object = *mut c_void;

const GET_DIRECT_BUFFER_ADDRESS: usize = 230;
const GET_DIRECT_BUFFER_CAPACITY: usize = 231;

const STOPPED: i32 = -1;
const BAD_INPUT: i32 = -2;
const BROKEN: i32 = -3;

/// Where a direct buffer is and how many elements it has.
unsafe fn direct(environment: Environment, buffer: Object) -> Option<(*mut u8, usize)> {
    if buffer.is_null() {
        return None;
    }
    let table = &**environment;
    let address: extern "system" fn(Environment, Object) -> *mut u8 = std::mem::transmute(table[GET_DIRECT_BUFFER_ADDRESS]);
    let capacity: extern "system" fn(Environment, Object) -> i64 = std::mem::transmute(table[GET_DIRECT_BUFFER_CAPACITY]);
    let (start, size) = (address(environment, buffer), capacity(environment, buffer));
    if start.is_null() || size < 0 {
        return None;
    }
    Some((start, size as usize))
}

/// A network over a mapped file, or 0. The caller keeps `file` until [`close`].
#[export_name = "Java_com_fskeyboard_ime_decoder_FeixueNet_open"]
unsafe extern "system" fn open(environment: Environment, _: Object, file: Object) -> i64 {
    let opened = catch_unwind(AssertUnwindSafe(|| {
        let (start, size) = direct(environment, file)?;
        Network::open(start, size).ok()
    }));
    match opened {
        Ok(Some(network)) => Box::into_raw(Box::new(network)) as i64,
        _ => 0,
    }
}

/// Scores the first `size` numbers of `input` and writes the scores to `output`. How many there are, or why not.
#[export_name = "Java_com_fskeyboard_ime_decoder_FeixueNet_score"]
unsafe extern "system" fn score(environment: Environment, _: Object, network: i64, input: Object, size: i32, output: Object) -> i32 {
    if network == 0 {
        return BAD_INPUT;
    }
    let network = &*(network as *const Network);
    let scored = catch_unwind(AssertUnwindSafe(|| {
        let (Some((input, bytes)), Some((output, room))) = (direct(environment, input), direct(environment, output)) else {
            return BAD_INPUT;
        };
        let (input, output) = (input as *const i32, output as *mut f32);
        if size <= 0 || size as usize > bytes / 4 || !input.is_aligned() || !output.is_aligned() {
            return BAD_INPUT;
        }
        match network.score(std::slice::from_raw_parts(input, size as usize)) {
            Ok(scores) if scores.len() <= room / 4 => {
                output.copy_from_nonoverlapping(scores.as_ptr(), scores.len());
                scores.len() as i32
            }
            Err(Error::Stopped) => STOPPED,
            _ => BAD_INPUT,
        }
    }));
    scored.unwrap_or(BROKEN)
}

/// Writes the ways the text may go on to `output`, `steps + 3` numbers each: the score, 1 when the mark ended it
/// or else 0, how many characters it has, then the characters, filled up with 0. How many ways there are, or why not.
#[export_name = "Java_com_fskeyboard_ime_decoder_FeixueNet_goOn"]
unsafe extern "system" fn go_on(environment: Environment, _: Object, network: i64, input: Object, size: i32, output: Object) -> i32 {
    if network == 0 {
        return BAD_INPUT;
    }
    let network = &*(network as *const Network);
    let found = catch_unwind(AssertUnwindSafe(|| {
        let (Some((input, bytes)), Some((output, room))) = (direct(environment, input), direct(environment, output)) else {
            return BAD_INPUT;
        };
        let (input, output) = (input as *const i32, output as *mut f32);
        if size < 3 || size as usize > bytes / 4 || !input.is_aligned() || !output.is_aligned() {
            return BAD_INPUT;
        }
        let numbers = std::slice::from_raw_parts(input, size as usize);
        let steps = numbers[2].max(0) as usize;
        match network.go_on(numbers) {
            Ok(ways) if ways.len() * (steps + 3) <= room / 4 => {
                for (at, way) in ways.iter().enumerate() {
                    let row = std::slice::from_raw_parts_mut(output.add(at * (steps + 3)), steps + 3);
                    row.fill(0.0);
                    row[0] = way.score;
                    row[1] = if way.ended { 1.0 } else { 0.0 };
                    row[2] = way.characters.len() as f32;
                    for (cell, &character) in row[3..].iter_mut().zip(&way.characters) {
                        *cell = character as f32;
                    }
                }
                ways.len() as i32
            }
            Err(Error::Stopped) => STOPPED,
            _ => BAD_INPUT,
        }
    }));
    found.unwrap_or(BROKEN)
}

/// Makes a [`score`] that is running return early. Until it is called with 0, every later one does as well.
#[export_name = "Java_com_fskeyboard_ime_decoder_FeixueNet_stop"]
unsafe extern "system" fn stop(_: Environment, _: Object, network: i64, stop: u8) {
    if network != 0 {
        (*(network as *const Network)).stop.set(stop != 0);
    }
}

/// Nothing may use the network during this or after it.
#[export_name = "Java_com_fskeyboard_ime_decoder_FeixueNet_close"]
unsafe extern "system" fn close(_: Environment, _: Object, network: i64) {
    if network != 0 {
        drop(Box::from_raw(network as *mut Network));
    }
}
