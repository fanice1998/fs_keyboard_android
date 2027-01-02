//! What `com.fskeyboard.ime.voice.VoiceNet` calls. Nothing here may take the keyboard down: bad arguments and
//! panics become 0, null or a number below zero.

use crate::{Ear, Voice};
use std::ffi::c_void;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::Path;
use std::ptr::null_mut;
use std::sync::Arc;

/// The table of functions that Java gives. Only these are used, by their fixed places in the JNI specification.
type Environment = *const *const [*const c_void; 233];
type Object = *mut c_void;

const NEW_STRING: usize = 163;
const GET_STRING_LENGTH: usize = 164;
const GET_ARRAY_LENGTH: usize = 171;
const GET_SHORT_ARRAY_REGION: usize = 202;
const GET_STRING_REGION: usize = 220;

const BROKEN: i32 = -1;

unsafe fn text_of(environment: Environment, string: Object) -> Option<String> {
    if string.is_null() {
        return None;
    }
    let table = &**environment;
    let length: extern "system" fn(Environment, Object) -> i32 = std::mem::transmute(table[GET_STRING_LENGTH]);
    let region: extern "system" fn(Environment, Object, i32, i32, *mut u16) = std::mem::transmute(table[GET_STRING_REGION]);
    let size = length(environment, string);
    let mut units = vec![0u16; usize::try_from(size).ok()?];
    region(environment, string, 0, size, units.as_mut_ptr());
    String::from_utf16(&units).ok()
}

unsafe fn string_of(environment: Environment, text: &str) -> Object {
    let new: extern "system" fn(Environment, *const u16, i32) -> Object = std::mem::transmute((**environment)[NEW_STRING]);
    let units: Vec<u16> = text.encode_utf16().collect();
    new(environment, units.as_ptr(), units.len() as i32)
}

/// The model in the two files, or 0.
#[export_name = "Java_com_fskeyboard_ime_voice_VoiceNet_open"]
unsafe extern "system" fn open(environment: Environment, _: Object, model: Object, vad: Object) -> i64 {
    let opened = catch_unwind(AssertUnwindSafe(|| {
        let (model, vad) = (text_of(environment, model)?, text_of(environment, vad)?);
        Voice::open(Path::new(&model), Path::new(&vad)).ok()
    }));
    match opened {
        Ok(Some(voice)) => Arc::into_raw(Arc::new(voice)) as i64,
        _ => 0,
    }
}

/// Starts to listen for `language`, or answers 0. `hints` has one word on a line.
#[export_name = "Java_com_fskeyboard_ime_voice_VoiceNet_begin"]
unsafe extern "system" fn begin(environment: Environment, _: Object, voice: i64, language: Object, hints: Object) -> i64 {
    if voice == 0 {
        return 0;
    }
    let begun = catch_unwind(AssertUnwindSafe(|| {
        let (language, hints) = (text_of(environment, language)?, text_of(environment, hints)?);
        let hints: Vec<&str> = hints.lines().filter(|line| !line.trim().is_empty()).collect();
        let voice = voice as *const Voice;
        // The Ear holds the model too, so closing it in between is safe.
        Arc::increment_strong_count(voice);
        Ear::new(Arc::from_raw(voice), &language, &hints).ok()
    }));
    match begun {
        Ok(Some(ear)) => Box::into_raw(Box::new(ear)) as i64,
        _ => 0,
    }
}

/// The first `size` numbers of `sound`. How likely there is a voice in them, from 0 to 100, or a number below zero.
#[export_name = "Java_com_fskeyboard_ime_voice_VoiceNet_hear"]
unsafe extern "system" fn hear(environment: Environment, _: Object, ear: i64, sound: Object, size: i32) -> i32 {
    if ear == 0 || sound.is_null() {
        return BROKEN;
    }
    let heard = catch_unwind(AssertUnwindSafe(|| {
        let table = &**environment;
        let length: extern "system" fn(Environment, Object) -> i32 = std::mem::transmute(table[GET_ARRAY_LENGTH]);
        let region: extern "system" fn(Environment, Object, i32, i32, *mut i16) = std::mem::transmute(table[GET_SHORT_ARRAY_REGION]);
        if size < 0 || size > length(environment, sound) {
            return BROKEN;
        }
        let mut samples = vec![0i16; size as usize];
        region(environment, sound, 0, size, samples.as_mut_ptr());
        let chance = (*(ear as *mut Ear)).hear(&samples);
        (chance.clamp(0.0, 1.0) * 100.0) as i32
    }));
    heard.unwrap_or(BROKEN)
}

/// The sound is over: after this [`text`] does not change any more. False when it went wrong.
#[export_name = "Java_com_fskeyboard_ime_voice_VoiceNet_finish"]
unsafe extern "system" fn finish(_: Environment, _: Object, ear: i64) -> u8 {
    if ear == 0 {
        return 0;
    }
    catch_unwind(AssertUnwindSafe(|| (*(ear as *mut Ear)).finish())).is_ok() as u8
}

/// What was said so far, or null.
#[export_name = "Java_com_fskeyboard_ime_voice_VoiceNet_text"]
unsafe extern "system" fn text(environment: Environment, _: Object, ear: i64) -> Object {
    if ear == 0 {
        return null_mut();
    }
    match catch_unwind(AssertUnwindSafe(|| (*(ear as *const Ear)).text())) {
        Ok(text) => string_of(environment, &text),
        Err(_) => null_mut(),
    }
}

/// Nothing may use the ear during this or after it.
#[export_name = "Java_com_fskeyboard_ime_voice_VoiceNet_end"]
unsafe extern "system" fn end(_: Environment, _: Object, ear: i64) {
    if ear != 0 {
        let _ = catch_unwind(AssertUnwindSafe(|| drop(Box::from_raw(ear as *mut Ear))));
    }
}

/// Nothing may start to listen with the model after this. What is listening already goes on.
#[export_name = "Java_com_fskeyboard_ime_voice_VoiceNet_close"]
unsafe extern "system" fn close(_: Environment, _: Object, voice: i64) {
    if voice != 0 {
        let _ = catch_unwind(AssertUnwindSafe(|| drop(Arc::from_raw(voice as *const Voice))));
    }
}
