#!/usr/bin/env python3
"""Check reviewed public dependency identifiers. No runtime data, tracker, or APK required."""
import argparse
import datetime as dt
import hashlib
import http.client
import json
import os
import re
import runpy
import subprocess
import sys
import tempfile
import tomllib
import xml.etree.ElementTree as ET
from collections import Counter
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TOOLS = runpy.run_path(str(ROOT / "scripts/audit-tools.py"))
LOCK_DIGEST = "9a0a7cd360a8ddb91daf30960903647e8b73471c82ac98b30f3c8afec4a7ba4b"
TLS = "3.6.8"
TLS_COMMIT = "82e69999f91126589a28b70dd75b69fbcabe2711"
TLS_END = dt.date(2027, 3, 28)
OSV_VERSION = "2.7.1"
OSV_DIGEST = "fb7dab19a8bd9bbe5c3189f09d4b7ee1820c9553a23bac202648a56efd2f6ee8"
OSV_COMMIT = "02f96a40691c2d155fdda799af436e111231e365"
# CodeQL 2.27.7 requires a Kotlin version below 2.4.30. JVM analysis only.
# Remove the shim when https://github.com/github/codeql/issues/23167 is resolved.
ANALYSIS_KOTLIN = "2.4.21"
ANALYSIS_SHA256 = "7cc140e76daf416a0424a5557f99afd7ca89ebd463ea1101261e3e01c33e75cd"
ANALYSIS_JARS = {
    "kotlin-compiler.jar": ("org.jetbrains.kotlin:kotlin-compiler", ANALYSIS_KOTLIN),
    "kotlin-stdlib.jar": ("org.jetbrains.kotlin:kotlin-stdlib", ANALYSIS_KOTLIN),
    "kotlinx-coroutines-core-jvm.jar": ("org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm", "1.8.0"),
    "annotations-13.0.jar": ("org.jetbrains:annotations", "13.0"),
}
KOTLIN = "2.5.0"
GRADLE = "9.9.4"
IDENT = r"[A-Za-z0-9][A-Za-z0-9_.-]{0,155}"
SHA = r"[a-f0-9]{40}"
DIGEST = r"[a-f0-9]{64}"
CURL = ["curl", "-q", "--fail", "--silent", "--show-error", "--proto", "=https",
        "--connect-timeout", "15", "--max-time", "100", "--retry", "2"]


class AuditError(Exception):
    """Incomplete evidence is not a clean scan."""


def require(ok, why):
    if not ok:
        raise AuditError(why)


@dataclass(frozen=True)
class Package:
    name: str
    version: str
    scope: str
    ecosystem: str = "Maven"

    @property
    def request(self):
        if self.ecosystem == "git":
            return {"commit": self.version}
        return {"package": {"name": self.name, "ecosystem": self.ecosystem}, "version": self.version}


def maven(name, version, scope):
    require(re.fullmatch(f"{IDENT}:{IDENT}", name) and re.fullmatch(IDENT, version),
            "Invalid Maven coordinate. Review the inventory locally.")
    return Package(name, version, scope)


def sha256(file):
    with file.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def maven_path(url):
    for prefix in ("https://repo.maven.apache.org/maven2/", "https://dl.google.com/dl/android/maven2/"):
        if url.startswith(prefix):
            path = url[len(prefix):]
            require(all(re.fullmatch(IDENT, part) for part in path.split("/")), "Invalid artifact path")
            return path
    raise AuditError("Unapproved Maven repository")


def native(lock):
    # This is an immutable record of the source build, independent of the shipping app.
    require(sha256(lock) == LOCK_DIGEST, "Native review inventory changed. Reconcile source versions and hashes.")
    entries = []
    scope = "native-candidate"
    for line in lock.read_text().splitlines():
        digest, filename, url = line.split()
        require(re.fullmatch(DIGEST, digest), "Bad source digest")
        if filename in ("google-gg.zip", "bitgatt.zip"):
            project, sha = url.split("/")[-3::2]
            require(project in ("golden-gate", "bitgatt") and re.fullmatch(SHA, sha), "Missing source commit")
            entries.append(Package(project, sha, scope, "git"))
        elif filename == f"mbedtls-{TLS}.tar.bz2":
            entries.extend([Package("mbedtls", TLS_COMMIT, scope, "git"),
                            Package("mbedtls", TLS, scope, "OSS-Fuzz")])
        elif filename.endswith((".jar", ".aar")):
            path = maven_path(url)
            group, artifact, version, asset = path.rsplit("/", 3)
            require(asset == filename, "Artifact mismatch")
            entries.append(maven(group.replace("/", ".") + ":" + artifact, version, scope))
        elif filename not in {"kt.zip", "platform-37.2_r02.zip", "cmake-4.1.2-linux.zip",
                              "android-ndk-r30-linux.zip"}:
            raise AuditError("Unclassified native input")
    require(len(entries) == 9, "Native advisory coverage changed")
    return entries


