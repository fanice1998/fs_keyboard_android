"""Turns 會意, BopoMola's small character language model, into the files the keyboard reads.

    convert-huiyi.py tinylm.sjtl <folder>

Needs numpy, onnx and onnxruntime. Writes to the folder:

- tinylm.onnx: input `pre` [1, P] is the beginning mark and the text in front, `cand` [B, N] are B
  sentences of N characters. Output `ll` [B] is how likely each sentence follows, as log10. The text in
  front is read once for all sentences.
- tinylm-chars.txt: the characters. The one at i has the number i + 3.
- tinylm.json: the sizes and special numbers.

The input format (SJTL0006) is described in BopoMola's docs/spec/models.md. The model is
CC BY-SA 4.0, and so is the converted one.
"""
import json
import pathlib
import struct
import sys
import tempfile

import numpy as np
import onnx
from onnx import TensorProto, helper, numpy_helper
from onnxruntime.quantization import QuantType, quantize_dynamic

SPECIAL_NUMBERS = 4  # pad, unknown and beginning in front of the characters, separator after them
WEIGHT = 2.5  # share in the sentence score, swept on typed sentences


class Weights:
    """The sizes, characters and weights of an SJTL0006 file. Matrices are int8 with one scale per row."""

    def __init__(self, data: bytes):
        if data[:8] != b"SJTL0006":
            raise SystemExit("not an SJTL0006 file")
        _, weight_type, self.layers, self.heads, self.width, self.context, self.vocabulary = struct.unpack_from("<7I", data, 8)
        self.left_length, flags, self.boundary = struct.unpack_from("<3I", data, 244)
        if weight_type != 1 or flags != 1:
            raise SystemExit("unknown kind of SJTL0006 file")
        self._data, self._at = data, 256
        self.characters = self._take("<u4", self.vocabulary - SPECIAL_NUMBERS)
        d = self.width
        self.embedding = self._matrix(self.vocabulary, d)
        self.positions = self._matrix(self.context, d)
        self.norm = self._take("<f4", d), self._take("<f4", d)
        self.blocks = [
            {
                "norm1": (self._take("<f4", d), self._take("<f4", d)),
                "qkv": (self._matrix(d, 3 * d), self._take("<f4", 3 * d)),
                "proj": (self._matrix(d, d), self._take("<f4", d)),
                "norm2": (self._take("<f4", d), self._take("<f4", d)),
                "fc1": (self._matrix(d, 4 * d), self._take("<f4", 4 * d)),
                "fc2": (self._matrix(4 * d, d), self._take("<f4", d)),
            }
            for _ in range(self.layers)
        ]
        if self._at != len(data):
            raise SystemExit("the file is longer than its header says")

    def _take(self, kind, count):
        values = np.frombuffer(self._data, kind, count, self._at)
        self._at += values.nbytes
        return values

    def _matrix(self, rows, columns):
        values = self._take(np.int8, rows * columns).reshape(rows, columns)
        return values.astype(np.float32) * self._take("<f4", rows)[:, None]


class Graph:
    """Collects ONNX nodes. Every method returns the name of its result."""

    def __init__(self):
        self.nodes, self.constants, self._count = [], [], 0

    def name(self):
        self._count += 1
        return f"t{self._count}"

    def constant(self, values, kind=np.float32):
        name = self.name()
        self.constants.append(numpy_helper.from_array(np.array(values, kind), name))
        return name

    def op(self, kind, *inputs, results=1, **attributes):
        names = [self.name() for _ in range(results)]
        self.nodes.append(helper.make_node(kind, list(inputs), names, **attributes))
        return names[0] if results == 1 else names

    def ints(self, *values):
        return self.constant(values, np.int64)

    def slice(self, tensor, start, end, axis):
        return self.op("Slice", tensor, start, end, self.ints(axis))

    def norm(self, tensor, weights):
        return self.op("LayerNormalization", tensor, *map(self.constant, weights), axis=-1, epsilon=1e-5)

    def gelu(self, tensor):
        """The tanh approximation, as in training."""
        cube = self.op("Mul", self.op("Mul", tensor, tensor), tensor)
        inner = self.op("Add", tensor, self.op("Mul", self.constant(0.044715), cube))
        curve = self.op("Tanh", self.op("Mul", self.constant(0.7978845608028654), inner))
        half = self.op("Mul", self.constant(0.5), tensor)
        return self.op("Mul", half, self.op("Add", self.constant(1), curve))


