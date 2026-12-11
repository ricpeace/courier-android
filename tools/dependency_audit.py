#!/usr/bin/env python3
"""Known vulnerabilities in Courier's dependencies.

    python3 tools/dependency_audit.py [--json FILE]

Runs OSV-Scanner on two files the build keeps up to date (tools/update_dependency_locks.sh):

  - app/gradle.lockfile: what ships in the release APK. These are "app" findings.
  - gradle/verification-metadata.xml: everything Gradle downloads. What is not also in the
    lockfile is "build tools": the Android Gradle plugin, Kotlin, lint, test libraries.

One rule decides the exit code:

    it fails on an app finding rated high or critical (CVSS 7.0 or more) that has a fix,
    unless tools/dependency_audit_ignore.toml accepts it.

Build-tool findings never fail it: they run only on the machine that builds, over Courier's
own code, and their fix usually comes with a new Android Gradle plugin or Kotlin rather than
a version Courier picks. Every finding with a fix that does not block is still named on every
run, so a fix waiting in a new plugin is seen and not only counted. Findings with no fix are
counted. Unscored counts as below high.

"Has a fix" is a `fixed` version in one of the finding's records for that same Maven package.

The ignore file is OSV-Scanner's own format ([[IgnoredVulns]]: id, effectiveUntil, reason).
Each entry needs a reason of a sentence or more and an expiry at most RENEW_DAYS ahead, and
must match a finding that would otherwise fail. An entry that matches nothing fails too, so an
accepted risk is removed once it is fixed; one past its date fails until it is read again.

OSV-Scanner is a pinned release binary checked against its sha256 before it runs, kept in
~/.cache/courier/. Needs the network (the download, once, and the OSV database). Exit 0 when
nothing blocks; 1 when something blocks or the ignore file is wrong; 2 when the scan could not
run. Run it before installing on a phone; .github/workflows/dependency-audit.yml also runs it
weekly. Its rules are tested in tools/test_dependency_audit.py.
"""
import argparse
import datetime
import hashlib
import json
import os
import platform
import subprocess
import sys
import tempfile
import tomllib
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LOCKFILE = ROOT / "app" / "gradle.lockfile"
METADATA = ROOT / "gradle" / "verification-metadata.xml"
IGNORE_FILE = ROOT / "tools" / "dependency_audit_ignore.toml"

# To update: pick the release at github.com/google/osv-scanner/releases, and copy the two
# lines for these files from its osv-scanner_SHA256SUMS.
SCANNER_VERSION = "2.7.1"
SCANNER_SHA256 = {
    ("Darwin", "arm64"): ("osv-scanner_darwin_arm64",
                          "b22c02877a811c8f78956e8643efa554932b7378f590d13f8e97d4e9448a29f3"),
    ("Linux", "x86_64"): ("osv-scanner_linux_amd64",
                          "fb7dab19a8bd9bbe5c3189f09d4b7ee1820c9553a23bac202648a56efd2f6ee8"),
}

HIGH = 7.0          # CVSS: 7.0-8.9 high, 9.0 and above critical
RENEW_DAYS = 183    # an accepted finding is read again at least twice a year


def scanner() -> Path:
    """The pinned OSV-Scanner binary, downloaded once and checked every run."""
    key = (platform.system(), platform.machine())
    if key not in SCANNER_SHA256:
        print(f"  ❌  no pinned OSV-Scanner for {key}; add its line from osv-scanner_SHA256SUMS")
        sys.exit(2)
    name, digest = SCANNER_SHA256[key]
    cache = Path(os.environ.get("XDG_CACHE_HOME", Path.home() / ".cache")) / "courier" / f"osv-scanner-{SCANNER_VERSION}"
    binary = cache / name
    if not binary.exists():
        url = f"https://github.com/google/osv-scanner/releases/download/v{SCANNER_VERSION}/{name}"
        cache.mkdir(parents=True, exist_ok=True)
        try:
            with urllib.request.urlopen(url, timeout=120) as r:
                data = r.read()
        except OSError as e:
            print(f"  ❌  could not download {url}: {e}")
            sys.exit(2)
        if hashlib.sha256(data).hexdigest() != digest:
            print(f"  ❌  {url} does not match its pinned sha256; not running it")
            sys.exit(2)
        part = binary.with_suffix(".part")
        part.write_bytes(data)
        part.chmod(0o755)
        part.rename(binary)
    if hashlib.sha256(binary.read_bytes()).hexdigest() != digest:
        print(f"  ❌  {binary} has changed since it was checked; delete it to download again")
        sys.exit(2)
    return binary


