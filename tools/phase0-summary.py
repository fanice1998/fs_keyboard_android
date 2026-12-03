#!/usr/bin/env python3
"""Turn phase 0 samples.tsv into p50/p95 and a job summary.

Percentiles use the same nearest-rank rule as KeyLatencyStats.percentile:
    rank = (percent * n + 99) // 100
    value = sorted[rank - 1]
The rank is computed on the nanoseconds stored in the TSV. Key, lookup, and
ONNX samples are all nanoseconds. ONNX is wall time around OnnxRerankModel.score.
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path


LABEL = "CI 模擬器數據，僅供前後比較"
UNVERIFIED = "未驗證"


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
        # Keep a trailing tab. An empty extra field is still a fourth column.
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


def values(rows: list[tuple[str, str, int, str]], kind: str, metric: str) -> list[int]:
    return [nanos for row_kind, row_metric, nanos, _ in rows if row_kind == kind and row_metric == metric]


def one(rows: list[tuple[str, str, int, str]], metric: str) -> int | None:
    found = values(rows, "startup", metric)
    if not found:
        return None
    if len(found) != 1:
        raise SystemExit(f"expected one startup {metric}, found {len(found)}")
    return found[0]


def render(header: dict[str, str], rows: list[tuple[str, str, int, str]]) -> str:
    if header.get("status") != "complete":
        raise SystemExit(f"sample file status is {header.get('status', 'missing')}, not complete")
    if header.get("lexicon_bin") != "present":
        raise SystemExit("lexicon.bin was not loaded; this run is not the phase 0 method")
    words = int(header.get("words", "0"))
    if words <= 0:
        raise SystemExit("unigram scan indexed no words")

    corpus = header.get("corpus", "")
    glyphs = sum(len(part) for part in corpus.split("|") if part)
    warmup_passes = int(header["warmup_passes"])
    measured_passes = int(header["measured_passes"])
    expected_warmup = glyphs * warmup_passes
    expected_measured = glyphs * measured_passes
    warmup_keys = values(rows, "warmup", "key_to_first_candidate")
    measured_keys = values(rows, "measured", "key_to_first_candidate")
    measured_lookups = values(rows, "measured", "lookup")
    if len(warmup_keys) != expected_warmup:
        raise SystemExit(f"warmup keys {len(warmup_keys)} != {expected_warmup}")
    if len(measured_keys) != expected_measured:
        raise SystemExit(f"measured keys {len(measured_keys)} != {expected_measured}")
    if len(measured_lookups) != expected_measured:
        raise SystemExit(f"measured lookups {len(measured_lookups)} != {expected_measured}")

    key_sorted = sorted(measured_keys)
    lookup_sorted = sorted(measured_lookups)
    key_p50 = percentile(key_sorted, 50)
    key_p95 = percentile(key_sorted, 95)
    lookup_p50 = percentile(lookup_sorted, 50)
    lookup_p95 = percentile(lookup_sorted, 95)

    scan = one(rows, "startup_scan")
    build = one(rows, "startup_build")
    first = one(rows, "first_char")
    first_lookup = one(rows, "first_char_lookup")
    copy = one(rows, "db_copy")
    opened = one(rows, "engine_open")
    if None in (scan, build, first, first_lookup):
        raise SystemExit("startup rows are incomplete")

    running = header.get("scan_running_at_first_char_return")
    if running == "true":
        blocked = "false（首字返回時掃表執行緒尚未結束）"
    else:
        blocked = UNVERIFIED

    infer = sorted(values(rows, "measured", "onnx_infer"))
    window = header.get("onnx_window", "5")
    onnx_error = header.get("onnx_error")
    if onnx_error:
        infer_p50 = UNVERIFIED
        infer_p95 = UNVERIFIED
        infer_n = "0"
        infer_target = f"{UNVERIFIED}（onnx_error={onnx_error}）"
    elif infer and header.get("rerank_model") == "present":
        infer_p50 = ms(percentile(infer, 50))
        infer_p95 = ms(percentile(infer, 95))
        infer_n = str(len(infer))
        infer_target = "p95 低於 40 ms" if percentile(infer, 95) < 40_000_000 else "p95 沒有低於 40 ms"
    else:
        infer_p50 = UNVERIFIED
        infer_p95 = UNVERIFIED
        infer_n = "0"
        reason = header.get("rerank_model", "missing")
        infer_target = f"{UNVERIFIED}（rerank_model={reason}，沒有 window={window} 的 infer 樣本）"

    key_target = "p95 低於 16 ms" if key_p95 < 16_000_000 else "p95 沒有低於 16 ms"

    lines = [
        f"# Phase 0 基線",
        "",
        f"以下每一個有單位的數字都是：{LABEL}",
        "",
        "沒有量到的項目標「未驗證」。這些數字不是實機效能。",
        "",
        "## 裝置",
        "",
        f"- sdk_int: {header.get('sdk_int', UNVERIFIED)}",
        f"- abis: {header.get('abis', UNVERIFIED)}",
        f"- fingerprint: {header.get('fingerprint', UNVERIFIED)}",
        f"- heap_max: {header.get('heap_max', UNVERIFIED)}",
        f"- lexicon_bin: {header.get('lexicon_bin', UNVERIFIED)}",
        f"- rerank_model: {header.get('rerank_model', UNVERIFIED)}",
        f"- words: {words}",
        "",
        "## 百分位",
        "",
        "規則與 `KeyLatencyStats` 相同：由小到大排序後，`rank = (percent * n + 99) // 100`，取第 `rank` 筆（1 起算）。",
        "key-to-first-candidate、lookup、ONNX score 的樣本都是奈秒。",
        "暖機與掃表進行中的那一個首字不進百分位。",
        "",
        f"| 指標 | n | p50 | p95 |",
        f"| --- | ---: | ---: | ---: |",
        f"| key-to-first-candidate | {len(measured_keys)} | {ms(key_p50)} | {ms(key_p95)} |",
        f"| lookup | {len(measured_lookups)} | {ms(lookup_p50)} | {ms(lookup_p95)} |",
        f"| onnx infer window={window} | {infer_n} | {infer_p50} | {infer_p95} |",
        "",
        f"上表數字：{LABEL}",
        "",
        "## 啟動掃表與首字",
        "",
        f"- db_copy: {ms(copy) if copy is not None else UNVERIFIED}",
        f"- engine_open: {ms(opened) if opened is not None else UNVERIFIED}",
        f"- startup_scan: {ms(scan)}",
        f"- startup_build: {ms(build)}",
        f"- first_char: {ms(first)}",
        f"- first_char_lookup: {ms(first_lookup)}",
        f"- scan_running_at_first_char_return: {running if running is not None else UNVERIFIED}",
        f"- 首字是否被掃表阻塞: {blocked}",
        "",
        f"上一節數字：{LABEL}",
        "",
        "## 與 issue #14 目標對照（只在這次模擬器上）",
        "",
        f"- 主執行緒 key-to-first-candidate p95 < 16 ms：{key_target}（{ms(key_p95)}，{LABEL}）",
        f"- ONNX rerank p95 < 40 ms（window={window}）：{infer_target}",
        f"- 啟動掃表不阻塞首字：{blocked}",
        "",
        "實機效能：未驗證",
        "",
    ]
    return "\n".join(lines)


def self_test() -> None:
    one_to_hundred = list(range(1, 101))
    # Stored as milliseconds * 1_000_000 so the values are 1ms..100ms.
    samples = [value * 1_000_000 for value in one_to_hundred]
    if percentile(samples, 50) != 50 * 1_000_000:
        raise SystemExit("p50 self-test failed")
    if percentile(samples, 95) != 95 * 1_000_000:
        raise SystemExit("p95 self-test failed")
    if percentile(samples, 99) != 99 * 1_000_000:
        raise SystemExit("p99 self-test failed")
    if percentile([7 * 1_000_000], 50) != 7 * 1_000_000:
        raise SystemExit("single-sample self-test failed")
    if percentile([7 * 1_000_000], 99) != 7 * 1_000_000:
        raise SystemExit("single-sample p99 self-test failed")

    corpus = "ab|c"
    glyphs = sum(len(part) for part in corpus.split("|"))
    header = {
        "status": "complete",
        "lexicon_bin": "present",
        "words": "3",
        "corpus": corpus,
        "warmup_passes": "1",
        "measured_passes": "1",
        "onnx_window": "5",
        "rerank_model": "absent",
        "sdk_int": "34",
        "abis": "x86_64",
        "fingerprint": "test",
        "heap_max": "1",
        "scan_running_at_first_char_return": "true",
    }
    rows: list[tuple[str, str, int, str]] = []
    for index in range(glyphs):
        rows.append(("warmup", "key_to_first_candidate", (index + 1) * 1_000_000, ""))
        rows.append(("warmup", "lookup", (index + 1) * 1_000_000, ""))
        rows.append(("measured", "key_to_first_candidate", (index + 1) * 1_000_000, ""))
        rows.append(("measured", "lookup", (index + 1) * 1_000_000, ""))
    rows.append(("startup", "startup_scan", 5_000_000_000, ""))
    rows.append(("startup", "startup_build", 1_000_000_000, ""))
    rows.append(("startup", "first_char", 2_000_000, ""))
    rows.append(("startup", "first_char_lookup", 1_000_000, ""))
    text = render(header, rows)
    if "未驗證" not in text:
        raise SystemExit("absent onnx should be 未驗證")
    if "3.000 ms" not in text:
        raise SystemExit("expected measured p95 to use only the measured rows")
    if LABEL not in text:
        raise SystemExit("missing emulator label")
    empty_extra = "startup\tengine_open\t5\t\nmeasured\tkey_to_first_candidate\t1\tlabel=a\n"
    parsed_rows = []
    for raw in empty_extra.splitlines():
        fields = raw.rstrip("\r\n").split("\t")
        if len(fields) != 4:
            raise SystemExit(f"empty extra field split into {len(fields)}")
        parsed_rows.append(fields)
    if parsed_rows[0][3] != "":
        raise SystemExit("empty extra was not preserved")
    print("phase0-summary self-test ok")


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
    text = render(header, rows)
    if args.markdown is not None:
        args.markdown.write_text(text, encoding="utf-8")
    sys.stdout.write(text)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
