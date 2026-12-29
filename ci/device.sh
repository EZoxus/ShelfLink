#!/usr/bin/env bash
# Runs one part of the device tests in an emulator: device.sh speed|screens. Everything worth looking at ends up in results/.
set -uo pipefail
mkdir -p results
APP=app.shelflink.reader.test
TESTS=app.shelflink.devicetests
failed=0

pip install --quiet pillow
python3 ci/fixtures/server.py 8099 > results/server.log 2>&1 &
adb wait-for-device
adb shell settings put global window_animation_scale 1
# Android's own messages would cover the app: "Viewing full screen", and "isn't responding" on a busy computer.
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell settings put global hide_error_dialogs 1
adb logcat -G 8M
adb logcat -c

run() { # label, test class
  adb shell am instrument -w -e label "$1" -e class "$TESTS.$2" "$TESTS/androidx.test.runner.AndroidJUnitRunner" | tee "results/$1-$2.txt"
  grep -q '^OK (' "results/$1-$2.txt" || { failed=1; echo "FAILED $1 $2"; }
}

adb install -r device-tests.apk
case "$1" in
  speed)
    adb install -r old.apk
    run before LibraryTimingTest
    # This only prepares the old app. Google's own updates sometimes close it in a new emulator.
    was_failed=$failed
    run before BeforeUpgradeTest || true
    if [ "$failed" != "$was_failed" ]; then
      failed=$was_failed
      run before BeforeUpgradeTest
    fi
    # Installed over the old version, as an update on a phone.
    adb install -r new.apk || failed=1
    run after AfterUpgradeTest
    run after LibraryTimingTest
    ;;
  screens)
    adb install -r new.apk || failed=1
    for test in BrowserTest ReaderTest AppTest; do run after "$test"; done
    ;;
esac

adb pull "/sdcard/Android/data/$TESTS/files" results/pictures
adb logcat -d -v time | grep -E 'ShelfLink|AndroidRuntime|FATAL|app\.shelflink|chromium' | tail -3000 > results/logcat.txt
exit $failed
