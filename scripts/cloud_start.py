"""Make a session on a cloud machine able to work, and say what differs there.

`.claude/settings.json` runs this whenever a session starts, is taken up again, cleared or
compacted: the machine can be a new one each time, and the note has to stay in the context.
Anywhere else it does nothing, and it never stops a session.
"""

import os
import subprocess
import sys
from pathlib import Path

NOTE = """\
This is a cloud session. What differs from one on the owner's PC:
- Push after every commit: an idle machine can be taken away, with everything that was not pushed.
- The agents lie in a private repository, which this machine reads only once it is attached to the
  session. When `fleet: FAILED` stands below, attach `Atomtomate/agents` for reading, with the tool
  `mcp__claude-code-remote__add_repo`, and run `python scripts/ready.py`. If that does not work,
  say that the review pass is missing.
- `gh pr` and `gh issue` are refused; `gh api repos/Atomtomate/constellate-music/...` works.
  Open the draft with `gh api repos/Atomtomate/constellate-music/pulls -F draft=true -f base=main
  -f head=BRANCH -f title=TITLE -F body=@FILE`, and change its text with
  `gh api -X PATCH repos/Atomtomate/constellate-music/pulls/NUMBER -F body=@FILE`.
- Mark it ready with
  `gh api -X POST repos/Atomtomate/constellate-music/pulls/NUMBER/ccr/ready_for_review`."""


if __name__ == "__main__" and os.environ.get("CLAUDE_CODE_REMOTE") == "true":
    print(NOTE, flush=True)
    try:
        # Less than the hook's own limit, past which everything printed here is thrown away.
        subprocess.run([sys.executable, Path(__file__).with_name("ready.py")], timeout=100)
    except subprocess.TimeoutExpired:
        print("fleet: FAILED: stopped after 100 s")
