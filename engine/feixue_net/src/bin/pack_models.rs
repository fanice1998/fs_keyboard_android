//! `pack_models <model.onnx> <tinylm.sjtl> <folder>` writes reading.net, text.net, text-chars.txt and text.json.

use feixue_net::pack;
use std::{env, fs, path::Path};

fn main() {
    let arguments: Vec<String> = env::args().skip(1).collect();
    let [reading, text, folder] = &arguments[..] else {
        panic!("pack_models <model.onnx> <tinylm.sjtl> <folder>");
    };
    let read = |path: &String| fs::read(path).unwrap_or_else(|error| panic!("{path}: {error}"));
    let folder = Path::new(folder);
    let write = |name: &str, bytes: &[u8]| fs::write(folder.join(name), bytes).unwrap_or_else(|error| panic!("{name}: {error}"));
    write("reading.net", &pack::reading(&read(reading)).expect("model.onnx"));
    let text = pack::text(&read(text)).expect("tinylm.sjtl");
    write("text.net", &text.network);
    write("tinylm-chars.txt", text.characters.as_bytes());
    write("tinylm.json", text.settings.as_bytes());
}
