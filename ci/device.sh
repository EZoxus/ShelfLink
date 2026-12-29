#!/usr/bin/env bash
# Runs one part of the device tests in an emulator: device.sh speed|screens|compare. Everything worth looking at ends up in results/.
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
    earlier=$failed
    for attempt in 1 2 3; do
      failed=0
      run before BeforeUpgradeTest
      [ $failed = 0 ] && break
    done
    [ $earlier = 0 ] || failed=1
    # Installed over the old version, as an update on a phone.
    adb install -r new.apk || failed=1
    run after AfterUpgradeTest
    run after LibraryTimingTest
    ;;
  screens)
    adb install -r new.apk || failed=1
    for test in BrowserTest ReaderTest AppTest; do run after "$test"; done
    python3 -c "import sys; sys.path.insert(0, 'ci/fixtures'); from books import alice_epub; open('phone-book.epub', 'wb').write(alice_epub('Phone Book'))"
    adb push phone-book.epub /sdcard/Download/
    adb shell content call --uri content://media --method scan_volume --arg external_primary
    run after KeepingTest
    ;;
  compare)
    # The old code, built in the same way as the new one, so that only the code differs. Taking turns
    # keeps a slow moment of the computer from deciding the result.
    for round in 1 2; do
      for version in old-optimized new; do
        adb uninstall "$APP"
        adb install "$version.apk"
        run "$version-$round" LibraryTimingTest
      done
    done
    # Real websites can be down, so these never decide the result.
    before=$failed
    run real RealSitesTest
    failed=$before
    ;;
esac

adb pull "/sdcard/Android/data/$TESTS/files" results/pictures
adb logcat -d -v time | grep -E 'ShelfLink|AndroidRuntime|FATAL|app\.shelflink|chromium' | tail -3000 > results/logcat.txt
exit $failed
