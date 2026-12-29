#!/bin/bash
# Запускает проверку в эмуляторе и сохраняет снимки экранов.
mkdir -p shots
adb shell getprop ro.product.cpu.abilist
adb install -r --abi arm64-v8a app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell settings put global hide_error_dialogs 1
for p in com.google.android.googlequicksearchbox com.android.vending com.google.android.apps.photos com.google.android.youtube; do adb shell pm disable-user --user 0 $p; done
adb logcat -c
adb shell am instrument -w tj.repro.schetchik.test/androidx.test.runner.AndroidJUnitRunner | tee shots/result.txt
adb pull /sdcard/Movies/SchetchikPro shots/clips; ls -la shots/clips; for f in shots/clips/*.mp4; do ffprobe -v error -show_entries stream=codec_name,width,duration,nb_frames -of csv "$f" | tee -a shots/clips.txt; done
adb logcat -d | grep -E "RESULT|Schetchik|AndroidRuntime|FATAL|ExoPlayer|MediaPipe|tflite" | tail -400 > shots/log.txt
grep RESULT shots/log.txt
for f in $(adb shell ls /sdcard/Pictures | tr -d '\r' | grep png); do adb pull "/sdcard/Pictures/$f" shots/ > /dev/null; done
adb pull /sdcard/Android/data/tj.repro.schetchik/files/heap.hprof /tmp/heap.hprof && python3 tools/heap.py /tmp/heap.hprof | tee shots/heap.txt
ls -la shots; docker logs cam 2>&1 | tail -20
grep -q "^OK (" shots/result.txt