def load_ignores(today: datetime.date) -> list[dict]:
    """The accepted findings, refused unless every entry is complete."""
    config = tomllib.loads(IGNORE_FILE.read_text())
    other = set(config) - {"IgnoredVulns"}
    if other:
        # PackageOverrides would hide every finding in a package, now and future.
        print(f"  ❌  {IGNORE_FILE.name} may hold only [[IgnoredVulns]], not {sorted(other)}")
        sys.exit(1)
    entries = config.get("IgnoredVulns", [])
    for e in entries:
        until = e.get("effectiveUntil")
        if (set(e) - {"id", "effectiveUntil", "reason"} or not isinstance(e.get("id"), str)
                or len(str(e.get("reason", "")).strip()) < 40 or not isinstance(until, datetime.date)
                or until > today + datetime.timedelta(days=RENEW_DAYS)):
            print(f"  ❌  {IGNORE_FILE.name} entry {e!r} needs id, a reason of a sentence or more, "
                  f"and effectiveUntil, a date at most {RENEW_DAYS} days ahead")
            sys.exit(1)
    return entries


def scan(binary: Path) -> dict:
    """OSV-Scanner's JSON report on both files, every finding, nothing ignored."""
    with tempfile.TemporaryDirectory() as empty:
        # An empty config, so a stray osv-scanner.toml cannot hide anything; the ignore
        # file is applied by this script, where each acceptance can be checked and named.
        config = Path(empty) / "none.toml"
        config.write_text("")
        done = subprocess.run([str(binary), "scan", "source", "--config", str(config),
                               "-L", str(LOCKFILE), "-L", str(METADATA), "--format", "json"],
                              capture_output=True, text=True, cwd=ROOT)
    # 0: nothing found; 1: findings. Anything else is a failure to scan.
    if done.returncode not in (0, 1):
        print(f"  ❌  OSV-Scanner exited {done.returncode}:")
        print("     " + done.stderr[-1500:].replace("\n", "\n     "))
        sys.exit(2)
    try:
        return json.loads(done.stdout)
    except json.JSONDecodeError:
        print("  ❌  OSV-Scanner gave no JSON report:")
        print("     " + done.stderr[-1500:].replace("\n", "\n     "))
        sys.exit(2)


def findings(report: dict) -> list[dict]:
    """One row per finding (a group of records on one package version), with where it is.

    A library in the lockfile is also in the verification metadata, so it is reported by
    both; it is counted once, as "app".
    """
    rows: dict[tuple, dict] = {}
    for result in report.get("results", []):
        where = "app" if Path(result["source"]["path"]).name == LOCKFILE.name else "build tools"
        for pkg in result.get("packages", []):
            p = pkg["package"]
            records = {v["id"]: v for v in pkg.get("vulnerabilities", [])}
            for group in pkg.get("groups", []):
                fixes = sorted({ev["fixed"]
                                for vid in group["ids"] if vid in records
                                for aff in records[vid].get("affected", [])
                                if aff.get("package", {}).get("ecosystem") == p["ecosystem"]
                                and aff.get("package", {}).get("name") == p["name"]
                                for rng in aff.get("ranges", [])
                                for ev in rng.get("events", []) if "fixed" in ev})
                key = (p["name"], p["version"], group["ids"][0])
                score = group.get("max_severity") or ""
                row = {
                    "package": p["name"], "version": p["version"], "where": where,
                    "id": group["ids"][0], "ids": set(group["ids"]) | set(group.get("aliases", [])),
                    "score": float(score) if score else None, "fixes": fixes,
                    "summary": next((records[i].get("summary", "") for i in group["ids"] if i in records), ""),
                }
                if key not in rows or where == "app":
                    rows[key] = row
    return list(rows.values())


def blocks(row: dict) -> bool:
    return row["where"] == "app" and row["score"] is not None and row["score"] >= HIGH and bool(row["fixes"])


