#!/usr/bin/env bash
# One script for android-emulator-runner. That action runs each script line
# in its own shell, so the measurement stays in this file.
set -euo pipefail

ROOT="${GITHUB_WORKSPACE:-.}"

# am instrument exits 0 when the test process finishes, including when tests
# fail. Decide from the output. AndroidJUnitRunner prints "OK (1 test)" for a
# single test and "OK (N tests)" otherwise; N must be greater than 0.
#
# A failed launch dumps `adb logcat -b crash -d` into the job log and into
# rerank-logcat.txt (uploaded on failure, before the ONNX step overwrites it).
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
dump_crash_logcat() {
  local dest="$ROOT/rerank-logcat.txt"
  # The crash buffer is flushed after am instrument returns.
  sleep 2
  {
    echo "----- adb logcat -b crash -d -----"
    adb logcat -b crash -d || true
    echo "----- end adb logcat -b crash -d -----"
    echo "----- adb logcat -d -s AndroidRuntime -----"
    adb logcat -d -s AndroidRuntime:E || true
    echo "----- end AndroidRuntime -----"
  } | tee "$dest"
}

run_instrument() {
  local class_name="$1"
  local output status normalized
  adb logcat -c || true
  set +e
  output=$(adb shell am instrument -w -r -e class "$class_name" \
    com.fskeyboard.ime.debug.test/androidx.test.runner.AndroidJUnitRunner 2>&1)
  status=$?
  set -e
  printf '%s\n' "$output"
  normalized=$(printf '%s\n' "$output" | tr -d '\r')
  if [ "$status" -ne 0 ] || ! instrument_output_passed "$normalized"; then
    echo "instrumentation failed for $class_name (exit $status)" >&2
    dump_crash_logcat
    if [ "$status" -ne 0 ]; then
      exit "$status"
    fi
    exit 1
  fi
}

# Issue 43: system keyboard settings opens ImeSettingsActivity. Run this
# before the other instrumentation so a crash log is not cleared away.
run_instrument com.fskeyboard.ime.settings.ImeSettingsLaunchTest#noCrashFileReachesResumed
run_instrument com.fskeyboard.ime.settings.ImeSettingsLaunchTest#largeCrashFileReachesResumed

# The same process starts when a text field takes focus. Restore the previous
# IME afterwards so the ONNX timing step is not measuring our keyboard.
previous_ime=$(adb shell settings get secure default_input_method | tr -d '\r')
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell ime enable com.fskeyboard.ime.debug/com.fskeyboard.ime.FsKeyboardService
adb shell ime set com.fskeyboard.ime.debug/com.fskeyboard.ime.FsKeyboardService
run_instrument com.fskeyboard.ime.settings.ImeStartupTest
if [ -n "${previous_ime}" ] && [ "${previous_ime}" != "null" ]; then
  adb shell ime set "${previous_ime}" || true
fi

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
