"""Run the checks the build runs, before a commit does. `scripts/tests/test_checks.py` holds this
list to `.github/workflows/record.yml`.
"""

import shlex
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CHECKS = ["python scripts/check_docs.py", "python -m unittest discover scripts/tests"]


if __name__ == "__main__":
    failed = [
        command
        for command in CHECKS
        if subprocess.run([sys.executable, *shlex.split(command)[1:]], cwd=ROOT).returncode
    ]
    print(f"FAILED: {'; '.join(failed)}" if failed else "gates: passed")
    sys.exit(bool(failed))
