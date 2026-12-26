"""Do the documents' relative links still point at a file and a heading that exist?

Standard library only: it runs in a hook, on any Python, before anything is installed.
"""

import re
import sys
from pathlib import Path

import git_cmd

ROOT = Path(__file__).resolve().parent.parent
LINK = re.compile(r"\[[^\]]*\]\(<?([^)>\s]+)>?(?:\s+[\"'][^)]*)?\)")
FENCE = re.compile(r"^(```|~~~).*?^\1", re.M | re.S)
FLEET = ".claude/agents"


def prose(path: Path) -> str:
    """The file without its code, where a bracket is no link."""
    text = FENCE.sub("", path.read_text(encoding="utf-8"))
    return re.sub(r"`[^`\n]*`", "", text)


def anchors(path: Path) -> set[str]:
    """The ids GitHub gives the file's headings."""
    found: dict[str, int] = {}
    for title in re.findall(r"^#+ (.+?)\s*#*$", FENCE.sub("", path.read_text("utf-8")), re.M):
        plain = re.sub(r"\[([^\]]*)\]\([^)]*\)", r"\1", title).lower()
        slug = re.sub(r"[^\w\- ]", "", plain).strip().replace(" ", "-")
        n = found[slug] = found.get(slug, -1) + 1
        if n:
            found[f"{slug}-{n}"] = 0
    return set(found)


def broken_links(root: Path, file: Path) -> list[str]:
    """One line per relative link of the file that leads nowhere.

    A link into the fleet is let through while the fleet is not checked out, as in the build.
    """
    out, where = [], file.relative_to(root).as_posix()
    no_fleet = not (root / FLEET / "CLAUDE.md").exists()
    for target in LINK.findall(prose(file)):
        if re.match(r"[a-z]+:", target):
            continue
        name, _, anchor = target.partition("#")
        to = (file.parent / name).resolve() if name else file
        if no_fleet and to.is_relative_to(root / FLEET):
            continue
        if not to.exists():
            out.append(f"{where}: no such file: {target}")
        elif anchor and to.suffix == ".md" and anchor not in anchors(to):
            out.append(f"{where}: no such heading: {target}")
    return out


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    found = git_cmd.out("ls-files", "--cached", "--others", "--exclude-standard", "*.md", cwd=ROOT)
    files = [ROOT / name for name in found.splitlines() if (ROOT / name).is_file()]
    problems = [line for file in files for line in broken_links(ROOT, file)]
    print("\n".join(problems) or "documents: every link and heading exists")
    sys.exit(bool(problems))
