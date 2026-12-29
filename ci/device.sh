#!/usr/bin/env bash
# Runs the device tests in an emulator. Everything worth looking at ends up in results/.
set -uo pipefail
mkdir -p results
APP=app.shelflink.reader.test
TESTS=app.shelflink.devicetests
failed=0

pip install --quiet pillow
python3 ci/fixtures/server.py 8099 > results/server.log 2>&1 &
adb wait-for-device
adb shell settings put global window_animation_scale 1
adb logcat -G 8M
adb logcat -c

run() { # label, test class
  adb shell am instrument -w -e label "$1" -e class "$TESTS.$2" "$TESTS/androidx.test.runner.AndroidJUnitRunner" | tee "results/$1-$2.txt"
  grep -q '^OK (' "results/$1-$2.txt" || { failed=1; echo "FAILED $1 $2"; }
}

adb install -r device-tests.apk
if [ "${ONLY_NEW:-}" != yes ]; then
  adb install -r old.apk
  run before LibraryTimingTest
  run before BeforeUpgradeTest
fi
# Installed over the old version, as an update on a phone.
adb install -r new.apk || failed=1
[ "${ONLY_NEW:-}" = yes ] || run after AfterUpgradeTest
run after LibraryTimingTest
for test in BrowserTest ReaderTest AppTest; do run after "$test"; done

adb pull "/sdcard/Android/data/$TESTS/files" results/pictures
adb logcat -d -v time | grep -E 'ShelfLink|AndroidRuntime|FATAL|app\.shelflink|chromium' | tail -3000 > results/logcat.txt
exit $failed
