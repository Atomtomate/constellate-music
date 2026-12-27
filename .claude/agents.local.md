# `agents.local.md`: this repository's answers to the shared agents

The agents in `.claude/agents/` know nothing about this repository. A definition that says "read
`../agents.local.md`" means this file. A section that says *not yet* stays so until the first piece's
plan fills it; an agent that needs it reports that instead of inventing an answer.

## File ownership

| Agent | Owns | Never touches |
|-------|------|---------------|
| `impl-backend` | `service/`, its migrations, SQL and contract included | everything else |
| `impl-database`, `impl-frontend` | not used: the service is one small program, and has no client here | |

`scripts/`, `.githooks/`, `.github/`, the documents and this file belong to the session.

## The contract, and the order

`service/openapi.yaml`, written by hand before the code, and checked against the service's answers by
its tests. A change to what the service answers changes it in the same commit. Removing or renaming
anything in it breaks the program on the owner's PC.

## The architecture standard

For `service/`, by file:

- `Band.kt` holds the rules of a band, `Bands.kt` what takes more than one call to the store. Neither
  knows HTTP or SQL.
- `BandStore.kt` holds the only SQL, and knows no HTTP.
- `MusicBrainz.kt` is the only place that knows MusicBrainz's answers and its pace.
- The routes read the request, call those, and write the answer. They hold no rule.
- `Application.music` holds what is the service's own, and `Main.kt` puts around it what belongs to a
  whole application (JSON, errors, request ids, the log).

## Where direction and the record live

- Direction: [`ROLE.md`](../ROLE.md), the root [`CLAUDE.md`](../CLAUDE.md#decisions)'s decisions,
  and Constellate's documents where they link them.
- The plan of a piece, and what is in flight: the open pull requests' texts.
- Friction notes: [`docs/friction/`](../docs/friction/README.md).

Where the manual names a file or script that is not here:

| The manual says | Here |
|---|---|
| a handoff, its "What remains open" | sections of the pull request's text; what outlives it becomes an issue |
| a review report in `docs/reviews/` | `.work/review.md`, which git ignores |
| `open_work.py` | `git log origin/main`, and `gh api` for the open pull requests |
| `worktree_status.py`, `close_report.py`, `check_board.py` | nothing; `git status` before the turn ends |
| a roadmap, open questions, ADRs, boards | none yet |

A decision that touches Constellate beyond this project (addresses, the core's contract) goes to
Constellate's coordinator. A change to the agents goes to the agents' coordinator.

## Sessions

Names only: ids, links and anything private stay out of this public repository.

- Coordinator: "Constellate music: setup and first piece", a cloud session. The events project's:
  "Constellate events: setup and first piece". Constellate's: "Constellate: coordinator". For the
  server and the owner's PC: "Operations: server and PC" (2026-12-27).
  The agents', for changes to the agents: "Coordinator Agents" (2026-12-26)
- Desk: none yet; the coordinator asks the owner in its own chat until they choose (2026-12-26)
- Documentation session: none (2026-12-26)
- Standing reviewer: none (2026-12-26)
- Boards: none (2026-12-26)
- Scheduled tasks: none (2026-12-26)
- Pre-approved kinds of change: none (2026-12-26)
- Exempt from `pr-review`: nothing (2026-12-26)
- Busy mode: off (2026-12-26)
- Facts and permissions the owner gave: the dated decisions in the root `CLAUDE.md` (2026-12-26)

## Review reports and modes

The plan's size and test time go into the `--known` file of `scripts/review_briefs.py`. The report
is `.work/review.md`. The caller puts the commit, the `Reviewer:` line, the verdict and each finding
with what was done about it under **Review** in the pull request's text.

| Mode | When | Plan | Who builds |
|------|------|------|-----------|
| small | the manual's **tiny** bar | a paragraph | the specialist that owns the files, or the session where none does |
| large | everything else | one short plan with its size and test time, which the owner says yes to and `pr-review` reads before code | the specialists |

Session size: one session per pull request, the coordinator aside; `autoCompactWindow` is set in
`.claude/settings.json`.

## Invariants the reviewer enforces

- Nothing private in the repository (root [`CLAUDE.md`](../CLAUDE.md#nothing-private-in-here)).
- No test goes to the network, and none waits in real time for a pause.
- No other part reads this service's database, and it reads no other part's
  ([decisions](../CLAUDE.md#decisions)).

## Anti-patterns of this project

None yet.

## Toolchain

`python scripts/gates.py` runs what the build runs; the commit hook runs it too. Each script's job is
in [`scripts/README.md`](../scripts/README.md). The service is
Kotlin on Ktor and Postgres: `./gradlew test` in `service/`, which needs Docker.

## The running stack, and walking the product

There is none. `ops` and `qa` have nothing to work on yet.
