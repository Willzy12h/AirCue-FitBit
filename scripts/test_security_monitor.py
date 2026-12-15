"""Network-free regression tests for the AirQ supply-chain monitor."""
import datetime as dt
import json
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import security_monitor as sm


class MonitorTests(unittest.TestCase):
    def test_exact_dependency_match_stops_release(self):
        items = [sm.maven("example:core", "1.0", "android-release")]
        with mock.patch.object(sm, "post_osv", return_value=[{"vulns": [{"id": "CVE-2026-1234"}]}]):
            hits = sm.findings(items)
        self.assertEqual(hits, ["android-release example:core 1.0 CVE-2026-1234"])

    def test_empty_success_is_different_from_a_failed_audit(self):
        items = [sm.maven("example:core", "1.0", "android-release")]
        with mock.patch.object(sm, "post_osv", return_value=[{}]):
            self.assertEqual(sm.findings(items), [])
        for bad in ([], [None], [{"error": "unavailable"}], [{"vulns": [{}]}],
                    [{"next_page_token": "more"}], [{"unexpected": True}]):
            with self.subTest(bad=bad), mock.patch.object(sm, "post_osv", return_value=bad):
                with self.assertRaises(sm.AuditError):
                    sm.findings(items)

    def test_reject_metadata_outside_public_package_format(self):
        for value in ("odd\n::warning::", "data/hidden", "user@example.com", "", "1.0+"):
            with self.subTest(value=value), self.assertRaises(sm.AuditError):
                sm.maven("example:core", value, "tools")

    def test_clock_boundaries(self):
        end = dt.date(2027, 3, 28)
        self.assertEqual(sm.support(end, end - dt.timedelta(days=91)), "supported")
        self.assertEqual(sm.support(end, end - dt.timedelta(days=90)), "migrate")
        self.assertEqual(sm.support(end, end), "expired")

    def test_native_pin_drift_stops_before_lookup(self):
        with tempfile.TemporaryDirectory() as out:
            test = Path(out) / "sources.lock"
            test.write_text((sm.ROOT / "security/sources.lock").read_text().replace("3.6.8", "3.6.7"))
            with self.assertRaises(sm.AuditError):
                sm.native(test)

    def test_native_identity_and_scope(self):
        entries = sm.native(sm.ROOT / "security/sources.lock")
        commits = {x.name: x.request["commit"] for x in entries if "commit" in x.request}
        self.assertEqual(set(commits), {"golden-gate", "bitgatt", "mbedtls"})
        self.assertEqual(len(set(commits.values())), 3)
        self.assertTrue(all(x.scope == "native-candidate" for x in entries))
        self.assertIn("io.reactivex.rxjava3:rxjava", {x.name for x in entries})

    def test_no_release_graph_is_a_hard_failure(self):
        with tempfile.TemporaryDirectory() as directory, self.assertRaises(sm.AuditError):
            sm.android(Path(directory))

    def test_scanner_cannot_pass_an_empty_or_partial_bill(self):
        with self.assertRaises(sm.AuditError):
            sm.check_scanned({"results": []}, {("example:core","1.0")})

    def test_action_refs_are_immutable(self):
        with tempfile.TemporaryDirectory() as out:
            f = Path(out) / "example.yml"
            f.write_text("      - uses: actions/checkout@v7\n")
            with self.assertRaises(sm.AuditError):
                sm.actions(Path(out))

    def test_exclusion_is_narrow_and_enforced(self):
        omitted = sm.TOOLS["OMITTED"]
        raw = {("test:absent", "1"): {omitted}, ("test:used", "2"): {omitted, "elsewhere.jar"}}
        self.assertEqual([p.name for p in sm.included_tools(raw)], ["test:used"])
        check = (sm.ROOT / "scripts/check.sh").read_text()
        sm.verify_exclusion(check)
        for fragment in ("-x ", "test ! -e "):
            with self.subTest(fragment=fragment), self.assertRaises(sm.AuditError):
                sm.verify_exclusion(check.replace(fragment, ""))

    def test_network_error_cannot_be_a_clean_scan(self):
        with mock.patch.object(sm, "post_osv", side_effect=TimeoutError), self.assertRaises(TimeoutError):
            sm.findings([sm.maven("test:lib", "1.0", "android-release")])

    def test_release_may_not_use_preview_data(self):
        with tempfile.TemporaryDirectory() as temp, mock.patch.object(sm, "ROOT", Path(temp)):
            args = sm.argparse.Namespace(preview=Path(temp), release=True)
            with self.assertRaisesRegex(sm.AuditError, "Android project missing"):
                sm.run(args, Path(temp))

    def test_preview_data_must_be_verified_and_correctly_scoped(self):
        with tempfile.TemporaryDirectory() as out:
            root = Path(out)
            folder = root / "android"
            for name in ("app", "fixture", "gradle"):
                (folder / name).mkdir(parents=True)
            checksums = "".join(
                f'<component group="test" name="{lib}" version="1"><artifact>'
                f'<sha256 value="{"a" * 64}"/></artifact></component>' for lib in ("runtime", "fixture"))
            metadata = folder / "gradle/verification-metadata.xml"
            metadata.write_text(f"<root><verify-metadata>true</verify-metadata>{checksums}</root>")
            catalog = folder / "gradle/libs.versions.toml"
            catalog.write_text('[libraries]\ncore = { module = "test:runtime", version = "1" }')
            lock = folder / "app/gradle.lockfile"
            lock.write_text("test:runtime:1=releaseRuntimeClasspath,debugRuntimeClasspath\n")
            (folder / "fixture/gradle.lockfile").write_text("test:fixture:1=releaseRuntimeClasspath\n")
            (folder / "settings-gradle.lockfile").write_text("empty=classpath\n")
            entries = sm.android(root)
            self.assertEqual({p.name: p.scope for p in entries}, {
                "test:runtime": "android-release", "test:fixture": "android-build-or-metadata"})
            for incorrect in ("test:runtime:2=releaseRuntimeClasspath", "test:runtime:1=debugRuntimeClasspath"):
                lock.write_text(incorrect)
                with self.assertRaises(sm.AuditError):
                    sm.android(root)
            lock.write_text("test:runtime:1=releaseRuntimeClasspath")
            metadata.write_text(metadata.read_text().replace("sha256", "sha1"))
            with self.assertRaises(sm.AuditError):
                sm.android(root)
            metadata.rename(root / "previous.xml")
            metadata.symlink_to(root / "previous.xml")
            with self.assertRaisesRegex(sm.AuditError, "linked"):
                sm.android(root)

    def test_catalog_change_cannot_reuse_an_old_lock(self):
        data = {"libraries": {"core": {"module": "test:lib", "version": {"ref": "core"}}},
                "versions": {"core": "1.0"}}
        locked = {("test", "lib", "1.0")}
        sm.check_catalog(data, locked, locked)
        data["versions"]["core"] = "1.1"
        with self.assertRaises(sm.AuditError):
            sm.check_catalog(data, locked, locked)

    def test_dependency_scope_survives_deduplication(self):
        items = [sm.maven("test:lib", "1.0", scope) for scope in ("android-release", "tools")]
        bom = sm.bill(items)
        self.assertEqual(len(bom["components"]), 1)
        row = bom["components"][0]
        self.assertEqual(row["purl"], "pkg:maven/test/lib@1.0")
        self.assertEqual({p["value"] for p in row["properties"]}, {"android-release", "tools"})
        self.assertNotIn(str(sm.ROOT), json.dumps(bom))

    def test_changed_advisory_feed_needs_review(self):
        row = {"ghsa_id": "GHSA-1234-1234-1234", "updated_at": "2026-12-01T01:02:03Z"}
        revised = dict(row, updated_at="2026-12-02T01:02:03Z")
        self.assertNotEqual(sm.feed_hash([row]), sm.feed_hash([revised]))
        with mock.patch.object(sm, "github_json", return_value=[row]):
            self.assertTrue(sm.advisory_changes({"project/repo": sm.feed_hash([])}))
        with mock.patch.object(sm, "github_json", return_value=[]):
            self.assertFalse(sm.advisory_changes({"project/repo": sm.feed_hash([])}))
        for invalid in ({"message": "unavailable"}, [row] * 100, [{"ghsa_id": "invalid"}]):
            with self.assertRaises(sm.AuditError):
                sm.feed_hash(invalid)

    def test_real_pins_have_a_version_and_a_commit(self):
        pins = sm.actions(sm.ROOT / ".github/workflows")
        self.assertTrue(any(p.name == "github/codeql-action" for p in pins))
        self.assertEqual({p.name for p in pins if p.ecosystem == "git"},
                         {p.name for p in pins if p.ecosystem == "GitHub Actions"})

    def test_changed_returned_version_fails_coverage(self):
        data = {"results": [{"packages": [{"package": {
            "ecosystem": "Maven", "name": "example:core", "version": "1.1"}}]}]}
        with self.assertRaises(sm.AuditError):
            sm.check_scanned(data, {("example:core", "1.0")})

    def test_sarif_fails_for_high_critical_or_missing_results(self):
        import check_sarif as sarif
        def report(severity, findings):
            rule = {"id": "x", "properties": {"security-severity": severity}}
            return {"runs": [{"tool": {"driver": {"rules": [rule]}}, "results": findings}]}
        self.assertEqual(sarif.blockers(report("8.1", [])), 0)
        self.assertEqual(sarif.blockers(report("6.9", [{"ruleId": "x"}])), 0)
        self.assertEqual(sarif.blockers(report("7.0", [{"ruleId": "x"}])), 1)
        self.assertEqual(sarif.blockers(report("9.9", [{"ruleId": "x"}])), 1)
        self.assertEqual(sarif.blockers(report("3.9", [{"ruleId": "x", "level": "error"}])), 1)
        for broken in ({"runs": []}, {"runs": [{}]}, report("bad", [{"ruleId": "x"}]),
                       report("5", [{"ruleId": "missing"}])):
            with self.subTest(broken=broken), self.assertRaises(ValueError):
                sarif.blockers(broken)

    def test_source_roots_are_exact(self):
        suffix = "com/example/one/1/one-1.jar"
        for base in ("https://repo.maven.apache.org/maven2/", "https://dl.google.com/dl/android/maven2/"):
            self.assertEqual(sm.maven_path(base + suffix), suffix)
            for bad in (base.replace(".", "-"), base.replace("https:", "http:"),
                        base.replace(".org/", ".org.example/").replace(".com/", ".com.example/"),
                        base + "../", base + "/", base + "?"):
                with self.assertRaises(sm.AuditError):
                    sm.maven_path(bad + suffix)

    def test_analysis_is_jvm_only_and_separate_from_the_build(self):
        self.assertEqual(set(sm.ANALYSIS_JARS), {"kotlin-compiler.jar", "kotlin-stdlib.jar",
                         "kotlinx-coroutines-core-jvm.jar", "annotations-13.0.jar"})
        build = (sm.ROOT / "scripts/check.sh").read_text()
        self.assertNotIn(sm.ANALYSIS_KOTLIN, build)
        self.assertIn(sm.KOTLIN, build)

    def test_unverified_analysis_archive_never_executes(self):
        import codeql_kotlin
        with tempfile.TemporaryDirectory() as out, mock.patch.object(codeql_kotlin.subprocess, "run") as java:
            tampered = Path(out) / "compiler.zip"
            tampered.write_bytes(b"synthetic")
            with self.assertRaises(sm.AuditError):
                codeql_kotlin.compile_for_analysis(Path(out), tampered)
            java.assert_not_called()

    def test_feed_credential_is_only_valid_for_main_and_fixed_github_origins(self):
        import os
        context = {"GITHUB_EVENT_NAME": "schedule", "GITHUB_REF": "refs/heads/main",
                   "AIRQ_FEED_ACCESS": "synthetic-test"}
        with mock.patch.dict(os.environ, context, clear=True), mock.patch.object(
                sm.http.client, "HTTPSConnection") as client, mock.patch.object(sm.subprocess, "check_output") as command:
            conn = client.return_value
            resp = conn.getresponse.return_value
            resp.status = 200
            resp.read.return_value = b"[]"
            path = "gradle/gradle/security-advisories?per_page=100"
            self.assertEqual(sm.github_json(path), [])
            client.assert_called_once_with("api.github.com", timeout=30)
            self.assertEqual(conn.request.call_args.args, ("GET", "/repos/" + path))
            self.assertEqual(conn.request.call_args.kwargs["headers"]["Authorization"], "Bearer synthetic-test")
            conn.close.assert_called_once()
            command.assert_not_called()
            for bad in ("https://example.com", "outside/repository/commits/HEAD", "gradle/gradle/../private"):
                with self.assertRaises(sm.AuditError):
                    sm.github_json(bad)
            for field, value in (("GITHUB_EVENT_NAME", "pull_request"), ("GITHUB_REF", "refs/heads/other")):
                with mock.patch.dict(os.environ, {field: value}), self.assertRaises(sm.AuditError):
                    sm.github_json(path)
            self.assertEqual(conn.request.call_count, 1)

    def test_feed_failure_reports_only_the_project_and_status(self):
        import os
        with mock.patch.dict(os.environ, {"GITHUB_EVENT_NAME": "push", "GITHUB_REF": "refs/heads/main",
                                         "AIRQ_FEED_ACCESS": "synthetic-test"}, clear=True), \
                mock.patch.object(sm.http.client, "HTTPSConnection") as client:
            response = client.return_value.getresponse.return_value
            for code in (301, 403, 429, 502):
                response.status = code
                with self.assertRaises(sm.AuditError) as failure:
                    sm.github_json("gradle/gradle/releases/latest")
                self.assertIn("gradle/gradle", str(failure.exception))
                self.assertIn(str(code), str(failure.exception))
                self.assertNotIn("synthetic-test", str(failure.exception))
            response.read.assert_not_called()

    def test_direct_android_metadata_ignores_prereleases_and_checks_identity(self):
        data = b"<metadata><groupId>androidx.core</groupId><artifactId>core-ktx</artifactId>" \
               b"<versioning><versions><version>1.9.0</version><version>1.10.0</version>" \
               b"<version>1.11.0-beta01</version></versions></versioning></metadata>"
        self.assertEqual(sm.stable_android(data, "androidx.core", "core-ktx"), "1.10.0")
        for bad in (data.replace(b"androidx.core", b"other"), data.replace(b"core-ktx", b"wrong"),
                    b"<metadata/>", b"<!DOCTYPE metadata>" + data):
            with self.assertRaises(sm.AuditError):
                sm.stable_android(bad, "androidx.core", "core-ktx")

    def test_registry_origins_are_fixed_and_new_sources_need_review(self):
        self.assertTrue(sm.registry_url("androidx.core", "core-ktx").startswith("https://dl.google.com/"))
        self.assertTrue(sm.registry_url("org.jetbrains.kotlin.plugin.compose",
                        "org.jetbrains.kotlin.plugin.compose.gradle.plugin").startswith("https://plugins.gradle.org/"))
        for bad in (("example.org", "unlisted"), ("androidx.core", "../../unknown"), ("androidx..test", "app")):
            with self.assertRaises(sm.AuditError):
                sm.registry_url(*bad)

    def test_partial_feed_mode_cannot_replace_release_or_leak_to_scanner(self):
        import os
        for args in (["--feeds-only", "--release"], ["--feeds-only", "--preview", "other"]):
            with mock.patch.object(sm.sys, "argv", ["monitor", *args]), \
                    mock.patch.object(sm, "upstream") as feeds, mock.patch("builtins.print"):
                self.assertEqual(sm.main(), 2)
                feeds.assert_not_called()
        with mock.patch.dict(os.environ, {"AIRQ_FEED_ACCESS": "synthetic-test"}), \
                mock.patch.object(sm.sys, "argv", ["monitor"]), mock.patch.object(sm, "run") as scanner, \
                mock.patch("builtins.print"):
            self.assertEqual(sm.main(), 2)
            scanner.assert_not_called()

    def test_trusted_feed_job_uses_only_approved_public_reads(self):
        import os
        context = {"GITHUB_EVENT_NAME": "workflow_dispatch", "GITHUB_REF": "refs/heads/main",
                   "AIRQ_FEED_ACCESS": "synthetic-test"}
        pins = {x.name: x.version for x in sm.native(sm.ROOT / "security/sources.lock") if x.ecosystem == "git"}
        with mock.patch.dict(os.environ, context, clear=True), \
                mock.patch.object(sm.sys, "argv", ["monitor", "--feeds-only", "--monthly"]), \
                mock.patch.object(sm, "REVIEWED", dict.fromkeys(sm.REVIEWED, sm.EMPTY_FEED)), \
                mock.patch.object(sm.http.client, "HTTPSConnection") as client, \
                mock.patch.object(sm.subprocess, "check_output") as command, mock.patch("builtins.print"):
            response = client.return_value.getresponse.return_value
            response.status = 200
            data = [[] for _ in sm.REVIEWED] + [
                [{"sha": sm.TLS_BULLETINS}],
                [{"tag_name": "mbedtls-" + sm.TLS, "draft": False, "prerelease": False}],
                {"sha": pins["golden-gate"]},
                [{"name": "v0.9.13", "commit": {"sha": pins["bitgatt"]}}],
                *({"tag_name": "v" + v} for v in (sm.GRADLE, sm.KOTLIN, sm.OSV_VERSION)),
            ]
            response.read.side_effect = [json.dumps(row).encode() for row in data]
            self.assertEqual(sm.main(), 0)
            self.assertEqual(client.call_count, len(data))
            self.assertEqual(client.return_value.close.call_count, len(data))
            command.assert_not_called()


if __name__ == "__main__":
    unittest.main()
