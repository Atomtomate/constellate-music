# `scripts/`

They run on a bare Python 3.11 or newer, with nothing to install, and start git through
`git_cmd.py`.

| Script | What it does | Who runs it |
|---|---|---|
| `ready.py` | Switches the git hooks on and fetches the agents. | You, in a new clone or worktree |
| `cloud_start.py` | On a cloud machine: says what differs there, then runs `ready.py`. | The start of a session |
| `gates.py` | Runs the build's checks. | The commit hook |
| `check_docs.py` | Does every relative link lead to a file and a heading that exist? | Commit hook and build |
| `check_pr.py` | Does a pull request marked ready go into `main`, wait on nothing, and name the commit that was reviewed, with no code changed after it? | The build |
| `review_briefs.py` | Prints the brief for `pr-review`, and says when the agents are out of date. | The session, once per pull request |

They came from Constellate's events repository, whose copies are the older ones.
