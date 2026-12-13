#!/usr/bin/env python3
"""Check only public tool archives. No workspace source or user data is uploaded."""
import hashlib
import io
import json
import subprocess
import sys
import zipfile
from pathlib import Path

PINS = {
    "gradle-9.9.4-bin.zip": "b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b",
    "kotlin-compiler-2.5.0.zip": "eed3e0c994d7588d27f74e80c5623a97118006d78ed2c5bb756af97903815a27",
}
OMITTED = "kotlinc/lib/kotlin-main-kts.jar"


def index(folder):
    sources = {}
    for filename, digest in PINS.items():
        file = folder / filename
        if hashlib.sha256(file.read_bytes()).hexdigest() != digest:
            raise SystemExit("Archive integrity failure: " + filename)
        with zipfile.ZipFile(file) as archive:
            for member in sorted(archive.namelist()):
                if not member.endswith(".jar") or "/lib/" not in member:
                    continue
                with zipfile.ZipFile(io.BytesIO(archive.read(member))) as jar:
                    for name in jar.namelist():
                        if not (name.startswith("META-INF/maven/") and name.endswith("/pom.properties")):
                            continue
                        lines = jar.read(name).decode("latin1").splitlines()
                        props = dict(line.split("=", 1) for line in lines if "=" in line and not line.startswith("#"))
                        if all(props.get(k) for k in ("groupId", "artifactId", "version")):
                            key = (props["groupId"] + ":" + props["artifactId"], props["version"])
                            sources.setdefault(key, set()).add(member)
    return sources


def query(batch):
    queries = [{"package": {"name": n, "ecosystem": "Maven"}, "version": v} for n, v in batch]
    result = subprocess.run(
        ["curl", "--proto", "=https", "-fsS", "--max-time", "90", "-H", "Content-Type: application/json",
         "--data-binary", "@-", "https://api.osv.dev/v1/querybatch"],
        input=json.dumps({"queries": queries}).encode(), stdout=subprocess.PIPE, check=True,
    )
    rows = json.loads(result.stdout)["results"]
    if len(rows) != len(batch) or any("error" in row for row in rows):
        raise SystemExit("Incomplete advisory data")
    return rows


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Supply the folder containing both official ZIP files.")
    sources = index(Path(sys.argv[1]))
    keys = sorted(sources)
    if not keys:
        raise SystemExit("No Maven metadata detected")
    print(len(keys), "distinct Maven coordinates in official archives")
    failed = False
    for start in range(0, len(keys), 100):
        block = keys[start:start + 100]
        for key, result in zip(block, query(block)):
            for finding in result.get("vulns", []):
                for path in sorted(sources[key]):
                    excluded = path == OMITTED
                    print("EXCLUDED" if excluded else "REVIEW", *key, finding["id"], path)
                    if not excluded:
                        failed = True
    print("Scope is embedded Maven metadata only. Missing or shaded versions may be invisible.")
    sys.exit(1 if failed else 0)
