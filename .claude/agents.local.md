# `agents.local.md`: this repository's answers to the shared agents

The agents in `.claude/agents/` know nothing about this repository. A definition that says "read
`../agents.local.md`" means this file. A section that says *not yet* stays so until the first piece's
plan fills it; an agent that needs it reports that instead of inventing an answer.

## File ownership

| Agent | Owns | Never touches |
|-------|------|---------------|
| `impl-backend` | `service/`, the tables in it included | everything else |
| `impl-database`, `impl-frontend` | not used: `service/` is small, and has no client yet | |

`scripts/`, `.githooks/`, `.github/`, the documents and this file belong to the session.

## The contract, and the order

None yet: nothing here answers over HTTP. What `service/` keeps to is the framework's `Importer`,
whose text is the framework's.

## The architecture standard

For `service/`, by file:

- `<Thing>.kt`, such as `Artist.kt`, holds what the importers bring. It knows nothing of
  MusicBrainz's answers.
- `MusicBrainz.kt` is the only place that sends requests, and knows the pace, the tries and the shape
  of the answers.
- `<Thing>Importer.kt` turns an address into items. It stores nothing.
- `Import.kt` stores what an importer brings, and asks again for what did not come. It has no SQL.
- `MusicStore.kt` holds the only SQL, and `src/main/resources/db/migration/` the tables. It knows nothing
  of MusicBrainz's answers.
- The client is handed to an importer by its constructor; there is no global one.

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
- A row of `thing` is never deleted and its id never changes.
- No other part reads this service's database, and it reads no other part's
  ([decisions](../CLAUDE.md#decisions)).

## Anti-patterns of this project

None yet.

## Toolchain

`python scripts/gates.py` runs the checks of `record.yml`; the commit hook runs it too. Each script's
job is in [`scripts/README.md`](../scripts/README.md). `service/` is Kotlin, built with Gradle:
`./gradlew test` there, which `service.yml` runs and the hook does not.

## The running stack, and walking the product

There is none. `ops` and `qa` have nothing to work on yet.
