set -e
mkdir -p shots
adb install -r app/build/outputs/apk/debug/app-debug.apk
set +e; timeout 900 node tools/check.mjs 2>&1 | tee shots/check.txt; R=${PIPESTATUS[0]}; set -e
adb uninstall tj.repro.gorodslov; adb install gorod-slov.apk; adb shell am start -W -n tj.repro.gorodslov/.MainActivity; sleep 8; adb exec-out screencap -p > shots/09_release.png
exit $R
