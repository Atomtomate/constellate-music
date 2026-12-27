# The role of Music

Music keeps the bands of [Constellate](https://github.com/Atomtomate/constellate), so that a concert
can point to one.

**It holds** bands, each with its members and links, their albums, and every song on those. A
band and an artist are the same thing here. Music collects all of this on its own.

**It leaves to others**

- Concerts: they have a date, so they are events, and an event points to its band.
- People and how to reach them: Contacts.
- What the owner says about an artist, an album or a song, such as a rating, a note or themes: their
  collection, which is part of the knowledge base.
- The permanent id of a thing: the knowledge base. Music's own id for a thing never changes; the
  permanent one is kept beside it, and is empty until the knowledge base exists and gives one.

**It offers** a band that another project can point to. What such an address looks like is open in
the shared design.

**It uses** nothing of another project yet. What it knows about a band comes from
[MusicBrainz](https://musicbrainz.org), a public music database.

**Must read**, of Constellate's
[shared design](https://github.com/Atomtomate/constellate/blob/main/docs/design/README.md):

- always: [the general design](https://github.com/Atomtomate/constellate/blob/main/docs/design/general.md)
  and [how it changes](https://github.com/Atomtomate/constellate/blob/main/docs/design/changes.md);
- before the first code: [the app framework](https://github.com/Atomtomate/constellate/blob/main/docs/design/app-framework.md);
- before another project points here:
  [the exchange](https://github.com/Atomtomate/constellate/blob/main/docs/design/exchange.md).

**Follows** the shared design up to change 3.
