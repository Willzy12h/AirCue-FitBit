#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build
out="$(mktemp -d "${TMPDIR:-/tmp}/airq-check.XXXXXXXX")"
# Only the newly allocated test tool directory is temporary.
trap 'python3 -c "import shutil, sys; shutil.rmtree(sys.argv[1])" "$out"' EXIT
kotlin_zip="${AIRQ_KOTLIN_ZIP:-$out/kotlin-compiler-2.5.0.zip}"
if [[ -z "${AIRQ_KOTLIN_ZIP:-}" ]]; then
  curl -fsSL --retry 2 --proto '=https' --proto-redir '=https' --connect-timeout 60 --max-time 240 \
    'https://github.com/JetBrains/kotlin/releases/download/v2.5.0/kotlin-compiler-2.5.0.zip' -o "$kotlin_zip"
fi
echo "eed3e0c994d7588d27f74e80c5623a97118006d78ed2c5bb756af97903815a27  $kotlin_zip" | sha256sum -c -
# Exclude the optional script host and its bundled Guava (GHSA-xxph-c9ww-hj94).
unzip -q "$kotlin_zip" -d "$out" -x 'kotlinc/lib/kotlin-main-kts.jar'
test ! -e "$out/kotlinc/lib/kotlin-main-kts.jar"
sources=(core/src/main/kotlin/airq/*.kt core/src/test/kotlin/airq/*.kt)
"$out/kotlinc/bin/kotlinc" '-J-Djdk.serialFilter=!*' -Werror -jvm-target 17 "${sources[@]}" -d "$out/classes"
java '-Djdk.serialFilter=!*' -cp "$out/classes:$out/kotlinc/lib/kotlin-stdlib.jar" airq.ChecksKt
node scripts/check-design.mjs