def build(w: Weights) -> onnx.ModelProto:
    g = Graph()
    width, heads, head = w.width, w.heads, w.width // w.heads
    zero, one = g.ints(0), g.ints(1)
    prefix_length = g.op("Gather", g.op("Shape", "pre"), one)
    length = g.op("Gather", g.op("Shape", "cand"), one)
    rows = g.op("Gather", g.op("Shape", "cand"), zero)

    embedding, positions = g.constant(w.embedding), g.constant(w.positions)
    unembedding = g.constant(np.ascontiguousarray(w.embedding.T))
    prefix = g.op("Add", g.op("Gather", embedding, "pre"), g.slice(positions, zero, prefix_length, 0))
    end = g.op("Add", prefix_length, length)
    sentences = g.op("Add", g.op("Gather", embedding, "cand"), g.slice(positions, prefix_length, end, 0))

    # Each character sees itself and what is in front of it.
    causal = g.constant(np.triu(np.full((w.context, w.context), -1e9, np.float32), 1))

    def causal_for(size):
        return g.slice(g.slice(causal, zero, size, 0), zero, size, 1)

    prefix_mask = causal_for(prefix_length)
    sees_prefix = g.op(
        "ConstantOfShape", g.op("Concat", length, prefix_length, axis=0),
        value=numpy_helper.from_array(np.zeros(1, np.float32)),
    )
    sentence_mask = g.op("Concat", sees_prefix, causal_for(length), axis=1)

    split_heads, join_heads = g.ints(0, 0, heads, head), g.ints(0, 0, width)
    thirds = g.ints(width, width, width)
    for_each_row = g.op("Concat", rows, g.ints(heads), prefix_length, g.ints(head), axis=0)
    scale = g.constant(1 / np.sqrt(head))

    for block in w.blocks:
        # One constant for the prefix and the sentences, so its weights are stored once.
        matrices = {key: (g.constant(block[key][0]), g.constant(block[key][1])) for key in ("qkv", "proj", "fc1", "fc2")}

        def linear(tensor, key):
            matrix, bias = matrices[key]
            return g.op("Add", g.op("MatMul", tensor, matrix), bias)

        def queries_keys_values(tensor):
            parts = g.op("Split", linear(g.norm(tensor, block["norm1"]), "qkv"), thirds, results=3, axis=-1)
            return [g.op("Transpose", g.op("Reshape", part, split_heads), perm=[0, 2, 1, 3]) for part in parts]

        def attend(queries, keys, values, mask):
            match = g.op("MatMul", queries, g.op("Transpose", keys, perm=[0, 1, 3, 2]))
            share = g.op("Softmax", g.op("Add", g.op("Mul", match, scale), mask), axis=-1)
            mixed = g.op("Transpose", g.op("MatMul", share, values), perm=[0, 2, 1, 3])
            return linear(g.op("Reshape", mixed, join_heads), "proj")

        def feed_forward(tensor):
            return linear(g.gelu(linear(g.norm(tensor, block["norm2"]), "fc1")), "fc2")

        q, k, v = queries_keys_values(prefix)
        own_q, own_k, own_v = queries_keys_values(sentences)
        all_k = g.op("Concat", g.op("Expand", k, for_each_row), own_k, axis=2)
        all_v = g.op("Concat", g.op("Expand", v, for_each_row), own_v, axis=2)
        prefix = g.op("Add", prefix, attend(q, k, v, prefix_mask))
        sentences = g.op("Add", sentences, attend(own_q, all_k, all_v, sentence_mask))
        prefix = g.op("Add", prefix, feed_forward(prefix))
        sentences = g.op("Add", sentences, feed_forward(sentences))

    def log_chances(tensor):
        return g.op("LogSoftmax", g.op("MatMul", g.norm(tensor, w.norm), unembedding), axis=-1)

    # The last character in front predicts the first of each sentence, which predicts the second, ...
    last = g.slice(prefix, g.op("Sub", prefix_length, one), prefix_length, 1)
    after_prefix = g.op("Reshape", log_chances(last), g.ints(-1))
    firsts = g.op("Squeeze", g.slice("cand", zero, one, 1), one)
    first = g.op("Gather", after_prefix, firsts)
    inside = log_chances(g.slice(sentences, zero, g.op("Sub", length, one), 1))
    two = g.ints(2)
    nexts = g.op("Unsqueeze", g.slice("cand", one, length, 1), two)
    each = g.op("Squeeze", g.op("GatherElements", inside, nexts, axis=2), two)
    natural = g.op("Add", first, g.op("ReduceSum", each, one, keepdims=0))
    g.nodes.append(helper.make_node("Mul", [natural, g.constant(1 / np.log(10))], ["ll"]))

    graph = helper.make_graph(
        g.nodes, "huiyi",
        [
            helper.make_tensor_value_info("pre", TensorProto.INT64, [1, "P"]),
            helper.make_tensor_value_info("cand", TensorProto.INT64, ["B", "N"]),
        ],
        [helper.make_tensor_value_info("ll", TensorProto.FLOAT, ["B"])],
        g.constants,
    )
    model = helper.make_model(graph, opset_imports=[helper.make_opsetid("", 17)])
    model.ir_version = 8
    onnx.checker.check_model(model)
    return model


def main():
    source, folder = map(pathlib.Path, sys.argv[1:])
    weights = Weights(source.read_bytes())
    with tempfile.TemporaryDirectory() as scratch:
        full = pathlib.Path(scratch, "full.onnx")
        onnx.save(build(weights), full)
        quantize_dynamic(
            full, folder / "tinylm.onnx",
            weight_type=QuantType.QInt8, op_types_to_quantize=["MatMul"], per_channel=True,
        )
    (folder / "tinylm-chars.txt").write_text("".join(map(chr, weights.characters)), "utf-8")
    header = {
        "ctx": weights.context, "left_len": weights.left_length, "boundary_k": weights.boundary,
        "vocab_size": weights.vocabulary, "sep_id": weights.vocabulary - 1, "bos": 2, "unk": 1, "pad": 0,
        "format": 2, "weight": WEIGHT,
    }
    (folder / "tinylm.json").write_text(json.dumps(header), "utf-8")


if __name__ == "__main__":
    main()
