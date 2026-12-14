#!/bin/bash
# Exercise a copy of the optimised build with an ephemeral emulator-only identity.
# No distribution key, personal device, public package or deployment.
set -euo pipefail
[[ "$GITHUB_ACTIONS" == true && "$RUNNER_ENVIRONMENT" == github-hosted ]]
[[ "$ANDROID_SERIAL" == emulator-5556 ]]
umask 077
testdir="$(mktemp -d "$RUNNER_TEMP/airq-test.XXXXXXXX")"
export AIRQ_TEST_SECRET
AIRQ_TEST_SECRET="$(openssl rand -hex 24)"
tools="$ANDROID_HOME/build-tools/37.0.0"
unsigned=android/app/build/outputs/apk/release/app-release-unsigned.apk
keytool -genkeypair -keystore "$testdir/temporary.p12" -storetype PKCS12 -alias disposable \
  -storepass:env AIRQ_TEST_SECRET -keyalg RSA -keysize 3072 -validity 1 -dname 'CN=Disposable UI Test'
"$tools/apksigner" sign --ks "$testdir/temporary.p12" --ks-pass env:AIRQ_TEST_SECRET \
  --min-sdk-version 35 --v1-signing-enabled false --v3-signing-enabled true --v4-signing-enabled false \
  --out "$testdir/optimised.apk" "$unsigned"
unset AIRQ_TEST_SECRET
"$tools/apksigner" verify "$testdir/optimised.apk"
python3 - "$unsigned" "$testdir/optimised.apk" <<'PY'
from sys import argv
from zipfile import ZipFile
with ZipFile(argv[1]) as original, ZipFile(argv[2]) as copy:
    if original.namelist() != copy.namelist() or any(original.read(n) != copy.read(n) for n in original.namelist()):
        raise SystemExit("UI test payload differs from the optimised build")
print("PASS identical optimised payload in disposable UI test")
PY
AIRQ_TEST_APK="$testdir/optimised.apk" python3 scripts/emu-check.py
