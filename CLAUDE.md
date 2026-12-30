# Constellate music

The bands of [Constellate](https://github.com/Atomtomate/constellate), its owner's personal system:
save a band, so that a concert, which is an event, can point to it. It is one service of that
system, in a repository of its own. Its importers are being built; nothing runs yet.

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
  owner, 2026-12-26).
- Every project of Constellate has a markdown file that describes its role, and its `CLAUDE.md`
  names this rule (the owner, 2026-12-26). Here it is [`ROLE.md`](ROLE.md): what belongs in Music,
  what does not, and what is open.
- The first need is saving bands, so that a concert can point to its band; the first version is to
  be usable before a date in January 2027 (the owner, 2026-12-26).
- The service on the owner's server holds the one true copy. A program on their PC keeps a copy of
  its own up to date over the service's contract, never by reading its database, and can only read
  while offline (the owner, 2026-12-26).
- A band's albums, members and links are fetched from the first version on, with the date they were
  last fetched, and the shape stays open to more. The source is MusicBrainz (the owner, 2026-12-27).
- A band and an artist are the same thing, Music collects its data on its own, and what the owner
  says about it is kept elsewhere: [`ROLE.md`](ROLE.md) (the owner, 2026-12-27).
- All releases of an artist are kept, every album points to its songs, and every song is an entry of
  its own that may later carry a file on a device, its quality and lyrics (the owner, 2026-12-27).
- Importers bring this in, built on a class of the
  [framework](https://github.com/Atomtomate/constellate-framework). The order: that class, then the
  importers of an artist, an album and a song, then the format for storing them, each reviewed by
  the owner; then one import of each, worked through with them; then a review of the whole, two or
  three artists to measure, and only then the full list (the owner, 2026-12-27).
- An importer brings everything the source has of what it imports, marked as the source marks it,
  bootlegs and promotions included; what is shown is filtered when it is read from Music's database.
  An importer gives out no ids: Music's own come with the storage (the owner, 2026-12-27).
- An artist's import brings every song that credits them, also those on no album of theirs. A song's
  details come except performers, producers and web links, which nothing uses yet, and genres and
  ratings: the owner sets those themselves, and friends may later rate too (the owner, 2026-12-30).
- Music stores its imports in a Postgres of its own: an id for each artist, album and song that never
  changes and always leads to its thing, and every address it was known by. What is only read whole is
  stored whole. A history of line-up changes comes later, with the check for news (the owner,
  2026-12-30).
- A request to MusicBrainz names this repository's address as its contact, and nobody's email (the
  owner, 2026-12-27).
- What binds every project of Constellate binds this one: the
  [shared design](https://github.com/Atomtomate/constellate/blob/main/docs/design/README.md)
  (2026-12-27). `ROLE.md` says which of its pages to read and up to which change this project
  follows it.
- What
  [ADR-0007's table](https://github.com/Atomtomate/constellate/blob/main/docs/adr/0007-separate-apps-over-a-broker.md#decision)
  keeps of ADR-0006 binds too (2026-12-27). Above all: no other part reads Music's database, and it
  reads no other part's; and one language per deployable.
- Whether Music answers over HTTP is its own choice. Where it does, it keeps to what bound it before
  the shared design: a committed OpenAPI file that the build checks, and Constellate's
  [conventions](https://github.com/Atomtomate/constellate/blob/main/docs/03-architecture.md#conventions)
  for errors, request ids, paging and times (the session, 2026-12-27).

## Where things are

| Path | What |
|---|---|
| `ROLE.md` | What this project is for, and where it ends. |
| `service/` | The importers, in Kotlin; later the service. |
| `framework/` | The [app framework](https://github.com/Atomtomate/constellate-framework), a submodule at a fixed commit. Changed there, never here. |
| `scripts/` | The checks, and what makes a checkout ready: [`scripts/README.md`](scripts/README.md). |
| `docs/friction/` | One note per time the way of working failed an agent. |
| `.claude/agents/` | The shared agents, a submodule. Changed in `Atomtomate/agents`, never here. |
| `.claude/agents.local.md` | This project's answers to them. |
| `.githooks/` | `post-checkout` fills the submodules; `pre-commit` runs the build's checks. |

## Style

How code is written is the agents' [`coding.md`](.claude/agents/coding/coding.md). Lines wrap at 100
columns.