def check_catalog(catalog, verified, runtime):
    """Do not report a previous lock as coverage for a changed dependency declaration."""
    libraries = catalog.get("libraries", {})
    require(libraries, "Empty Android version catalog")
    for section in ("plugins", "libraries"):
        for row in catalog.get(section, {}).values():
            require(isinstance(row, dict), "Review the new catalog format")
            version = row.get("version")
            if isinstance(version, dict):
                version = catalog["versions"][version["ref"]]
            if section == "plugins":
                plugin = row["id"]
                require((plugin, plugin + ".gradle.plugin", version) in verified,
                        "Gradle plugin update is missing verification metadata")
            else:
                group, artifact = row["module"].split(":")
                require(any(g == group and n == artifact and (version is None or version == v)
                            for g, n, v in runtime), "Android catalog and release runtime lock differ")


def registry_url(group, artifact):
    if (group, artifact) == ("org.jetbrains.kotlin.plugin.compose",
                             "org.jetbrains.kotlin.plugin.compose.gradle.plugin"):
        root = "https://plugins.gradle.org/m2/"
    else:
        require(group == "com.android.application" or group.startswith("androidx."),
                "Review registry for the new catalog entry")
        root = "https://dl.google.com/dl/android/maven2/"
    require(all(re.fullmatch(IDENT, part) for part in [*group.split("."), artifact]),
            "Invalid catalog path")
    return root + group.replace(".", "/") + "/" + artifact + "/maven-metadata.xml"


def stable_android(data, group, artifact):
    require(len(data) <= 2_000_000 and b"<!DOCTYPE" not in data and b"<!ENTITY" not in data,
            "Invalid Maven metadata")
    doc = ET.fromstring(data)
    require(doc.findtext("groupId") == group and doc.findtext("artifactId") == artifact,
            "Maven metadata identity mismatch")
    stable = [v.text for v in doc.findall("./versioning/versions/version")
              if re.fullmatch(r"[0-9]{1,8}(?:\.[0-9]{1,8}){2}", v.text or "")]
    require(stable, "No stable Android release in registry response")
    return max(stable, key=lambda value: tuple(map(int, value.split("."))))


def compare_versions(catalog):
    # The same in-memory catalog has already been checked against both locks and SHA-256 metadata.
    count = 0
    for section in ("plugins", "libraries"):
        for entry in catalog.get(section, {}).values():
            current = entry.get("version")
            if not current:
                continue  # The Compose BOM supplies these versions.
            if isinstance(current, dict):
                current = catalog["versions"][current["ref"]]
            if section == "plugins":
                group = entry["id"]
                artifact = group + ".gradle.plugin"
            else:
                group, artifact = entry["module"].split(":")
            url = registry_url(group, artifact)
            data = subprocess.check_output(CURL + [url], timeout=330)
            latest = stable_android(data, group, artifact)
            if latest != current:
                print(f"::warning::Review {group}:{artifact}, catalog {current}, stable {latest}")
            count += 1
    require(count, "No declared Android versions to check")
    print(f"Checked {count} direct Android versions against Google Maven and the Gradle Plugin Portal")


