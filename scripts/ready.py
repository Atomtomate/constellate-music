"""Make this checkout ready to work in: the git hooks on, the agents and the framework at the
commits it records.

Run it in a new clone or worktree, and after a pull that moved one of them. It changes nothing
outside this repository.
"""

import os
import sys
from pathlib import Path

import git_cmd

ROOT = Path(__file__).resolve().parent.parent


def hooks(root: Path) -> None:
    """Switch the git hooks on for this worktree, whatever git was told about hooks before.

    At the worktree's own level, because that one wins; git has it only with the extension on.
    """
    git_cmd.out("config", "extensions.worktreeConfig", "true", cwd=root)
    git_cmd.out("config", "--worktree", "core.hooksPath", ".githooks", cwd=root)


def fleet(root: Path) -> str | None:
    """Bring the agents to the recorded commit; why that failed, or None.

    The hook does it, as in every new worktree. It never fails, so git is asked afterwards.
    """
    ask = ["submodule", "status", ".claude/agents"]  # ` ` there, `-` empty, `+` elsewhere
    if git_cmd.run(*ask, cwd=root).stdout.startswith(" "):
        return None
    hook = git_cmd.run("-c", "core.hooksPath=.githooks", "hook", "run", "post-checkout", cwd=root)
    state = git_cmd.run(*ask, cwd=root)
    if state.stdout.startswith(" "):
        return None
    return hook.stderr.strip() or state.stdout.strip() or state.stderr.strip()


if __name__ == "__main__":
    os.environ["GIT_TERMINAL_PROMPT"] = "0"  # nobody is there to type a password
    hooks(ROOT)
    # Not recursive: the agents inside the framework are not needed here.
    taken = git_cmd.run("submodule", "update", "--init", "framework", cwd=ROOT)
    why = fleet(ROOT)
    print(f"hooks: on\nfleet: {f'FAILED: {why}' if why else 'ready'}")
    if taken.returncode:
        print(f"framework: FAILED: {taken.stderr.strip()}")
    sys.exit(bool(why) or bool(taken.returncode))
