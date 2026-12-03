#!/usr/bin/env bash
# One script for android-emulator-runner. That action runs each script line
# in its own shell, so the measurement stays in this file.
set -euo pipefail

adb install -r -d app/build/outputs/apk/debug/app-debug.apk
adb install -r -t -d app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c

set +e
adb shell am instrument -w -e class com.fskeyboard.ime.perf.Phase0BaselineTest \
  com.fskeyboard.ime.debug.test/androidx.test.runner.AndroidJUnitRunner
status=$?
set -e

adb logcat -d -s FsKeyboard > "${GITHUB_WORKSPACE:-.}/phase0-logcat.txt" || true
adb exec-out run-as com.fskeyboard.ime.debug cat files/phase0/samples.tsv \
  > "${GITHUB_WORKSPACE:-.}/phase0-samples.tsv" || true

if [ "$status" -ne 0 ]; then
  echo "instrumentation exited $status" >&2
  exit "$status"
fi

test -s "${GITHUB_WORKSPACE:-.}/phase0-samples.tsv"
python3 tools/phase0-summary.py "${GITHUB_WORKSPACE:-.}/phase0-samples.tsv" \
  --markdown "${GITHUB_WORKSPACE:-.}/phase0-summary.md"