def label(r: dict) -> str:
    score = f"CVSS {r['score']}" if r["score"] is not None else "no score"
    fix = f"fixed in {', '.join(r['fixes'])}" if r["fixes"] else "no fix"
    return f"{r['package']} {r['version']}: {r['id']} ({score}, {fix}) {r['summary']}".rstrip()


def judge(rows: list[dict], ignores: list[dict], today: datetime.date) -> int:
    app = [r for r in rows if r["where"] == "app"]
    print(f"  {len(rows)} findings: {len(app)} in the app, {len(rows) - len(app)} in build tools; "
          f"{sum(blocks(r) for r in rows)} high or critical in the app with a fix")

    used, failed, accepted = set(), [], []
    for r in sorted((r for r in rows if blocks(r)), key=lambda r: (-r["score"], r["package"], r["id"])):
        match = next((i for i, e in enumerate(ignores) if e["id"] in r["ids"]), None)
        if match is not None and ignores[match]["effectiveUntil"] >= today:
            used.add(match)
            accepted.append(f"accepted until {ignores[match]['effectiveUntil']}: {label(r)} — {ignores[match]['reason']}")
        elif match is not None:
            used.add(match)
            failed.append(f"{label(r)} — its acceptance expired on {ignores[match]['effectiveUntil']}; read it again")
        else:
            failed.append(label(r))
    stale = [f"{IGNORE_FILE.name} entry {e['id']} matches no blocking finding; remove it"
             for i, e in enumerate(ignores) if i not in used]

    def named(where: str) -> list[str]:
        return [label(r) for r in sorted((r for r in rows if r["where"] == where and r["fixes"] and not blocks(r)),
                                         key=lambda r: (-(r["score"] or 0), r["package"], r["id"]))]
    waiting_app, waiting_build = named("app"), named("build tools")
    unfixed = sum(1 for r in rows if not r["fixes"])

    for line in accepted:
        print(f"  ⚠️   {line}")
    for line in failed + stale:
        print(f"  ❌  {line}")
    if waiting_app:
        print(f"\n  Not blocking, in the app: {len(waiting_app)} with a fix, unscored or below high")
        for line in waiting_app:
            print(f"     {line}")
    if waiting_build:
        print(f"\n  Not blocking, in build tools: {len(waiting_build)} with a fix")
        for line in waiting_build:
            print(f"     {line}")
    print(f"\n  {unfixed} with no fix yet (counted, not listed)")
    verdict = "❌  DEPENDENCY AUDIT FAILED" if failed or stale else "✅  DEPENDENCY AUDIT PASSED"
    print("")
    print(verdict)
    write_summary(verdict, failed + stale, accepted, waiting_app, waiting_build, unfixed)
    return 1 if failed or stale else 0


def write_summary(verdict, failed, accepted, waiting_app, waiting_build, unfixed) -> None:
    """The same lists on the run's summary page, when run in GitHub Actions."""
    path = os.environ.get("GITHUB_STEP_SUMMARY")
    if not path:
        return
    lines = ["## Dependency audit", "", verdict, ""]
    for heading, items in (("Blocking", failed), (f"Accepted ({IGNORE_FILE.name})", accepted),
                           ("Not blocking, in the app: a fix exists, but unscored or below high", waiting_app),
                           ("Not blocking, in build tools: a fix exists", waiting_build)):
        if items:
            lines += [f"**{heading}** ({len(items)})", ""] + [f"- {i}" for i in items] + [""]
    lines.append(f"{unfixed} with no fix yet.")
    with open(path, "a") as f:
        f.write("\n".join(lines) + "\n")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--json", type=Path, help="also save OSV-Scanner's full report here")
    args = parser.parse_args()
    today = datetime.date.today()
    ignores = load_ignores(today)
    binary = scanner()
    print(f"\n▶ OSV-Scanner {SCANNER_VERSION} on {LOCKFILE.relative_to(ROOT)} and {METADATA.relative_to(ROOT)}")
    report = scan(binary)
    if args.json:
        args.json.write_text(json.dumps(report, indent=1))
    return judge(findings(report), ignores, today)


if __name__ == "__main__":
    sys.exit(main())
