# Constellate music

The bands of [Constellate](https://github.com/Atomtomate/constellate), its owner's personal system:
save a band, so that a concert, which is an event, can point to it. It is one service of that
system, in a repository of its own. Nothing is built yet; the first piece is being planned.

## Nothing private in here

This repository is public. No real band, event, name or place of the owner's goes into a file, a
commit, a pull request or a test: examples are invented, and the real data lives only in the
running service's database. No session ids or links to sessions either, the line a tool adds
under a commit or a pull request aside. A decision of the owner's is written as the decision and
its date, never in their own sentences.

## Working agreement

- **Ask before a major decision**: one that is expensive to reverse, changes a rule here, or
  contradicts Constellate's decisions. Every question comes with options and a recommendation.
- **Work starts from what the owner approved**, and what may be merged without asking them is
  small: [`coordinator.md`](.claude/agents/coordinator/coordinator.md), "The plan" and "Merging".
- **One short plan per piece, and no other plan documents.** It names the piece's size in lines and
  its test time, and is part of the pull request's text.
- **A branch per task, a pull request at its end, never a commit to `main`.** It opens as a draft.
  Its text is the only text of the change and becomes the message of the squash commit, the one way
  a pull request is merged: what was done and why, how it was checked, **Review**, **Measured**
  (lines added and test time, beside the plan's), what fought back, and what is left open.
- **Every pull request gets its `pr-review` pass**, by the manual's
  [rules](.claude/agents/CLAUDE.md#the-two-families). Its brief is the output of
  `python scripts/review_briefs.py` and nothing else. Say what was dismissed and why.
- **Ready means** green, going into `main`, waiting on nothing ("merge after #N"), and reviewed. The
  Review section opens "Reviewed at `<commit>`", or "Reviewed at `<commit>`, folded at `<commit>`"
  where findings were fixed. `scripts/check_pr.py` holds a ready pull request to this and lets a
  draft pass, so merge only once the run that the ready mark starts is green and its last line says
  "ready". It would also accept "Not run: <why>" for documents alone; the owner has exempted
  nothing here, so that is not used.

Implementation goes through the shared agents, by their manual,
[`.claude/agents/CLAUDE.md`](.claude/agents/CLAUDE.md). What that manual leaves to a project, and
which of its steps have no counterpart here, is in
[`.claude/agents.local.md`](.claude/agents.local.md).

## Decisions

One line each, dated. A decision that needs its reasons argued gets a file under `docs/` then.

- Music and Contacts are projects of their own from the start, so that a change finds its place (the
  owner, 2026-12-26). The borders are the table below.
- The first need is saving bands, so that a concert can point to its band; the first version is to
  be usable by January 2027 (the owner, 2026-12-26).
- The service on the owner's server holds the one true copy. A program on their PC keeps a copy of
  its own up to date over the service's contract, never by reading its database, and can only read
  while offline (the owner, 2026-12-26).
- What binds every service of Constellate binds this one:
  [ADR-0006](https://github.com/Atomtomate/constellate/blob/main/docs/adr/0006-a-core-with-topic-services.md)
  (HTTP with JSON against a committed OpenAPI file that the build checks; its own data, which no
  other part reads; one language per deployable)
  and the
  [conventions](https://github.com/Atomtomate/constellate/blob/main/docs/03-architecture.md#conventions)
  for errors, request ids, paging and times.
- Open, with the owner and Constellate: whether a band here is also the artist of Constellate's
  collection, which
  [M2](https://github.com/Atomtomate/constellate/blob/main/docs/07-roadmap.md#m2--the-collection)
  begins with and ADR-0006 leans to placing in Music (2026-12-26). It is settled before the first
  table.

### What belongs to which project

| Project | Holds | Not |
|---|---|---|
| Events | What has a date: an event with its time, place, note and links; to-dos; the calendar address other calendars read | Who a band or a person is |
| Music (here) | Bands | Concerts, which are events that point to a band |
| Contacts | People and how to reach them | Meetings, which are events that point to a person |
| Board game tracker | Games, finished plays and their results | An evening still to come, which is an event |

One project points to another's thing by its address and copies nothing else from it.

## Where things are

| Path | What |
|---|---|
| `scripts/` | The checks, and what makes a checkout ready: [`scripts/README.md`](scripts/README.md). |
| `docs/friction/` | One note per time the way of working failed an agent. |
| `.claude/agents/` | The shared agents, a submodule. Changed in `Atomtomate/agents`, never here. |
| `.claude/agents.local.md` | This project's answers to them. |
| `.githooks/` | `post-checkout` fills the submodule; `pre-commit` runs the build's checks. |

## Style

How code is written is the agents' [`coding.md`](.claude/agents/coding/coding.md). Lines wrap at 100
columns.
