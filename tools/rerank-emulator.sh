#!/usr/bin/env bash
# One script for android-emulator-runner. That action runs each script line
# in its own shell, so the measurement stays in this file.
set -euo pipefail

ROOT="${GITHUB_WORKSPACE:-.}"

adb install -r -d app/build/outputs/apk/debug/app-debug.apk
adb install -r -t -d app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c

set +e
adb shell am instrument -w -e class com.fskeyboard.ime.rerank.OnnxRerankTimingTest \
  com.fskeyboard.ime.debug.test/androidx.test.runner.AndroidJUnitRunner
status=$?
set -e

adb logcat -d -s FsKeyboard > "$ROOT/rerank-logcat.txt" || true
adb exec-out run-as com.fskeyboard.ime.debug cat files/rerank-timing/samples.tsv \
  > "$ROOT/rerank-samples.tsv" || true

summary=0
if [ -s "$ROOT/rerank-samples.tsv" ]; then
  python3 tools/rerank-summary.py "$ROOT/rerank-samples.tsv" \
    --markdown "$ROOT/rerank-summary.md" || summary=$?
fi

if [ "$status" -ne 0 ]; then
  echo "instrumentation exited $status" >&2
  exit "$status"
fi
if [ ! -s "$ROOT/rerank-samples.tsv" ]; then
  echo "samples.tsv is missing" >&2
  exit 1
fi
exit "$summary"