def android(root, compare=False):
    """Read data files only. Never build or execute a different branch."""
    base = root.resolve()

    def read(path):
        p = base / "android" / path
        require(p.is_file() and p.resolve() == p and p.stat().st_size < 8_000_000,
                f"Missing, linked or oversized Android input {path}")
        return p.read_text()

    raw = read("gradle/verification-metadata.xml")
    require("<!DOCTYPE" not in raw and "<!ENTITY" not in raw, "No DTDs in dependency metadata")
    metadata = ET.fromstring(raw)
    require(metadata.findtext(".//{*}verify-metadata") == "true", "Gradle must verify metadata")
    verified = set()
    for item in metadata.findall(".//{*}component"):
        key = tuple(item.attrib[k] for k in ("group", "name", "version"))
        artifacts = item.findall("{*}artifact")
        require(artifacts and all(any(re.fullmatch(DIGEST, h.get("value", ""))
                                      for h in a.findall("{*}sha256")) for a in artifacts),
                "A Gradle artifact lacks a SHA-256 pin")
        verified.add(key)
    runtime, locked = set(), set()
    for path in ("app/gradle.lockfile", "fixture/gradle.lockfile", "settings-gradle.lockfile"):
        for line in read(path).splitlines():
            if not line or line.startswith(("#", "empty=")):
                continue
            coord, sep, configs = line.partition("=")
            key = tuple(coord.split(":"))
            require(sep and configs and len(key) == 3, "Invalid Gradle lock entry")
            locked.add(key)
            if path.startswith("app/") and "releaseRuntimeClasspath" in configs.split(","):
                runtime.add(key)
    require(runtime and locked <= verified, "Missing release graph or unverified locked dependency")
    catalog = tomllib.loads(read("gradle/libs.versions.toml"))
    check_catalog(catalog, verified, runtime)
    if compare:
        compare_versions(catalog)
    return [maven(f"{group}:{name}", version,
                  "android-release" if (group, name, version) in runtime else "android-build-or-metadata")
            for group, name, version in sorted(verified)]


def actions(folder):
    pins = set()
    for file in folder.glob("*.y*ml"):
        for line in file.read_text().splitlines():
            if not re.match(r"^\s*(?:-\s*)?uses\s*:", line):
                continue
            match = re.fullmatch(r"\s*(?:-\s*)?uses:\s*([\w.-]+/[\w.-]+)(?:/[\w./-]+)?@("
                                 + SHA + r")\s+# v(\d+\.\d+\.\d+)\s*", line)
            require(match, "Pin every Action with a full Git SHA and a release version comment")
            repo, sha, tag = match.groups()
            pins.add(Package(repo, sha, "actions", "git"))
            pins.add(Package(repo, tag, "actions", "GitHub Actions"))
    require(pins, "No pinned GitHub Actions found")
    return sorted(pins, key=lambda p: (p.name, p.version))


def support(end, today):
    days = (end - today).days
    return "expired" if days <= 0 else "migrate" if days <= 90 else "supported"


def post_osv(batch):
    # Queries contain only reviewed public coordinates or 40-digit source commits.
    blob = subprocess.check_output(CURL + ["-H", "Content-Type: application/json",
                                   "--data-binary", "@-", "https://api.osv.dev/v1/querybatch"],
                                   input=json.dumps({"queries": batch}).encode(), timeout=330)
    return json.loads(blob)["results"]


def findings(packages):
    hits = []
    for start in range(0, len(packages), 80):
        batch = packages[start:start+80]
        rows = post_osv([pkg.request for pkg in batch])
        require(isinstance(rows, list) and len(rows) == len(batch), "Incomplete OSV result set")
        for pkg, row in zip(batch, rows):
            require(isinstance(row, dict) and not set(row) - {"vulns"} and isinstance(row.get("vulns", []), list),
                    "OSV error, incomplete page or unexpected format")
            for finding in row.get("vulns", []):
                require(isinstance(finding, dict) and re.fullmatch(IDENT, finding.get("id", "")),
                        "Invalid OSV advisory")
                hits.append(f"{pkg.scope} {pkg.name} {pkg.version} {finding['id']}")
    return hits


def bill(items):
    """Flat CycloneDX inventory of Maven artifacts with exact, distinct scopes."""
    by_key = {}
    for item in items:
        if item.ecosystem == "Maven":
            by_key.setdefault((item.name, item.version), set()).add(item.scope)
    components = []
    for (name, version), scopes in sorted(by_key.items()):
        group, artifact = name.split(":")
        components.append({"type": "library", "name": artifact, "group": group, "version": version,
                           "purl": f"pkg:maven/{group}/{artifact}@{version}",
                           "properties": [{"name": "airq:scope", "value": scope} for scope in sorted(scopes)]})
    return {"bomFormat": "CycloneDX", "specVersion": "1.6", "version": 1, "components": components}


def check_scanned(data, expected):
    seen = set()
    for result in data["results"]:
        for row in result["packages"]:
            p = row["package"]
            require(p.get("ecosystem") == "Maven", "Unexpected package in Maven scan")
            seen.add((p["name"], p["version"]))
    require(expected and seen == expected, "OSV-Scanner package coverage does not match the bill")


