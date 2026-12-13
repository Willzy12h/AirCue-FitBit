#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
sha256sum --check <<'CHECKSUMS'
621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8  gradle/wrapper/gradle-wrapper.jar
a5a5c199ba02189ae8c46a334223371a20599d9c298ef65e7540ede4a3f72d59  gradlew
CHECKSUMS
props=gradle/wrapper/gradle-wrapper.properties
grep -Fxq 'distributionUrl=https\://services.gradle.org/distributions/gradle-9.9.4-bin.zip' "$props"
grep -Fxq 'distributionSha256Sum=b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b' "$props"
grep -Fxq 'validateDistributionUrl=true' "$props"
test "$(grep -c '^distributionUrl=' "$props")" -eq 1
test "$(grep -c '^distributionSha256Sum=' "$props")" -eq 1
grep -Fq 'eed3e0c994d7588d27f74e80c5623a97118006d78ed2c5bb756af97903815a27' scripts/check.sh
