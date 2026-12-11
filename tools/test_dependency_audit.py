"""Tests for tools/dependency_audit.py's rules, offline: python3 -m unittest tools/test_dependency_audit.py"""
import contextlib
import datetime
import io
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import dependency_audit as audit  # noqa: E402

TODAY = datetime.date(2026, 12, 11)


def record(vid, name, fixed=None, other_name=None):
    affected = [{"package": {"ecosystem": "Maven", "name": name},
                 "ranges": [{"events": [{"introduced": "0"}] + ([{"fixed": fixed}] if fixed else [])}]}]
    if other_name:  # a fix published for a different package in the same record
        affected.append({"package": {"ecosystem": "Maven", "name": other_name},
                         "ranges": [{"events": [{"introduced": "0"}, {"fixed": "9.9"}]}]})
    return {"id": vid, "summary": f"{vid} summary", "affected": affected}


def package(name, version, vid, score, fixed=None, other_name=None):
    return {"package": {"name": name, "version": version, "ecosystem": "Maven"},
            "vulnerabilities": [record(vid, name, fixed, other_name)],
            "groups": [{"ids": [vid], "aliases": [vid, f"CVE-{vid}"], "max_severity": score}]}


def report(app=(), build=()):
    return {"results": [
        {"source": {"path": str(audit.LOCKFILE)}, "packages": list(app)},
        {"source": {"path": str(audit.METADATA)}, "packages": list(build)},
    ]}


def run_judge(rows, ignores):
    with contextlib.redirect_stdout(io.StringIO()) as out:
        code = audit.judge(rows, ignores, TODAY)
    return code, out.getvalue()


class Findings(unittest.TestCase):
    def test_a_library_in_both_files_is_counted_once_as_app(self):
        p = package("g:lib", "1.0", "GHSA-1", "8.0", fixed="1.1")
        both = report(app=[p], build=[p])
        for results in (both["results"], both["results"][::-1]):
            rows = audit.findings({"results": results})
            self.assertEqual([r["where"] for r in rows], ["app"])

    def test_only_build_tools_is_build_tools(self):
        rows = audit.findings(report(build=[package("g:tool", "1.0", "GHSA-2", "9.0", fixed="1.1")]))
        self.assertEqual(rows[0]["where"], "build tools")
        self.assertFalse(audit.blocks(rows[0]))

    def test_a_fix_for_another_package_is_not_a_fix(self):
        rows = audit.findings(report(app=[package("g:lib", "1.0", "GHSA-3", "8.0", other_name="g:other")]))
        self.assertEqual(rows[0]["fixes"], [])
        self.assertFalse(audit.blocks(rows[0]))


class Judge(unittest.TestCase):
    def rows(self, score="8.2", fixed="2.0"):
        return audit.findings(report(app=[package("g:lib", "1.0", "GHSA-4", score, fixed=fixed)]))

    def ignore(self, until=TODAY + datetime.timedelta(days=30), vid="CVE-GHSA-4"):
        return [{"id": vid, "effectiveUntil": until, "reason": "x" * 40}]

    def test_high_with_a_fix_in_the_app_fails(self):
        self.assertEqual(run_judge(self.rows(), [])[0], 1)

    def test_below_high_or_unscored_or_no_fix_passes_but_is_named(self):
        for rows in (self.rows(score="6.9"), self.rows(score=""), self.rows(fixed=None)):
            code, out = run_judge(rows, [])
            self.assertEqual(code, 0)
        self.assertIn("GHSA-4", run_judge(self.rows(score="6.9"), [])[1])

    def test_an_accepted_finding_passes_and_is_named_by_an_alias(self):
        code, out = run_judge(self.rows(), self.ignore())
        self.assertEqual(code, 0)
        self.assertIn("accepted until", out)

    def test_an_expired_acceptance_fails(self):
        code, out = run_judge(self.rows(), self.ignore(until=TODAY - datetime.timedelta(days=1)))
        self.assertEqual(code, 1)
        self.assertIn("expired", out)

    def test_an_entry_that_matches_nothing_fails(self):
        code, out = run_judge(self.rows(score="5.0"), self.ignore())
        self.assertEqual(code, 1)
        self.assertIn("remove it", out)


class IgnoreFile(unittest.TestCase):
    def load(self, text):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "ignore.toml"
            path.write_text(text)
            saved, audit.IGNORE_FILE = audit.IGNORE_FILE, path
            try:
                with contextlib.redirect_stdout(io.StringIO()):
                    return audit.load_ignores(TODAY)
            finally:
                audit.IGNORE_FILE = saved

    def entry(self, until="2027-01-31", reason="r" * 40):
        return f'[[IgnoredVulns]]\nid = "GHSA-5"\neffectiveUntil = {until}\nreason = "{reason}"\n'

    def test_a_complete_entry_loads(self):
        self.assertEqual(len(self.load(self.entry())), 1)

    def test_the_real_file_loads(self):
        with contextlib.redirect_stdout(io.StringIO()):
            audit.load_ignores(TODAY)

    def test_refused(self):
        for text in (self.entry(reason="too short"),
                     self.entry(until="2027-12-31"),   # more than six months ahead
                     '[[IgnoredVulns]]\nid = "GHSA-5"\nreason = "' + "r" * 40 + '"\n',
                     '[[PackageOverrides]]\nname = "g:lib"\nignore = true\n'):
            with self.subTest(text=text), self.assertRaises(SystemExit):
                self.load(text)


if __name__ == "__main__":
    unittest.main()
