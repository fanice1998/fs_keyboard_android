#!/usr/bin/env python3
"""Train the candidate reranker from the in-repo lexicon and bigram table.

Inputs (no other corpora):
    data/lexicon/mcbopomofo.tsv   reading, text, log10 unigram probability
    data/lexicon/bigram.tsv       w1, w2, log10 P(w2|w1)

Those two files are what tools/build-lexicon.sh compiles into lexicon.bin.
ChiaKeySource.db is not read: its unigram vocabulary is not the one the
bigram table was counted on.

The label for a window is the homophone with the highest bigram
P(candidate | previous word). Ties keep the earlier unigram rank. A window
with no attested bigram keeps the unigram-frequency head. The model can at
best approximate that prior from the hashed character features. It does not
see the bigram probability itself.

The exported file is weight-only INT8 (QDQ around each MatMul). Inputs and
the scores output stay float32, with the names ContextCandidateEncoder and
OnnxRerankModel already use.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
from dataclasses import dataclass
from pathlib import Path

# One thread before numpy, so matmul accumulation order stays put on a runner.
os.environ.setdefault("OMP_NUM_THREADS", "1")
os.environ.setdefault("OPENBLAS_NUM_THREADS", "1")
os.environ.setdefault("MKL_NUM_THREADS", "1")
os.environ.setdefault("NUMEXPR_NUM_THREADS", "1")

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import rerank_encoder as encoder  # noqa: E402

SEED = 20261203
HIDDEN = 64
EPOCHS = 8
BATCH = 256
LEARNING_RATE = 0.02
MAX_TRAIN = 50000
MAX_TEST = 8000
DISAGREEMENT_REPEAT = 3
FLOOR = -1.0e30
MAX_MODEL_BYTES = 200_000


@dataclass(frozen=True)
class RawExample:
    w1: str
    reading: str
    texts: tuple[str, ...]
    gold: int

    @property
    def disagreement(self) -> bool:
        return self.gold != 0


@dataclass
class Encoded:
    features: np.ndarray  # [N, 64] float32
    gold: int

    @property
    def n(self) -> int:
        return int(self.features.shape[0])

    @property
    def disagreement(self) -> bool:
        return self.gold != 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--unigram", type=Path, default=None)
    parser.add_argument("--bigram", type=Path, default=None)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--metrics", type=Path, required=True)
    parser.add_argument("--markdown", type=Path, default=None)
    args = parser.parse_args()

    root = Path(__file__).resolve().parents[1]
    unigram_path = args.unigram or root / "data/lexicon/mcbopomofo.tsv"
    bigram_path = args.bigram or root / "data/lexicon/bigram.tsv"
    encoder.self_test()

    print(f"loading {unigram_path}", flush=True)
    reading_words, text_readings, unigram_rows = load_unigrams(unigram_path)
    print(f"loading {bigram_path}", flush=True)
    bigrams, bigram_rows = load_bigrams(bigram_path)
    print(
        f"unigram rows {unigram_rows} readings {len(reading_words)} "
        f"bigram rows {bigram_rows} left words {len(bigrams)}",
        flush=True,
    )

    raw = build_examples(bigrams, reading_words, text_readings)
    train_raw, test_raw = split_and_cap(raw)
    print(f"examples raw {len(raw)} train {len(train_raw)} test {len(test_raw)}", flush=True)
    train = [encode_example(item) for item in train_raw]
    test = [encode_example(item) for item in test_raw]
    train_fit = inflate_disagreements(train)

    weights = train_mlp(train_fit)
    model = build_int8_model(weights)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    import onnx

    onnx.checker.check_model(model)
    onnx.save(model, args.out)
    size = args.out.stat().st_size
    if size <= 0 or size > MAX_MODEL_BYTES:
        raise SystemExit(f"model size {size} is outside 1..{MAX_MODEL_BYTES}")

    contract = validate_contract(args.out)
    float_top1 = evaluate_numpy(weights, test)
    int8_top1 = evaluate_onnx(args.out, test)
    metrics = summarize(
        unigram_rows=unigram_rows,
        bigram_rows=bigram_rows,
        readings=len(reading_words),
        left_words=len(bigrams),
        raw_examples=len(raw),
        train=train,
        test=test,
        float_top1=float_top1,
        int8_top1=int8_top1,
        size=size,
        contract=contract,
        unigram_path=str(unigram_path),
        bigram_path=str(bigram_path),
    )
    args.metrics.parent.mkdir(parents=True, exist_ok=True)
    args.metrics.write_text(json.dumps(metrics, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    markdown = render_markdown(metrics)
    if args.markdown is not None:
        args.markdown.parent.mkdir(parents=True, exist_ok=True)
        args.markdown.write_text(markdown, encoding="utf-8")
    print(markdown, flush=True)
    return 0


def load_unigrams(path: Path) -> tuple[dict[str, list[str]], dict[str, tuple[str, ...]], int]:
    best: dict[tuple[str, str], float] = {}
    rows = 0
    for reading, text, logp in read_tsv(path):
        rows += 1
        if not reading or not text or text == "<s>":
            continue
        key = (reading, text)
        previous = best.get(key)
        if previous is None or logp > previous:
            best[key] = logp
    grouped: dict[str, list[tuple[float, str]]] = {}
    readings_of: dict[str, list[str]] = {}
    for (reading, text), logp in best.items():
        grouped.setdefault(reading, []).append((logp, text))
        readings_of.setdefault(text, []).append(reading)
    reading_words: dict[str, list[str]] = {}
    for reading, items in grouped.items():
        items.sort(key=lambda item: (-item[0], item[1]))
        reading_words[reading] = [text for _, text in items]
    text_readings = {text: tuple(readings) for text, readings in readings_of.items()}
    return reading_words, text_readings, rows


def load_bigrams(path: Path) -> tuple[dict[str, dict[str, float]], int]:
    table: dict[str, dict[str, float]] = {}
    rows = 0
    for left, right, logp in read_tsv(path):
        rows += 1
        if not left or not right or right == "<s>":
            continue
        bucket = table.setdefault(left, {})
        previous = bucket.get(right)
        if previous is None or logp > previous:
            bucket[right] = logp
    return table, rows


def read_tsv(path: Path):
    with path.open(encoding="utf-8") as handle:
        for line in handle:
            if not line or line.startswith("#"):
                continue
            parts = line.rstrip("\n").split("\t")
            if len(parts) != 3:
                continue
            try:
                logp = float(parts[2])
            except ValueError:
                continue
            yield parts[0], parts[1], logp


def build_examples(
    bigrams: dict[str, dict[str, float]],
    reading_words: dict[str, list[str]],
    text_readings: dict[str, tuple[str, ...]],
) -> list[RawExample]:
    examples: list[RawExample] = []
    for left, successors in bigrams.items():
        readings: set[str] = set()
        for right in successors:
            readings.update(text_readings.get(right, ()))
        for reading in readings:
            words = reading_words.get(reading)
            if not words:
                continue
            count = choose_window(left, reading, len(words))
            if count < 2:
                continue
            texts = tuple(words[:count])
            gold = 0
            best = FLOOR
            for index, text in enumerate(texts):
                logp = successors.get(text, FLOOR)
                if logp > best:
                    best = logp
                    gold = index
            examples.append(RawExample(left, reading, texts, gold))
    return examples


def choose_window(left: str, reading: str, available: int) -> int:
    if available < 2:
        return 0
    if available < 5:
        return available
    hi = min(9, available)
    digest = hashlib.sha256(f"{left}\0{reading}".encode("utf-8")).digest()
    return 5 + digest[0] % (hi - 4)


def is_test(left: str) -> bool:
    digest = hashlib.sha256(left.encode("utf-8")).digest()
    return digest[0] % 10 == 0


def split_and_cap(examples: list[RawExample]) -> tuple[list[RawExample], list[RawExample]]:
    train = [item for item in examples if not is_test(item.w1)]
    test = [item for item in examples if is_test(item.w1)]
    train.sort(key=lambda item: (item.w1, item.reading))
    test.sort(key=lambda item: (item.w1, item.reading))
    return stride(train, MAX_TRAIN), stride(test, MAX_TEST)


def stride(rows: list[RawExample], limit: int) -> list[RawExample]:
    if len(rows) <= limit:
        return rows
    step = len(rows) / limit
    return [rows[int(index * step)] for index in range(limit)]


def encode_example(item: RawExample) -> Encoded:
    features, _mask = encoder.encode(item.w1, item.reading, list(item.texts))
    return Encoded(features=np.ascontiguousarray(features[0]), gold=item.gold)


def inflate_disagreements(examples: list[Encoded]) -> list[Encoded]:
    inflated: list[Encoded] = []
    for item in examples:
        repeats = DISAGREEMENT_REPEAT if item.disagreement else 1
        inflated.extend([item] * repeats)
    return inflated


def train_mlp(examples: list[Encoded]) -> dict[str, np.ndarray]:
    rng = np.random.RandomState(SEED)
    weights = {
        "W1": (rng.randn(encoder.FEATURE_DIM, HIDDEN) * np.sqrt(2.0 / encoder.FEATURE_DIM)).astype(np.float32),
        "B1": np.zeros(HIDDEN, dtype=np.float32),
        "W2": (rng.randn(HIDDEN, 1) * np.sqrt(2.0 / HIDDEN)).astype(np.float32),
        "B2": np.zeros(1, dtype=np.float32),
    }
    moment = {name: np.zeros_like(value) for name, value in weights.items()}
    velocity = {name: np.zeros_like(value) for name, value in weights.items()}
    beta1 = np.float32(0.9)
    beta2 = np.float32(0.999)
    eps = np.float32(1e-8)
    step = 0
    order = np.arange(len(examples))
    for epoch in range(EPOCHS):
        rng.shuffle(order)
        total = 0.0
        seen = 0
        for start in range(0, len(order), BATCH):
            batch = [examples[int(index)] for index in order[start : start + BATCH]]
            loss, grads = batch_grads(weights, batch)
            step += 1
            rate = np.float32(LEARNING_RATE * (0.5 ** (epoch // 3)))
            for name, grad in grads.items():
                moment[name] = beta1 * moment[name] + (np.float32(1.0) - beta1) * grad
                velocity[name] = beta2 * velocity[name] + (np.float32(1.0) - beta2) * (grad * grad)
                mhat = moment[name] / (1.0 - beta1**step)
                vhat = velocity[name] / (1.0 - beta2**step)
                weights[name] -= rate * mhat / (np.sqrt(vhat) + eps)
            total += loss * len(batch)
            seen += len(batch)
        print(f"epoch {epoch + 1} loss {total / max(seen, 1):.4f}", flush=True)
    return weights


def batch_grads(weights: dict[str, np.ndarray], batch: list[Encoded]) -> tuple[float, dict[str, np.ndarray]]:
    limit = max(item.n for item in batch)
    count = len(batch)
    inputs = np.zeros((count, limit, encoder.FEATURE_DIM), dtype=np.float32)
    mask = np.zeros((count, limit), dtype=np.float32)
    gold = np.zeros(count, dtype=np.int64)
    for index, item in enumerate(batch):
        inputs[index, : item.n] = item.features
        mask[index, : item.n] = 1.0
        gold[index] = item.gold
    hidden_pre = inputs @ weights["W1"] + weights["B1"]
    hidden = np.maximum(hidden_pre, 0.0)
    logits = (hidden @ weights["W2"] + weights["B2"]).reshape(count, limit)
    shifted = logits - logits.max(axis=1, keepdims=True)
    shifted = np.where(mask > 0, shifted, np.float32(-1.0e9))
    exp = np.exp(shifted.astype(np.float64)).astype(np.float32)
    probs = exp / exp.sum(axis=1, keepdims=True)
    picked = probs[np.arange(count), gold]
    loss = float(-np.mean(np.log(np.clip(picked, 1e-12, 1.0))))
    dlogits = probs.copy()
    dlogits[np.arange(count), gold] -= np.float32(1.0)
    dlogits *= mask
    dlogits /= np.float32(count)
    dscore = dlogits.reshape(count, limit, 1)
    grad_w2 = np.tensordot(hidden, dscore, axes=([0, 1], [0, 1])).astype(np.float32)
    grad_b2 = dscore.sum(axis=(0, 1)).astype(np.float32).reshape(1)
    dhidden = (dscore @ weights["W2"].T).astype(np.float32)
    dhidden *= (hidden_pre > 0).astype(np.float32)
    grad_w1 = np.tensordot(inputs, dhidden, axes=([0, 1], [0, 1])).astype(np.float32)
    grad_b1 = dhidden.sum(axis=(0, 1)).astype(np.float32)
    grads = {"W1": grad_w1, "B1": grad_b1, "W2": grad_w2, "B2": grad_b2}
    return loss, grads


def numpy_scores(weights: dict[str, np.ndarray], features: np.ndarray) -> np.ndarray:
    hidden = np.maximum(features @ weights["W1"] + weights["B1"], 0.0)
    return (hidden @ weights["W2"] + weights["B2"]).reshape(-1)


def predict(scores: np.ndarray) -> int:
    best = 0
    best_score = -1.0e30
    for index, value in enumerate(scores):
        if float(value) > best_score:
            best_score = float(value)
            best = index
    return best


def accuracy(examples: list[Encoded], predictions: list[int], disagreements_only: bool) -> tuple[float, int]:
    picked = [
        (item, pred)
        for item, pred in zip(examples, predictions)
        if (item.disagreement if disagreements_only else True)
    ]
    if not picked:
        return 0.0, 0
    correct = sum(1 for item, pred in picked if pred == item.gold)
    return correct / len(picked), len(picked)


def evaluate_numpy(weights: dict[str, np.ndarray], examples: list[Encoded]) -> dict[str, float]:
    predictions = [predict(numpy_scores(weights, item.features)) for item in examples]
    return pack_accuracy(examples, predictions)


def evaluate_onnx(path: Path, examples: list[Encoded]) -> dict[str, float]:
    import onnxruntime as ort

    options = session_options()
    session = ort.InferenceSession(str(path), sess_options=options, providers=["CPUExecutionProvider"])
    predictions = []
    for item in examples:
        features = item.features.reshape(1, item.n, encoder.FEATURE_DIM)
        mask = np.ones((1, item.n), dtype=np.float32)
        scores = session.run(None, {"features": features, "mask": mask})[0]
        predictions.append(predict(scores.reshape(-1)))
    return pack_accuracy(examples, predictions)


def pack_accuracy(examples: list[Encoded], predictions: list[int]) -> dict[str, float]:
    full, full_n = accuracy(examples, predictions, disagreements_only=False)
    hard, hard_n = accuracy(examples, predictions, disagreements_only=True)
    baseline = [0 for _ in examples]
    base_full, _ = accuracy(examples, baseline, disagreements_only=False)
    base_hard, _ = accuracy(examples, baseline, disagreements_only=True)
    agree_base = sum(1 for pred in predictions if pred == 0) / max(len(predictions), 1)
    return {
        "top1": full,
        "n": full_n,
        "top1_disagreement": hard,
        "n_disagreement": hard_n,
        "frequency_top1": base_full,
        "frequency_top1_disagreement": base_hard,
        "top1_agreement_with_frequency": agree_base,
    }


def quantize_weight(weight: np.ndarray) -> tuple[np.ndarray, np.float32]:
    array = np.ascontiguousarray(weight, dtype=np.float32)
    max_abs = float(np.max(np.abs(array))) if array.size else 0.0
    scale = np.float32(1.0 if max_abs == 0.0 else max_abs / 127.0)
    quantized = np.clip(np.round(array / scale), -128, 127).astype(np.int8)
    return np.ascontiguousarray(quantized), scale


def build_int8_model(weights: dict[str, np.ndarray]):
    import onnx
    from onnx import TensorProto, helper, numpy_helper

    w1_q, w1_scale = quantize_weight(weights["W1"])
    w2_q, w2_scale = quantize_weight(weights["W2"])
    initializers = [
        numpy_helper.from_array(w1_q, "W1_q"),
        numpy_helper.from_array(np.array(w1_scale, dtype=np.float32), "W1_scale"),
        numpy_helper.from_array(np.array(0, dtype=np.int8), "W1_zero"),
        numpy_helper.from_array(np.ascontiguousarray(weights["B1"]), "B1"),
        numpy_helper.from_array(w2_q, "W2_q"),
        numpy_helper.from_array(np.array(w2_scale, dtype=np.float32), "W2_scale"),
        numpy_helper.from_array(np.array(0, dtype=np.int8), "W2_zero"),
        numpy_helper.from_array(np.ascontiguousarray(weights["B2"]), "B2"),
        numpy_helper.from_array(np.array([-1, encoder.FEATURE_DIM], dtype=np.int64), "shape_2d"),
        numpy_helper.from_array(np.array([1, -1], dtype=np.int64), "shape_scores"),
    ]
    nodes = [
        helper.make_node("Reshape", ["features", "shape_2d"], ["x2d"]),
        helper.make_node("DequantizeLinear", ["W1_q", "W1_scale", "W1_zero"], ["W1"]),
        helper.make_node("MatMul", ["x2d", "W1"], ["hidden"]),
        helper.make_node("Add", ["hidden", "B1"], ["hidden_bias"]),
        helper.make_node("Relu", ["hidden_bias"], ["hidden_relu"]),
        helper.make_node("DequantizeLinear", ["W2_q", "W2_scale", "W2_zero"], ["W2"]),
        helper.make_node("MatMul", ["hidden_relu", "W2"], ["raw"]),
        helper.make_node("Add", ["raw", "B2"], ["raw_bias"]),
        helper.make_node("Reshape", ["raw_bias", "shape_scores"], ["row"]),
        helper.make_node("Mul", ["row", "mask"], ["scores"]),
    ]
    features = helper.make_tensor_value_info(
        "features", TensorProto.FLOAT, [1, None, encoder.FEATURE_DIM]
    )
    mask = helper.make_tensor_value_info("mask", TensorProto.FLOAT, [1, None])
    scores = helper.make_tensor_value_info("scores", TensorProto.FLOAT, [1, None])
    graph = helper.make_graph(nodes, "fskeyboard_rerank", [features, mask], [scores], initializers)
    model = helper.make_model(
        graph,
        opset_imports=[helper.make_opsetid("", 13)],
        producer_name="fskeyboard-train-rerank",
        producer_version="1",
    )
    model.ir_version = 8
    entry = model.metadata_props.add()
    entry.key = "fskeyboard.rerank"
    entry.value = "int8-weight-qdq pointwise-mlp features-mask-scores"
    return model


def session_options():
    import onnxruntime as ort

    options = ort.SessionOptions()
    options.intra_op_num_threads = 1
    options.inter_op_num_threads = 1
    options.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
    options.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
    return options


def validate_contract(path: Path) -> dict[str, object]:
    import onnx
    import onnxruntime as ort

    model = onnx.load(path)
    names = {item.name for item in model.graph.input}
    outputs = [item.name for item in model.graph.output]
    if names != {"features", "mask"}:
        raise SystemExit(f"inputs {sorted(names)} != features, mask")
    if outputs != ["scores"]:
        raise SystemExit(f"outputs {outputs} != ['scores']")
    int8 = [
        item.name
        for item in model.graph.initializer
        if item.data_type == onnx.TensorProto.INT8
    ]
    if "W1_q" not in int8 or "W2_q" not in int8:
        raise SystemExit(f"INT8 initializers missing: {int8}")
    qdq = [node.op_type for node in model.graph.node if node.op_type == "DequantizeLinear"]
    if len(qdq) != 2:
        raise SystemExit("expected two DequantizeLinear nodes")

    options = session_options()
    session = ort.InferenceSession(str(path), sess_options=options, providers=["CPUExecutionProvider"])
    feed_names = {item.name for item in session.get_inputs()}
    if feed_names != {"features", "mask"}:
        raise SystemExit(f"runtime inputs {feed_names}")
    if session.get_outputs()[0].name != "scores":
        raise SystemExit("runtime output is not scores")
    for width in (2, 5, 9):
        features, mask = encoder.encode("測試", "ㄕˋ", [f"詞{index}" for index in range(width)])
        result = session.run(None, {"features": features, "mask": mask})[0]
        if result.shape != (1, width):
            raise SystemExit(f"N={width} scores shape {result.shape}")
        if result.dtype != np.float32 or not np.isfinite(result).all():
            raise SystemExit(f"N={width} scores are not finite float32")
        zero_mask = np.zeros((1, width), dtype=np.float32)
        zeroed = session.run(None, {"features": features, "mask": zero_mask})[0]
        if not np.all(zeroed == 0.0):
            raise SystemExit("mask is not applied to scores")
    return {
        "inputs": ["features", "mask"],
        "output": "scores",
        "int8_initializers": int8,
        "opset": 13,
        "intra_op_threads": 1,
    }


def summarize(
    unigram_rows: int,
    bigram_rows: int,
    readings: int,
    left_words: int,
    raw_examples: int,
    train: list[Encoded],
    test: list[Encoded],
    float_top1: dict[str, float],
    int8_top1: dict[str, float],
    size: int,
    contract: dict[str, object],
    unigram_path: str,
    bigram_path: str,
) -> dict[str, object]:
    disagree = sum(1 for item in test if item.disagreement)
    return {
        "seed": SEED,
        "hidden": HIDDEN,
        "epochs": EPOCHS,
        "architecture": (
            "pointwise MLP 64→64 ReLU→1, weight-only INT8 QDQ, "
            "scores = relu(features·W1+b1)·W2+b2, then multiplied by mask"
        ),
        "model_bytes": size,
        "unigram_path": unigram_path,
        "bigram_path": bigram_path,
        "unigram_rows": unigram_rows,
        "bigram_rows": bigram_rows,
        "readings": readings,
        "bigram_left_words": left_words,
        "raw_examples": raw_examples,
        "train_examples": len(train),
        "test_examples": len(test),
        "test_disagreements": disagree,
        "test_disagreement_rate": disagree / max(len(test), 1),
        "frequency_baseline_top1": float_top1["frequency_top1"],
        "frequency_baseline_top1_on_disagreement": float_top1["frequency_top1_disagreement"],
        "float_model_top1": float_top1["top1"],
        "float_model_top1_on_disagreement": float_top1["top1_disagreement"],
        "int8_model_top1": int8_top1["top1"],
        "int8_model_top1_on_disagreement": int8_top1["top1_disagreement"],
        "int8_top1_agreement_with_frequency": int8_top1["top1_agreement_with_frequency"],
        "bigram_oracle_top1": 1.0,
        "contract": contract,
        "label": (
            "Held-out by SHA-256 of the bigram left word (byte 0 mod 10 == 0). "
            "Top-1 is agreement with the bigram argmax inside the homophone window. "
            "The frequency baseline always picks index 0."
        ),
    }


def render_markdown(metrics: dict[str, object]) -> str:
    def pct(value: object) -> str:
        return f"{float(value) * 100:.2f}%"

    lines = [
        "# Rerank offline metrics",
        "",
        f"- architecture: {metrics['architecture']}",
        f"- model bytes: {metrics['model_bytes']}",
        f"- unigram rows: {metrics['unigram_rows']}",
        f"- bigram rows: {metrics['bigram_rows']}",
        f"- raw examples: {metrics['raw_examples']}",
        f"- train / test: {metrics['train_examples']} / {metrics['test_examples']}",
        f"- test rows where bigram gold is not the frequency head: "
        f"{metrics['test_disagreements']} ({pct(metrics['test_disagreement_rate'])})",
        "",
        "| metric | value |",
        "| --- | ---: |",
        f"| frequency baseline top-1 | {pct(metrics['frequency_baseline_top1'])} |",
        f"| frequency baseline top-1 on disagreements | {pct(metrics['frequency_baseline_top1_on_disagreement'])} |",
        f"| float model top-1 | {pct(metrics['float_model_top1'])} |",
        f"| float model top-1 on disagreements | {pct(metrics['float_model_top1_on_disagreement'])} |",
        f"| INT8 model top-1 | {pct(metrics['int8_model_top1'])} |",
        f"| INT8 model top-1 on disagreements | {pct(metrics['int8_model_top1_on_disagreement'])} |",
        f"| INT8 top-1 agreement with frequency head | {pct(metrics['int8_top1_agreement_with_frequency'])} |",
        f"| bigram oracle top-1 (by construction) | {pct(metrics['bigram_oracle_top1'])} |",
        "",
        str(metrics["label"]),
        "The oracle row is 100% because the label is defined as that argmax.",
        "",
        "CI 模擬器上的 ONNX score 延遲不在這份離線表裡。沒跑到模擬器時計時是未驗證。",
        "",
    ]
    return "\n".join(lines)


if __name__ == "__main__":
    raise SystemExit(main())
