"""Every GitHub Actions workflow pins its actions to a full commit SHA, with the version in a
comment: python3 -m unittest tools/test_workflows.py

A tag (@v7) or a branch (@main) can be moved to other code after it is reviewed; a commit SHA
cannot. Local actions (./path) and Docker images pinned by digest are allowed.
"""
import re
import unittest
from pathlib import Path

WORKFLOWS = Path(__file__).resolve().parents[1] / ".github" / "workflows"
USES = re.compile(r"^\s*(?:-\s*)?uses:\s*(\S+)(.*)$")
PINNED = re.compile(r"^[\w.-]+/[\w./-]+@[0-9a-f]{40}$")


def unpinned(text: str) -> list[str]:
    bad = []
    for line in text.splitlines():
        m = USES.match(line)
        if not m:
            continue
        ref, rest = m.group(1).strip("'\""), m.group(2)
        if ref.startswith("./") or re.match(r"^docker://.+@sha256:[0-9a-f]{64}$", ref):
            continue
        if not PINNED.match(ref) or not re.search(r"#\s*v?\d", rest):
            bad.append(line.strip())
    return bad


class WorkflowsPinned(unittest.TestCase):
    def test_there_are_workflows(self):
        self.assertTrue(list(WORKFLOWS.glob("*.y*ml")))

    def test_every_action_is_pinned_to_a_commit_with_its_version(self):
        for path in WORKFLOWS.glob("*.y*ml"):
            with self.subTest(workflow=path.name):
                self.assertEqual(unpinned(path.read_text()), [])

    def test_the_rule_refuses_tags_branches_and_bare_shas(self):
        sha = "3d3c42e5aac5ba805825da76410c181273ba90b1"
        for line in ("- uses: actions/checkout@v7", "  uses: actions/checkout@main",
                     f"- uses: actions/checkout@{sha}", f"- uses: actions/checkout@{sha[:12]} # v7.0.1"):
            with self.subTest(line=line):
                self.assertEqual(unpinned(line), [line.strip()])
        self.assertEqual(unpinned(f"- uses: actions/checkout@{sha} # v7.0.1\n- uses: ./local"), [])


if __name__ == "__main__":
    unittest.main()
