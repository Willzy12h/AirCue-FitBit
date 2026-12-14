#!/usr/bin/env python3
"""Check public Maven coordinates only, using Gradle's verified Android graph."""
from pathlib import Path
import json
import subprocess
import sys
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1] / "android"
verified = ET.parse(root / "gradle/verification-metadata.xml").findall(".//{*}component")
versions = {(c.get("group"), c.get("name"), c.get("version")) for c in verified}
runtime = set()
for line in (root / "app/gradle.lockfile").read_text().splitlines():
    if "=" not in line or line.startswith(("#", "empty=")):
        continue
    key, scopes = line.split("=", 1)
    if "releaseRuntimeClasspath" in scopes.split(","):
        runtime.add(tuple(key.split(":")))
if not runtime or not versions:
    sys.exit("Release lock or verification metadata missing")
groups = sorted(versions | runtime)
print(f"{len(runtime)} release graph entries, {len(groups)} distinct Android graph entries overall")
found = 0
for start in range(0, len(groups), 80):
    part = groups[start:start + 80]
    req = {"queries": [{"package": {"ecosystem": "Maven", "name": f"{g}:{n}"}, "version": v}
                       for g, n, v in part]}
    raw = subprocess.run(
        ["curl", "-fsS", "--proto", "=https", "--retry", "3", "--max-time", "90",
         "-H", "Content-Type: application/json", "--data-binary", "@-", "https://api.osv.dev/v1/querybatch"],
        input=json.dumps(req).encode(), stdout=subprocess.PIPE, check=True
    )
    rows = json.loads(raw.stdout)["results"]
    if len(rows) != len(part) or any("error" in row for row in rows):
        sys.exit("Incomplete response from OSV")
    for coord, row in zip(part, rows):
        for entry in row.get("vulns", []):
            found += 1
            print("RELEASE" if coord in runtime else "TOOL/TEST", ":".join(coord), entry["id"])
print(f"{found} advisory matches. Metadata-only coverage cannot rule out vulnerabilities.")
sys.exit(1 if found else 0)