def fetch(url, path, digest):
    if not path.exists():
        subprocess.run(CURL + ["-L", "--proto-redir", "=https", "--max-time", "240",
                               "-o", str(path), url], check=True, timeout=750)
    require(path.is_file() and not path.is_symlink() and sha256(path) == digest,
            f"Verification failed for {path.name}")


def verify_exclusion(check):
    require("-x 'kotlinc/lib/kotlin-main-kts.jar'" in check and
            'test ! -e "$out/kotlinc/lib/kotlin-main-kts.jar"' in check,
            "Kotlin script host exclusion no longer enforced")


def included_tools(index):
    return [maven(n, v, "tools") for (n, v), paths in index.items() if paths - {TOOLS["OMITTED"]}]


def tooling(cache):
    check = (ROOT / "scripts/check.sh").read_text()
    props = (ROOT / "gradle/wrapper/gradle-wrapper.properties").read_text()
    require(f"gradle-{GRADLE}-bin.zip" in props and f"kotlin-compiler-{KOTLIN}.zip" in check,
            "Reconcile the build and monitor tool versions")
    verify_exclusion(check)
    for filename, digest in TOOLS["PINS"].items():
        source = ("https://services.gradle.org/distributions/" if filename.startswith("gradle-")
                  else f"https://github.com/JetBrains/kotlin/releases/download/v{KOTLIN}/")
        require(digest in (props if filename.startswith("gradle-") else check), "Tool hash drift")
        fetch(source + filename, cache / filename, digest)
    index = TOOLS["index"](cache)
    require(index, "No toolchain coordinates found")
    entries = included_tools(index)
    entries.extend(maven("org.jetbrains.kotlin:" + k, KOTLIN, "tools")
                   for k in ("kotlin-compiler", "kotlin-stdlib", "kotlin-compiler-embeddable"))
    entries.extend(maven(n, v, "codeql-jvm-only") for n, v in ANALYSIS_JARS.values())
    entries.append(Package("osv-scanner", OSV_COMMIT, "tools", "git"))
    return entries


def scan_maven(scanner, items, out):
    payload = bill(items)
    expected = {(x.name, x.version) for x in items if x.ecosystem == "Maven"}
    with tempfile.TemporaryDirectory(prefix="airq-bom-") as folder:
        root = Path(folder)
        (root / "inventory.cdx.json").write_text(json.dumps(payload))
        run = subprocess.run([str(scanner), "scan", "source", "--no-resolve", "--all-packages",
                              "--format", "json", "."], capture_output=True, cwd=root, timeout=240)
    require(run.returncode in (0, 1), f"OSV-Scanner failed with status {run.returncode}")
    data = json.loads(run.stdout)
    check_scanned(data, expected)
    out.mkdir(exist_ok=True, parents=True)
    (out / "maven.cdx.json").write_text(json.dumps(payload, indent=2) + "\n")
    print(f"Verified OSV-Scanner coverage of {len(expected)} distinct Maven versions")
    # Check every response, including packages with no matches. Identify affected scopes safely.
    hits = findings([i for i in items if i.ecosystem == "Maven"])
    if run.returncode == 1 or any(row.get("vulnerabilities") for r in data["results"] for row in r["packages"]):
        require(hits, "OSV-Scanner findings require manual review")
    return hits


def github_json(endpoint):
    projects = set(REVIEWED) | {"Mbed-TLS/mbedtls-docs"}
    group, repo, path = endpoint.split("/", 2)
    project = f"{group}/{repo}"
    require(project in projects and path in {
        "commits/HEAD", "tags?per_page=10", "releases/latest", "releases?per_page=100",
        "security-advisories?per_page=100", "commits?path=security-advisories&per_page=1",
    }, "Unexpected GitHub API request")
    access = os.environ.get("AIRQ_FEED_ACCESS")
    if not access:
        # Local runs need no credentials. Only anonymous requests can reach curl.
        try:
            return json.loads(subprocess.check_output(CURL + ["https://api.github.com/repos/" + endpoint],
                                                      timeout=330))
        except subprocess.SubprocessError:
            raise AuditError(f"Could not retrieve public data for {project}") from None
    require(os.environ.get("GITHUB_REF") == "refs/heads/main" and
            os.environ.get("GITHUB_EVENT_NAME") in {"push", "schedule", "workflow_dispatch"},
            "Only a trusted main-branch feed job can use GitHub access")
    # The token stays in memory in a separate step. Fixed TLS origin, no subprocess or redirect.
    conn = http.client.HTTPSConnection("api.github.com", timeout=30)
    try:
        conn.request("GET", "/repos/" + endpoint, headers={
            "Authorization": "Bearer " + access, "User-Agent": "AirQ-public-advisories",
            "Accept": "application/vnd.github+json",
        })
        response = conn.getresponse()
        require(response.status == 200, f"GitHub returned HTTP {response.status} for {project}")
        data = response.read(8_000_001)
        require(len(data) <= 8_000_000, "Oversized GitHub response")
        return json.loads(data)
    finally:
        conn.close()


