"""The small checks, each on a small tree or repository with the faults they know."""

import os
import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parent.parent.parent
sys.path.insert(0, str(ROOT / "scripts"))
import check_docs  # noqa: E402
import check_pr  # noqa: E402
import gates  # noqa: E402
import git_cmd  # noqa: E402
import ready  # noqa: E402

GOOD = {
    "b.md": "# One\n",
    "a.md": "# Top\n[a](#top) [b](b.md#one) [w](https://x.y) `[c](gone.md)`\n"
    "[fleet](.claude/agents/CLAUDE.md#gone)\n",
}


class Documents(unittest.TestCase):
    def problems(self, **changes):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp).resolve()
            for name, text in {**GOOD, **changes}.items():
                (root / name).parent.mkdir(parents=True, exist_ok=True)
                (root / name).write_text(text, encoding="utf-8")
            return check_docs.broken_links(root, root / "a.md")

    def test_a_sound_document_has_no_problem(self):
        self.assertEqual(self.problems(), [])

    def test_each_fault_is_named(self):
        for fault, said in {
            "[x](gone.md)": "a.md: no such file: gone.md",
            '[x](gone.md "A title")': "a.md: no such file: gone.md",
            "![x](gone.png)": "a.md: no such file: gone.png",
            "[x](#gone)": "a.md: no such heading: #gone",
            "[x](b.md#gone)": "a.md: no such heading: b.md#gone",
        }.items():
            with self.subTest(fault):
                self.assertEqual(self.problems(**{"a.md": fault}), [said])

    def test_a_link_into_the_fleet_counts_once_the_fleet_is_there(self):
        there = {".claude/agents/CLAUDE.md": "# F\n"}
        self.assertIn("no such heading", "".join(self.problems(**there)))


def git(*args):
    return git_cmd.out("-c", "user.name=t", "-c", "user.email=t@t", *args)


def commit(name):
    Path(name).parent.mkdir(exist_ok=True)
    with open(name, "a", encoding="utf-8") as file:
        file.write("x\n")
    git("add", name)
    git("commit", "-qm", name)
    return git("rev-parse", "HEAD")


class PullRequest(unittest.TestCase):
    """One history: a branch that was reviewed, noted, given main again, and then fixed."""

    @classmethod
    def setUpClass(cls):
        tmp = tempfile.TemporaryDirectory()
        cls.addClassCleanup(tmp.cleanup)
        cls.addClassCleanup(os.chdir, os.getcwd())
        os.chdir(tmp.name)
        git("init", "-qb", "main")
        commit("start.py")
        git("switch", "-qc", "work")
        cls.read = commit("mine.py")
        cls.noted = commit("notes.md")
        git("switch", "-q", "main")
        commit("theirs.py")
        git("switch", "-q", "work")
        git("merge", "-q", "--no-edit", "main")
        cls.merged = git("rev-parse", "HEAD")
        cls.fixed = commit("mine.py")
        git("switch", "-qc", "pointer", cls.read)
        git("update-index", "--add", "--cacheinfo", f"160000,{cls.read},.claude/agents")
        git("commit", "-qm", "the fleet's pointer")
        git("switch", "-qc", "back", cls.read)
        commit("other.py")
        cls.both = commit("mine.py")
        git("rm", "-q", "other.py")
        git("commit", "-qm", "set back")
        git("switch", "-qc", "product", "main")
        commit("api/x.py")
        git("switch", "-q", "main")
        git("merge", "-q", "product")
        git("switch", "-qc", "gate")
        commit("scripts/check.py")
        git("switch", "-qc", "accent", "main")
        commit("api/müller.json")
        git("switch", "-qc", "moved", "main")
        git("mv", "api/x.py", "x.py")
        git("commit", "-qm", "moved")
        git("switch", "-qc", "paper", "pointer")
        git("rm", "-q", "mine.py")
        commit("notes.md")

    def why(self, text, head=None, heading="## Review"):
        after = f"## Next\nReviewed at `{self.fixed}`\n"
        body = f"# A review of things\r\n\n{heading}\n\n{text}\n\n{after}"
        return check_pr.problem(body, "main", head or self.merged)

    def test_a_review_counts_until_the_branchs_own_code_changes(self):
        text = f"Reviewed at `{self.read[:12]}`."
        self.assertIsNone(self.why(text, self.noted))
        self.assertIsNone(self.why(text, self.merged))
        self.assertIsNone(self.why(text, heading="## Review pass"))
        self.assertIn("mine.py", self.why(text, self.fixed))
        for said in (", folded at", " and folded at", ".\nFolded at", "**, folded at **"):
            with self.subTest(said):
                self.assertIsNone(self.why(f"{text[:-1]}{said} `{self.fixed}`.", self.fixed))

    def test_the_fleets_pointer_may_move_after_the_review(self):
        self.assertIsNone(self.why(f"Reviewed at `{self.read}`.", "pointer"))

    def test_a_fold_counts_in_the_opening_alone_and_a_file_set_back_is_seen(self):
        for said in (
            ". Not yet folded at", ". None of the findings is folded at", ", not folded at",
            ". One was not reproduced, four are folded at", ".\n\n### 1.\nFolded at",
        ):
            with self.subTest(said):
                why = self.why(f"Reviewed at `{self.read}`{said} `{self.fixed}`.", self.fixed)
                self.assertIn("mine.py", why)
                self.assertIn("folded at `<commit>`", why)
        self.assertIn("other.py", self.why(f"Reviewed at `{self.both}`.", "back"))

    def test_a_reason_for_no_review_counts_only_alone_and_when_it_is_one(self):
        for text in ("**Not run:** one typo.", "Not run: to begin with, it moves one line."):
            self.assertIsNone(self.why(text, "paper"))
        for text in (
            "", "Looks good.", "Not run yet.", "Not run:", "Not run: to be filled", "Not run: -",
            "Not run: not yet.", "Not run: will follow", "Not run: <why>",
        ):
            with self.subTest(text):
                self.assertIsNotNone(self.why(text, "paper"))
        stale = f"Reviewed at `{self.read}`.\n- Not run: Postgres, for want of Docker"
        self.assertIn("mine.py", self.why(stale, self.fixed))
        self.assertIn("api/x.py", self.why("Not run: only moves a file.", "moved"))
        self.assertIn("scripts/check.py", self.why("Not run: small.", "gate"))
        self.assertIn("api/müller.json", self.why("Not run: a fixture.", "accent"))
        self.assertIn("mine.py", self.why("Not run: a file no list would name."))
        self.assertIn("still to come: 'not needed", self.why("Not run: not needed, typo.", "paper"))

    def test_a_commit_of_another_branch_or_no_section_is_refused(self):
        other = git("rev-parse", "product")
        self.assertIn("no commit of this", self.why(f"Reviewed at `{other}`."))
        self.assertIn("nothing under", check_pr.problem("", "main", self.merged))

    def test_one_that_waits_or_goes_elsewhere_is_refused(self):
        pr = {"body": "", "base": {"ref": "main"}, "head": {"sha": self.merged}}
        for said, state, why in (
            ("Merge after #7.", "open", "waits on #7, which is open"),
            ("**Merge after** #7", "open", "waits on #7"),
            ("Merge after #7 and a/b#8", "closed", "waits on a/b#8"),
            ("Merge after a/b#26", "closed", "waits on a/b#26"),
            ("Merge after #7.", "closed", "nothing under a heading"),
        ):
            with self.subTest(said), mock.patch.object(check_pr, "state", return_value=state):
                self.assertIn(why, check_pr.refusal({**pr, "body": said}))
        self.assertIn("into side", check_pr.refusal({**pr, "base": {"ref": "side"}}))


