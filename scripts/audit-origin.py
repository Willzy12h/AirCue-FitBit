#!/usr/bin/env python3
"""Independently re-fetch primary artifacts over HTTPS and compare pinned SHA-256."""
from concurrent.futures import ThreadPoolExecutor
import hashlib
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET

selected = set("""
activity-compose compose-bom foundation-android material3-android ui-android core-ktx
graphics-path lifecycle-runtime-compose-android aapt2 gradle apksig builder
guava commons-lang3 httpclient jose4j bcpkix-jdk18on bcprov-jdk18on bcutil-jdk18on
jdom2 kotlin-gradle-plugin compose-compiler-gradle-plugin kotlin-stdlib
""".split())
base = Path(__file__).resolve().parents[1] / "android"
nodes = ET.parse(base / "gradle/verification-metadata.xml").findall(".//{*}component")
work = []
for c in nodes:
    g, name, v = (c.get(key) for key in ("group", "name", "version"))
    if name not in selected or name == "kotlin-stdlib" and v != "2.5.0":
        continue
    origin = ("https://dl.google.com/dl/android/maven2/" if g.startswith(("androidx.", "com.android."))
              else "https://repo.maven.apache.org/maven2/")
    for artifact in c.findall("{*}artifact"):
        file = artifact.get("name")
        if not file.endswith((".aar", ".jar")) and name != "compose-bom":
            continue
        if any(not re.fullmatch(r"[A-Za-z0-9._-]+", part) or ".." in part for part in [g, name, v, file]):
            raise SystemExit("Unexpected artifact name")
        if file.endswith(".aar") and v not in file:
            file = name + "-" + v + ".aar"
        url = origin + "/".join([g.replace(".", "/"), name, v, file])
        work.append((name, v, url, artifact.find("{*}sha256").get("value")))

if {task[0] for task in work} != selected:
    raise SystemExit("Unexpected artifact inventory. Review changes before updating this list.")


def check(task):
    name, v, url, expected = task
    data = subprocess.check_output(
        ["curl", "-fsS", "--proto", "=https", "--max-time", "120", "--retry", "2", url])
    if hashlib.sha256(data).hexdigest() != expected:
        raise SystemExit("Digest mismatch: " + name + " " + v)
    print("PASS", name, v, flush=True)


with ThreadPoolExecutor(max_workers=3) as pool:
    list(pool.map(check, work))
print("Verified", len(work), "selected primary artifacts. This rechecks origin bytes, not author signatures.")
