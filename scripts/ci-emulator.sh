#!/bin/bash
# This check can run only on the disposable GitHub-hosted runner.
set -euo pipefail
[[ "$GITHUB_ACTIONS" == true && "$RUNNER_ENVIRONMENT" == github-hosted ]]
[[ -c /dev/kvm ]]
if [[ ! -w /dev/kvm ]]; then
  sudo chgrp "$(id -gn)" /dev/kvm
  sudo chmod g+rw /dev/kvm
fi
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"
export ANDROID_SERIAL="emulator-5556"
export ANDROID_AVD_HOME="$RUNNER_TEMP/airq-avd"
mkdir -p "$ANDROID_AVD_HOME"
if [[ -n "$(adb devices | awk 'NR>1 && NF{print $1}')" ]]; then
  echo "Refusing a runner with an existing target."
  exit 1
fi
sdkmanager --list --channel=0 > "$RUNNER_TEMP/airq-sdk.txt"
image=""
for platform in 37.2 37.1 37.0 37 36; do
  candidate="system-images;android-$platform;google_apis;x86_64"
  if grep -Fq "$candidate " "$RUNNER_TEMP/airq-sdk.txt"; then
    image="$candidate"
    break
  fi
done
[[ -n "$image" ]]
echo "Synthetic Android tests using $image"
sdkmanager --install --channel=0 emulator "$image" > "$RUNNER_TEMP/airq-image.txt"
echo no | avdmanager create avd -k "$image" -n AirQSynthetic -d pixel_6
# Force a usable writable /data image, independent of the hardware profile default.
avd_config="$ANDROID_AVD_HOME/AirQSynthetic.avd/config.ini"
sed -i '/^disk.dataPartition.size[ ]*=/d' "$avd_config"
echo 'disk.dataPartition.size=6G' >> "$avd_config"
df -h "$ANDROID_AVD_HOME"
emulator @AirQSynthetic -port 5556 -no-audio -no-window -no-boot-anim -no-snapshot \
  -gpu swiftshader -memory 2560 -no-metrics > "$RUNNER_TEMP/airq-boot.txt" 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
for i in $(seq 1 120); do
  if ! kill -0 "$pid" 2>/dev/null; then tail -25 "$RUNNER_TEMP/airq-boot.txt"; exit 1; fi
  if [[ "$(adb -s "$ANDROID_SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" == 1 ]]; then
    break
  fi
  sleep 2
done
[[ "$(adb -s "$ANDROID_SERIAL" shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]
# sys.boot_completed can precede user storage, the package service and the unlock broadcast.
for i in $(seq 1 60); do
  if adb -s "$ANDROID_SERIAL" shell am get-started-user-state 0 | grep -q RUNNING_UNLOCKED &&
     adb -s "$ANDROID_SERIAL" shell pm path android | grep -q '^package:' &&
     adb -s "$ANDROID_SERIAL" shell df -k /data | awk 'NR == 2 && $4 > 524288 {ok=1} END {exit !ok}'; then
    adb -s "$ANDROID_SERIAL" shell df -h /data
    sleep 8
    python3 scripts/emu-check.py
    exit 0
  fi
  sleep 2
done
adb -s "$ANDROID_SERIAL" shell df -h /data
echo "Emulator storage unavailable"
exit 1