class Gates(unittest.TestCase):
    def test_the_build_runs_the_same_commands_and_asks_about_the_review(self):
        text = (ROOT / ".github/workflows/record.yml").read_text("utf-8")
        runs = re.findall(r"^\s*(?:- )?run: (.+)$", text, re.M)
        self.assertEqual(runs, [*gates.CHECKS, "python scripts/check_pr.py"])
        for part in ("edited, ready_for_review]", "fetch-depth: 0"):
            self.assertIn(part, text)


class Git(unittest.TestCase):
    def test_git_forgets_a_hooks_repository_and_keeps_what_the_machine_is_told(self):
        told = {"GIT_CONFIG_COUNT": "1", "GIT_CONFIG_KEY_0": "told.here"}
        with tempfile.TemporaryDirectory() as tmp:
            here, elsewhere = Path(tmp, "here").resolve(), Path(tmp, "elsewhere").resolve()
            here.mkdir()
            elsewhere.mkdir()
            hook = {"GIT_CONFIG_VALUE_0": "yes", "GIT_INDEX_FILE": str(elsewhere / "index")}
            hook |= dict.fromkeys(("GIT_DIR", "GIT_WORK_TREE"), str(elsewhere))
            with mock.patch.dict(os.environ, {**told, **hook}):
                git_cmd.out("init", "-q", cwd=here)
                (here / "a").touch()
                git_cmd.out("add", "a", cwd=here)
                self.assertEqual(git_cmd.out("ls-files", cwd=here), "a")
                self.assertEqual(list(elsewhere.iterdir()), [])
                self.assertEqual(git_cmd.out("config", "told.here", cwd=here), "yes")
                self.assertEqual(git_cmd.out("config", "core.fsmonitor", cwd=here), "false")

    def test_only_one_script_starts_git(self):
        for file in (ROOT / "scripts").glob("*.py"):
            if file.name != "git_cmd.py":
                self.assertNotIn('["git"', file.read_text("utf-8"), file.name)


class Ready(unittest.TestCase):
    def test_the_hooks_are_on_over_what_the_worktree_was_told_before(self):
        with tempfile.TemporaryDirectory() as root:
            git_cmd.out("init", "-q", cwd=root)
            git_cmd.out("config", "core.hooksPath", "gone", cwd=root)
            ready.hooks(root)
            self.assertEqual(git_cmd.out("config", "core.hooksPath", cwd=root), ".githooks")

    def test_only_the_recorded_commit_makes_the_fleet_ready(self):
        # The hook ends 0 whatever happened; what it said is the reason git's answer lacks.
        def said(stdout, stderr=""):
            return subprocess.CompletedProcess([], 0, stdout, stderr)

        there, empty, elsewhere = said(" 98919f8 a"), said("-98919f8 a"), said("+3970c09 a")
        for answers, why in (
            ([there], None),
            ([elsewhere, said(""), there], None),
            ([empty, said("", "unreachable"), empty], "unreachable"),
        ):
            with mock.patch.object(git_cmd, "run", side_effect=answers):
                self.assertEqual(ready.fleet(ROOT), why)


if __name__ == "__main__":
    unittest.main()
