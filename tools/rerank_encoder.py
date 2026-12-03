"""Python port of ContextCandidateEncoder.

The Kotlin source is the contract. This file mirrors it so training feeds
the same float32 layout the IME will feed at inference:

    features  float32  [1, N, 64]
    mask      float32  [1, N]

Feature layout (see ContextCandidateEncoder):
    0      rank prior, index / 9
    1      candidate length, min(len, 16) / 16
    2      context length / 20, after keeping the last 20 chars
    3      preedit length, min(len, 16) / 16
    4      1 if any candidate char occurs in the last 4 context chars
    5..63  signed character-bigram hashes of
           context + "\\n" + preedit + "\\t" + candidate

Inferences recorded in docs/rerank/onnx-model.md:
    * Kotlin String.length and String.get are UTF-16 code units, not
      Unicode scalars. A non-BMP character is two surrogates, and the hash
      uses those code units. This port encodes to UTF-16LE for that reason.
      BMP text is unchanged, because its code unit equals its scalar.
    * kotlin.math.sqrt(Float) widens to Double, then narrows. The hash
      scale does the same.
    * The hash is masked with Int.MAX_VALUE. Code units are at most 65535,
      so code * 131 + next fits in a positive signed 32-bit int.
"""

from __future__ import annotations

import math

import numpy as np

MAX_WINDOW = 9
CONTEXT_CHARS = 20
FEATURE_DIM = 64
HASH_OFFSET = 5
FEATURES = "features"
MASK = "mask"
SCORES = "scores"


def encode(context_before: str, preedit: str, texts: list[str]) -> tuple[np.ndarray, np.ndarray]:
    """Return features [1, N, 64] and mask [1, N], both float32."""
    context = _units(context_before)[-CONTEXT_CHARS:]
    preedit_units = _units(preedit)
    count = len(texts)
    features = np.zeros((count, FEATURE_DIM), dtype=np.float32)
    for index, text in enumerate(texts):
        _encode_one(features[index], index, context, preedit_units, _units(text))
    mask = np.ones((1, count), dtype=np.float32)
    return features.reshape(1, count, FEATURE_DIM), mask


def _encode_one(
    dest: np.ndarray,
    index: int,
    context: tuple[int, ...],
    preedit: tuple[int, ...],
    text: tuple[int, ...],
) -> None:
    dest[0] = np.float32(index) / np.float32(MAX_WINDOW)
    dest[1] = np.float32(min(len(text), 16)) / np.float32(16)
    dest[2] = np.float32(len(context)) / np.float32(CONTEXT_CHARS)
    dest[3] = np.float32(min(len(preedit), 16)) / np.float32(16)
    dest[4] = np.float32(_overlaps(context, text))
    source = context + (10,) + preedit + (9,) + text
    width = FEATURE_DIM - HASH_OFFSET
    if len(source) < 2 or width <= 0:
        return
    count = 0
    for cursor in range(len(source) - 1):
        hashed = (source[cursor] * 131 + source[cursor + 1]) & 0x7FFFFFFF
        bucket = HASH_OFFSET + (hashed % width)
        dest[bucket] += np.float32(1.0 if (hashed & 1) == 0 else -1.0)
        count += 1
    # kotlin.math.sqrt(Float) widens to Double, narrows to Float, then 1f divides in Float.
    scale = np.float32(1.0) / np.float32(math.sqrt(float(count)))
    dest[HASH_OFFSET:] *= scale


def _overlaps(context: tuple[int, ...], text: tuple[int, ...]) -> float:
    if not context or not text:
        return 0.0
    tail = set(context[-4:])
    for unit in text:
        if unit in tail:
            return 1.0
    return 0.0


def _units(text: str) -> tuple[int, ...]:
    raw = text.encode("utf-16-le")
    return tuple(raw[index] | (raw[index + 1] << 8) for index in range(0, len(raw), 2))


def self_test() -> None:
    """Check the hand-derived rank, length, and one hash bucket."""
    features, mask = encode("你好世界", "ㄋ", ["世界", "甲"])
    assert features.shape == (1, 2, FEATURE_DIM)
    assert mask.shape == (1, 2)
    assert features.dtype == np.float32
    row0 = features[0, 0]
    row1 = features[0, 1]
    assert row0[0] == np.float32(0.0)
    assert row1[0] == np.float32(1.0) / np.float32(MAX_WINDOW)
    assert row0[1] == np.float32(2.0 / 16.0)
    assert row0[2] == np.float32(4.0 / 20.0)
    assert row0[3] == np.float32(1.0 / 16.0)
    # "你好世界" last 4 is "好世界"; 世 and 界 are in it. 甲 is not.
    assert row0[4] == np.float32(1.0)
    assert row1[4] == np.float32(0.0)
    assert np.all(mask == 1.0)

    # Hash span matches an independent UTF-16 accumulation of the same source.
    source = _units("你好世界") + (10,) + _units("ㄋ") + (9,) + _units("世界")
    expected = np.zeros(FEATURE_DIM - HASH_OFFSET, dtype=np.float32)
    for cursor in range(len(source) - 1):
        hashed = (source[cursor] * 131 + source[cursor + 1]) & 0x7FFFFFFF
        bucket = hashed % (FEATURE_DIM - HASH_OFFSET)
        expected[bucket] += np.float32(1.0 if (hashed & 1) == 0 else -1.0)
    scale = np.float32(1.0) / np.float32(math.sqrt(float(len(source) - 1)))
    expected *= scale
    if not np.array_equal(row0[HASH_OFFSET:], expected):
        raise SystemExit("hash span drifted from the UTF-16 formula")
    # U+1F1F5 is a regional indicator. Kotlin sees two surrogates.
    assert _units(chr(0x1F1F5)) == (0xD83C, 0xDDF5)

    again, _ = encode("你好世界", "ㄋ", ["世界", "甲"])
    assert np.array_equal(features, again)
    assert np.any(row0[HASH_OFFSET:] != 0.0)
    print("rerank_encoder self-test ok")
    print("fixture", " ".join(f"{value:.8f}" for value in features[0, 0, :8]))


if __name__ == "__main__":
    self_test()
