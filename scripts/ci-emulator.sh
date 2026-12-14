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
# Earlier runner images ship tools 12, which can silently create target=android-0
# for API 37. Use a minor-SDK aware avdmanager and verify what it created.
sdkmanager --install --channel=0 "cmdline-tools;22.0" > "$RUNNER_TEMP/airq-tools.txt"
export PATH="$ANDROID_HOME/cmdline-tools/22.0/bin:$PATH"
hash -r
test -x "$ANDROID_HOME/cmdline-tools/22.0/bin/avdmanager"
sdkmanager --version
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
grep -Fx "target=android-$platform" "$ANDROID_AVD_HOME/AirQSynthetic.ini"
avd_config="$ANDROID_AVD_HOME/AirQSynthetic.avd/config.ini"
sed -i -E '/^(disk\.dataPartition\.size|hw\.ramSize)[ ]*=/d' "$avd_config"
printf 'disk.dataPartition.size=8192M\nhw.ramSize=4096\n' >> "$avd_config"
df -h "$ANDROID_AVD_HOME"
emulator @AirQSynthetic -port 5556 -no-audio -no-window -no-boot-anim -no-snapshot \
  -gpu software -memory 4096 -no-metrics > "$RUNNER_TEMP/airq-boot.txt" 2>&1 &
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
    pid_before="$(adb -s "$ANDROID_SERIAL" shell pidof system_server surfaceflinger || true)"
    sleep 10
    pid_after="$(adb -s "$ANDROID_SERIAL" shell pidof system_server surfaceflinger || true)"
    [[ -n "$pid_before" && "$pid_before" == "$pid_after" ]] || continue
    bash scripts/optimised-ui.sh
    exit 0
  fi
  sleep 2
done
adb -s "$ANDROID_SERIAL" shell df -h /data
echo "Emulator storage unavailable"
exit 1
