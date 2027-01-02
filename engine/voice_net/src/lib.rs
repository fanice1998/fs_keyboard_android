//! Offline voice typing: microphone sound in, text out. The recognition is TinyASR's (Apache License 2.0); this
//! keeps what the keyboard needs of it, see `docs/voice.md`.

mod jni;

use std::mem::transmute;
use std::path::Path;
use std::sync::Arc;
use tinyasr::{Event, Models, Options, Session, Vad, VadState, Word};

/// Samples the voice detector looks at in one go, 32 ms.
const LOOK: usize = 512;

/// The model files, read into memory. Several [`Ear`]s can use them.
pub struct Voice {
    models: Models,
    /// TinyASR keeps what its own detector says to itself, so the silence at the end is found with a second one.
    vad: Vad,
}

impl Voice {
    pub fn open(model: &Path, vad: &Path) -> Result<Voice, String> {
        let bytes = std::fs::read(vad).map_err(|error| error.to_string())?;
        Ok(Voice { models: Models::load_file(model, vad)?, vad: Vad::from_onnx(&bytes)? })
    }
}

/// Listens to one person speaking once.
pub struct Ear {
    /// Borrows from `voice`, so it comes first: fields are dropped in this order.
    session: Session<'static>,
    state: VadState,
    /// Samples that do not fill a [`LOOK`] yet.
    rest: Vec<f32>,
    /// Words that will not change any more, and the ones that still may.
    sure: Vec<Word>,
    open: Vec<Word>,
    voice: Arc<Voice>,
}

impl Ear {
    /// `hints` are words that may well be said, like names and English words in a Chinese sentence.
    pub fn new(voice: Arc<Voice>, language: &str, hints: &[&str]) -> Result<Ear, String> {
        // SAFETY: the models are behind an Arc that this Ear keeps for as long as the session lives.
        let models: &'static Models = unsafe { transmute::<&Models, &'static Models>(&voice.models) };
        let mut session = Session::new(models, language, Options::default())?;
        if !hints.is_empty() {
            // One text with all words, the way the library takes a title or a caption.
            session.set_context(&[(&hints.join(" "), 1.3)], tinyasr::DEFAULT_CONTEXT_SCORE);
        }
        Ok(Ear { session, state: VadState::new(), rest: Vec::new(), sure: Vec::new(), open: Vec::new(), voice })
    }

    /// Takes the next sound, 16,000 samples a second. Answers how likely a voice is in it, from 0 to 1.
    pub fn hear(&mut self, sound: &[i16]) -> f32 {
        let samples: Vec<f32> = sound.iter().map(|&sample| sample as f32 / 32768.0).collect();
        self.rest.extend_from_slice(&samples);
        let whole = self.rest.len() / LOOK * LOOK;
        let mut voiced = 0f32;
        for look in self.rest[..whole].chunks_exact(LOOK) {
            voiced = voiced.max(self.voice.vad.chunk(&mut self.state, look));
        }
        self.rest.drain(..whole);
        let events = self.session.push(&samples);
        self.take(events);
        voiced
    }

    /// The sound is over. The last words become sure.
    pub fn finish(&mut self) {
        let events = self.session.finish();
        self.take(events);
        self.sure.append(&mut self.open);
    }

    pub fn text(&self) -> String {
        let mut text = String::new();
        for word in self.sure.iter().chain(&self.open) {
            if !text.is_empty() && !word.join {
                text.push(' ');
            }
            text.push_str(&word.text);
        }
        text
    }

    fn take(&mut self, events: Vec<Event>) {
        for event in events {
            match event {
                Event::Commit(mut words) => {
                    self.sure.append(&mut words);
                    self.open.clear();
                }
                Event::Replace(words) => {
                    self.sure = words;
                    self.open.clear();
                }
                Event::Partial { mut open, mut tail } => {
                    open.append(&mut tail);
                    self.open = open;
                }
                Event::Eou { .. } => {}
            }
        }
    }
}
