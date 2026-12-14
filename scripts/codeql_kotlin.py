"""Compile the simulation for the CodeQL extractor. Never run or keep this output."""
import argparse
import subprocess
import tempfile
import zipfile
from pathlib import Path

import security_monitor as sm


def compile_for_analysis(folder, archive):
    filename = f"kotlin-compiler-{sm.ANALYSIS_KOTLIN}.zip"
    url = f"https://github.com/JetBrains/kotlin/releases/download/v{sm.ANALYSIS_KOTLIN}/{filename}"
    archive = archive or folder / filename
    sm.fetch(url, archive, sm.ANALYSIS_SHA256)
    # Extract only the verified JVM analysis classpath. No plugin, script host or build system.
    with zipfile.ZipFile(archive) as compiler:
        for jar in sm.ANALYSIS_JARS:
            (folder / jar).write_bytes(compiler.read("kotlinc/lib/" + jar))
    files = sorted((sm.ROOT / "core/src").rglob("*.kt"))
    sm.require(files and all(f.is_file() and f.resolve() == f for f in files), "Check Kotlin inputs")
    subprocess.run([
        "java", "-Djdk.serialFilter=!*", "-cp", str(folder / "*"),
        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-no-reflect", "-no-stdlib",
        "-classpath", str(folder / "kotlin-stdlib.jar"), "-jvm-target", "17", "-Werror",
        "-d", str(folder / "classes"), *map(str, files),
    ], cwd=folder, check=True, timeout=300)
    print(f"Compiled {len(files)} Kotlin files for extraction with the isolated JVM classpath.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--archive", type=Path, help="Optional local copy of the verified compiler archive")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix="airq-codeql-") as work:
        compile_for_analysis(Path(work), args.archive)
