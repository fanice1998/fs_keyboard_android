#!/usr/bin/env python3
"""Nearest-rank p50/p95 for the minimal ONNX window=5 timing run.

The percentile is the same rule as the phase 0 harness
(rank = (percent * n + 99) // 100 on the nanosecond samples). Phase 0 is
not on this branch. This script only reads onnx_infer rows.
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

LABEL = "CI 模擬器數據，僅供前後比較"
UNVERIFIED = "未驗證"
BUDGET_NS = 40_000_000


def percentile(sorted_values: list[int], percent: int) -> int:
    count = len(sorted_values)
    if count == 0:
        raise ValueError("empty")
    rank = (percent * count + 99) // 100
    index = rank - 1
    if index < 0:
        index = 0
    if index >= count:
        index = count - 1
    return sorted_values[index]


def ms(nanos: int) -> str:
    return f"{nanos / 1_000_000:.3f} ms"


def parse(path: Path) -> tuple[dict[str, str], list[tuple[str, str, int, str]]]:
    header: dict[str, str] = {}
    rows: list[tuple[str, str, int, str]] = []
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.rstrip("\r\n")
        if not line.strip():
            continue
        if line.startswith("#"):
            body = line[1:].strip()
            if ":" in body:
                key, value = body.split(":", 1)
                header[key.strip()] = value.strip()
            continue
        if line.startswith("kind\t"):
            continue
        parts = line.split("\t")
        if len(parts) != 4:
            raise SystemExit(f"bad row ({len(parts)} fields): {line}")
        kind, metric, nanos, extra = parts
        rows.append((kind, metric, int(nanos), extra))
    return header, rows


def render(header: dict[str, str], rows: list[tuple[str, str, int, str]]) -> tuple[str, int]:
    if header.get("status") != "complete":
        raise SystemExit(f"sample file status is {header.get('status', 'missing')}, not complete")
    if header.get("rerank_model") != "present":
        raise SystemExit("rerank model was absent")
    window = header.get("onnx_window", "")
    if window != "5":
        raise SystemExit(f"onnx_window is {window}, expected 5")
    warmup_n = int(header["onnx_warmup"])
    measured_n = int(header["onnx_measured"])
    warmup = [nanos for kind, metric, nanos, _ in rows if kind == "warmup" and metric == "onnx_infer"]
    measured = [nanos for kind, metric, nanos, _ in rows if kind == "measured" and metric == "onnx_infer"]
    if len(warmup) != warmup_n:
        raise SystemExit(f"warmup samples {len(warmup)} != {warmup_n}")
    if len(measured) != measured_n:
        raise SystemExit(f"measured samples {len(measured)} != {measured_n}")
    ordered = sorted(measured)
    p50 = percentile(ordered, 50)
    p95 = percentile(ordered, 95)
    budget = "p95 低於 40 ms" if p95 < BUDGET_NS else "p95 沒有低於 40 ms"
    lines = [
        "# ONNX rerank window=5",
        "",
        f"以下每一個有單位的數字都是：{LABEL}",
        "",
        "這是 phase 0 量測的最小等價版本，不是 phase 0 的按鍵語料。",
        "計時包住 `OnnxRerankModel.score`，候選 5 筆，`contextBefore` 是空字串。",
        "暖機 5 次不進百分位。百分位是 nearest-rank。",
        "實機效能：未驗證。",
        "",
        "## 裝置",
        "",
        f"- sdk_int: {header.get('sdk_int', UNVERIFIED)}",
        f"- abis: {header.get('abis', UNVERIFIED)}",
        f"- fingerprint: {header.get('fingerprint', UNVERIFIED)}",
        f"- method: {header.get('method', UNVERIFIED)}",
        f"- threads: {header.get('threads', UNVERIFIED)}",
        "",
        "| 指標 | n | p50 | p95 |",
        "| --- | ---: | ---: | ---: |",
        f"| onnx infer window=5 | {len(measured)} | {ms(p50)} | {ms(p95)} |",
        "",
        f"上表數字：{LABEL}",
        "",
        f"- ONNX rerank p95 < 40 ms（window=5）：{budget}（{ms(p95)}，{LABEL}）",
        "",
    ]
    return "\n".join(lines), p95


def self_test() -> None:
    one_to_hundred = [value * 1_000_000 for value in range(1, 101)]
    if percentile(one_to_hundred, 50) != 50 * 1_000_000:
        raise SystemExit("p50 self-test failed")
    if percentile(one_to_hundred, 95) != 95 * 1_000_000:
        raise SystemExit("p95 self-test failed")
    if percentile([7 * 1_000_000], 95) != 7 * 1_000_000:
        raise SystemExit("single-sample self-test failed")
    print("rerank-summary self-test ok")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("samples", nargs="?", type=Path)
    parser.add_argument("--markdown", type=Path)
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        if args.samples is None:
            return 0
    if args.samples is None:
        parser.error("samples.tsv is required")
    header, rows = parse(args.samples)
    text, p95 = render(header, rows)
    if args.markdown is not None:
        args.markdown.write_text(text, encoding="utf-8")
    sys.stdout.write(text)
    if p95 >= BUDGET_NS:
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