# Review fingerprints cover publication or revision of a GitHub advisory, independent of OSV
# indexing. A changed feed blocks the check until a maintainer has assessed the affected versions.
EMPTY_FEED = hashlib.sha256(b"").hexdigest()
REVIEWED = {
    "Google-Health-API/golden-gate": EMPTY_FEED,
    "Google-Health-API/bitgatt": EMPTY_FEED,
    "Mbed-TLS/mbedtls": EMPTY_FEED,
    "google/osv-scanner": EMPTY_FEED,
    "JetBrains/kotlin": EMPTY_FEED,
    "gradle/gradle": "54360431714ed828137652a15d11aa7e7bc8d4ea220aa71581902647405c5fe9",
}
TLS_BULLETINS = "604e80b067a70e448c9ee046d673772df2b162ea"


def feed_hash(rows):
    require(isinstance(rows, list) and len(rows) < 100, "Incomplete upstream advisory feed")
    entries = set()
    for item in rows:
        require(isinstance(item, dict) and re.fullmatch(r"GHSA-[a-z0-9-]{14}", item.get("ghsa_id", ""))
                and re.fullmatch(r"[\d:T-]{19}Z", item.get("updated_at", "")), "Invalid upstream advisory")
        entries.add(f"{item['ghsa_id']} {item['updated_at']}")
    require(len(rows) == len(entries), "Duplicate advisory in upstream response")
    return hashlib.sha256("\n".join(sorted(entries)).encode()).hexdigest()


def advisory_changes(reviewed):
    changes = []
    for project, expected in reviewed.items():
        rows = github_json(project + "/security-advisories?per_page=100")
        if feed_hash(rows) != expected:
            changes.append(f"Review updated advisories at https://github.com/{project}/security/advisories")
    return changes


def upstream():
    changes = advisory_changes(REVIEWED)
    tls = github_json("Mbed-TLS/mbedtls-docs/commits?path=security-advisories&per_page=1")
    require(len(tls) == 1 and re.fullmatch(SHA, tls[0]["sha"]), "Unable to read the TLS bulletin history")
    if tls[0]["sha"] != TLS_BULLETINS:
        changes.append("Review Mbed TLS bulletins at https://mbed-tls.readthedocs.io/en/latest/security-advisories/")
    print(f"Checked {len(REVIEWED)} upstream advisory feeds and the Mbed TLS bulletin history")
    changes.extend(versions())
    return changes


def monthly():
    print("Lifecycle review. Also check the Android SDK, build tools, NDK, AGP, CMake, JDK and runner image.")
    for name, pin in (("gradle/gradle", GRADLE), ("JetBrains/kotlin", KOTLIN),
                      ("google/osv-scanner", OSV_VERSION)):
        tag = github_json(name + "/releases/latest")["tag_name"]
        require(re.fullmatch(r"v?\d+\.\d+\.\d+", tag), "Unrecognised stable release")
        if tag.removeprefix("v") != pin:
            print(f"::warning::Review {name} {tag}, current pin {pin}")
        else:
            print(f"{name} matches the latest stable release {tag}")
    print("Check maintainer support policies in docs/SECURITY-CHECKS.md. Latest alone does not establish support.")


