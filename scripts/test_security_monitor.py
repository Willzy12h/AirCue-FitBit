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


if __name__ == "__main__":
    unittest.main()
