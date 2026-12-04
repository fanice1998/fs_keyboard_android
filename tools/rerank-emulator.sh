#!/usr/bin/env bash
# One script for android-emulator-runner. That action runs each script line
# in its own shell, so the measurement stays in this file.
set -euo pipefail

ROOT="${GITHUB_WORKSPACE:-.}"

# am instrument exits 0 when the test process finishes, including when tests
# fail. Decide from the output. AndroidJUnitRunner prints "OK (1 test)" for a
# single test and "OK (N tests)" otherwise; N must be greater than 0.
instrument_output_passed() {
  local text="$1"
  local line
  local saw_ok=0
  local failed=0

  if [[ "$text" == *'FAILURES!!!'* ]]; then
    echo "instrumentation output contains FAILURES!!!" >&2
    failed=1
  fi
  if [[ "$text" == *'INSTRUMENTATION_STATUS_CODE: -2'* ]]; then
    echo "instrumentation output contains INSTRUMENTATION_STATUS_CODE: -2" >&2
    failed=1
  fi
  if [[ "$text" == *'INSTRUMENTATION_FAILED'* ]]; then
    echo "instrumentation output contains INSTRUMENTATION_FAILED" >&2
    failed=1
  fi
  if [[ "$text" == *'Process crashed'* ]]; then
    echo "instrumentation output contains Process crashed" >&2
    failed=1
  fi

  while IFS= read -r line || [[ -n "$line" ]]; do
    if [[ "$line" =~ ^[[:space:]]*OK\ \([1-9][0-9]*\ tests?\)[[:space:]]*$ ]]; then
      saw_ok=1
      break
    fi
  done <<< "$text"

  if [[ "$saw_ok" -ne 1 ]]; then
    echo "no OK (N tests) line with N>0" >&2
    failed=1
  fi
  [[ "$failed" -eq 0 ]]
}

adb install -r -d app/build/outputs/apk/debug/app-debug.apk
adb install -r -t -d app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

# Same emulator session as the ONNX timing below. KeyStage must not measure
# to zero when the emoji surface is still gone (issue #23).
run_instrument() {
  local class_name="$1"
  local output status normalized
  set +e
  output=$(adb shell am instrument -w -r -e class "$class_name" \
    com.fskeyboard.ime.debug.test/androidx.test.runner.AndroidJUnitRunner 2>&1)
  status=$?
  set -e
  printf '%s\n' "$output"
  if [ "$status" -ne 0 ]; then
    echo "instrumentation exited $status for $class_name" >&2
    exit "$status"
  fi
  normalized=$(printf '%s\n' "$output" | tr -d '\r')
  if ! instrument_output_passed "$normalized"; then
    echo "instrumentation report failed for $class_name" >&2
    exit 1
  fi
}

run_instrument com.fskeyboard.ime.ui.KeyStageHeightTest

adb logcat -c

set +e
instrument_output=$(adb shell am instrument -w -r -e class com.fskeyboard.ime.rerank.OnnxRerankTimingTest \
  com.fskeyboard.ime.debug.test/androidx.test.runner.AndroidJUnitRunner 2>&1)
status=$?
set -e

# Always show the instrumentation report, pass or fail.
printf '%s\n' "$instrument_output"

adb logcat -d -s FsKeyboard > "$ROOT/rerank-logcat.txt" || true
adb exec-out run-as com.fskeyboard.ime.debug cat files/rerank-timing/samples.tsv \
  > "$ROOT/rerank-samples.tsv" || true

summary=0
if [ -s "$ROOT/rerank-samples.tsv" ]; then
  python3 tools/rerank-summary.py "$ROOT/rerank-samples.tsv" \
    --markdown "$ROOT/rerank-summary.md" || summary=$?
fi

normalized=$(printf '%s\n' "$instrument_output" | tr -d '\r')
parse_fail=0
if ! instrument_output_passed "$normalized"; then
  parse_fail=1
fi
if [ ! -s "$ROOT/rerank-samples.tsv" ]; then
  echo "samples.tsv is missing" >&2
  parse_fail=1
fi

if [ "$status" -ne 0 ]; then
  echo "instrumentation exited $status" >&2
  exit "$status"
fi
if [ "$parse_fail" -ne 0 ]; then
  exit 1
fi
exit "$summary"