def versions():
    notices = []
    # Stay within the selected TLS branch, flag new releases for human review.
    releases = github_json("Mbed-TLS/mbedtls/releases?per_page=100")
    patches = {r["tag_name"].removeprefix("mbedtls-") for r in releases
               if not r["prerelease"] and not r["draft"] and
               re.fullmatch(r"mbedtls-3\.6\.\d+", r["tag_name"])}
    require(patches, "Unable to verify latest supported Mbed TLS 3.6 release")
    newest = max(patches, key=lambda v: tuple(map(int, v.split("."))))
    if newest != TLS:
        notices.append(f"Mbed TLS review needed, pinned {TLS}, current 3.6 line {newest}")
    for repo, endpoint in (("golden-gate", "commits/HEAD"), ("bitgatt", "tags?per_page=10")):
        data = github_json("Google-Health-API/" + repo + "/" + endpoint)
        if repo == "golden-gate":
            commit = data["sha"]
        else:
            stable = [r for r in data if re.fullmatch(r"v\d+\.\d+\.\d+", r["name"])]
            require(stable, "BitGatt release lookup failed")
            commit = stable[0]["commit"]["sha"]
        require(re.fullmatch(SHA, commit), "Invalid upstream revision")
        if commit not in (ROOT / "security/sources.lock").read_text():
            print(f"::warning::Review newer {repo} source. No versions were changed automatically.")
    return notices


def run(args, cache):
    primary = (ROOT / "android").exists()
    require(primary or (args.preview and not args.release),
            "Android project missing. Use a separate preview checkout for monitoring only.")
    app = ROOT if primary else args.preview
    items = android(app, args.registries or args.monthly or args.release)
    items.extend(native(ROOT / "security/sources.lock"))
    items.extend(actions(ROOT / ".github/workflows"))
    print("Android input:", "checked-out project" if primary else "preview branch, metadata only")
    items.extend(tooling(cache))
    print("Components by scope:", dict(sorted(Counter(p.scope for p in items).items())))
    print("Metadata checks do not prove hardware behavior or complete advisory coverage.")
    state = support(TLS_END, dt.datetime.now(dt.timezone.utc).date())
    print(f"Mbed TLS {TLS} support ends {TLS_END}, state {state}")
    errors = []
    if state == "migrate":
        print("::warning::Mbed TLS support ends within 90 days. Review the LTS migration.")
    if state == "expired":
        errors.append("Mbed TLS support expired")
    scanner = cache / "osv-scanner"
    fetch(f"https://github.com/google/osv-scanner/releases/download/v{OSV_VERSION}/osv-scanner_linux_amd64",
          scanner, OSV_DIGEST)
    scanner.chmod(0o700)
    source_items = [p for p in items if p.ecosystem != "Maven"]
    errors.extend(findings(source_items))
    print(f"Checked {len(source_items)} source, Action and native queries")
    errors.extend(scan_maven(scanner, items, ROOT / "build/security"))
    if args.upstream or args.release or args.monthly:
        errors.extend(upstream())
    if args.monthly:
        monthly()
    for entry in sorted(set(errors)):
        print(f"::error::{entry}")
    if errors:
        return 1
    print("No matches returned for the audited inputs. See SECURITY.md for limits.")
    return 0


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--preview", type=Path, help="Separate directory with Android preview metadata")
    parser.add_argument("--cache", type=Path, help="Private build cache of verified public tools")
    parser.add_argument("--upstream", action="store_true", help="Also check upstream release status")
    parser.add_argument("--release", action="store_true", help="Require the current Android checkout")
    parser.add_argument("--monthly", action="store_true", help="Include the lifecycle review")
    parser.add_argument("--feeds-only", action="store_true", help="Isolated GitHub upstream job only")
    parser.add_argument("--registries", action="store_true", help="Compare official Android releases")
    args = parser.parse_args()
    try:
        if args.feeds_only:
            require(not (args.preview or args.cache or args.release or args.registries or args.upstream),
                    "Keep the GitHub feed job separate from the release and inventory scans")
            errors = upstream()
            if args.monthly:
                monthly()
            for error in errors:
                print(f"::error::{error}")
            return int(bool(errors))
        require("AIRQ_FEED_ACCESS" not in os.environ, "No access credentials in dependency scans")
        with tempfile.TemporaryDirectory(prefix="airq-security-") as tmp:
            cache = (args.cache or Path(tmp)).resolve()
            cache.mkdir(exist_ok=True, parents=True)
            return run(args, cache)
    except AuditError as e:
        print(f"::error::Security check incomplete. {e}")
    except (OSError, ValueError, IndexError, TypeError, KeyError, ET.ParseError,
            http.client.HTTPException, subprocess.SubprocessError) as e:
        print(f"::error::Security check incomplete ({type(e).__name__}). Check input files and service availability.")
    return 2


if __name__ == "__main__":
    sys.exit(main())
