#!/usr/bin/env bash
# Run in the reviewed source checkout before producing any APK. Does not sign, install or publish.
set -euo pipefail
cd "$(dirname "$0")/.."
bash scripts/check-pins.sh
python3 -B scripts/test_security_monitor.py
python3 -B scripts/security_monitor.py --release --monthly
./gradlew --no-daemon --warning-mode=fail check
./gradlew -p android --no-daemon --warning-mode=fail --dependency-verification=strict \
  :app:testReleaseUnitTest :app:lintRelease
echo 'Review CodeQL and the separate emulator and final APK checks in docs/SECURITY-CHECKS.md.'
