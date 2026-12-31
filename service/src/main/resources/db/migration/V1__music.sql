-- An artist, album or song, and Music's own id of it, a UUIDv7 the service mints. A row is never
-- deleted and its id never changes: one that turned out to be another points to it.
CREATE TABLE thing (
    id uuid PRIMARY KEY,
    kind text NOT NULL CHECK (kind IN ('artist', 'album', 'song')),
    permanent_id text UNIQUE,
    created_at timestamptz NOT NULL DEFAULT now(),
    imported_at timestamptz NOT NULL DEFAULT now(),
    merged_into uuid REFERENCES thing CHECK (merged_into <> id)
);
CREATE INDEX ON thing (merged_into) WHERE merged_into IS NOT NULL;

CREATE FUNCTION keep_thing() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'A thing is never deleted and keeps its id'; END $$;
CREATE TRIGGER keep_thing BEFORE DELETE OR UPDATE OF id ON thing
    FOR EACH ROW EXECUTE FUNCTION keep_thing();

-- Every address a thing was ever known by. All other tables name a thing by address (uri), be it
-- here or not, and it is looked up here on reading.
CREATE TABLE address (
    uri text PRIMARY KEY,
    thing uuid NOT NULL REFERENCES thing
);
CREATE INDEX ON address (thing);

-- Columns are what is searched, filtered or sorted by; what is only read whole is jsonb, in the
-- shape of the Kotlin types. Dates are text, as exact as the source has them, and sort as text.
CREATE TABLE artist (
    id uuid PRIMARY KEY REFERENCES thing,
    name text NOT NULL,
    disambiguation text,
    kind text,
    country text,
    origin text,
    active_from text,
    active_until text,
    ended boolean NOT NULL,
    links jsonb NOT NULL,
    -- between which times all their albums and songs last came, in an import that ended whole
    whole_from timestamptz,
    whole_at timestamptz
);

-- An artist's members as the source had them, former ones included: a row each time the list
-- differs from the one before.
CREATE TABLE lineup (
    artist uuid REFERENCES thing,
    seen_at timestamptz DEFAULT now(),
    members jsonb NOT NULL,
    PRIMARY KEY (artist, seen_at)
);

CREATE TABLE album (
    id uuid PRIMARY KEY REFERENCES thing,
    title text NOT NULL,
    disambiguation text,
    artist text NOT NULL, -- as printed
    artist_uris text[] NOT NULL,
    kind text,
    traits text[] NOT NULL,
    released text
);
CREATE INDEX ON album USING gin (artist_uris);

-- One that an import lacks is kept; its imported_at is then older than its album's.
CREATE TABLE edition (
    uri text PRIMARY KEY,
    album uuid NOT NULL REFERENCES album,
    imported_at timestamptz NOT NULL DEFAULT now(),
    title text NOT NULL,
    disambiguation text,
    released text,
    country text,
    status text,
    discs jsonb NOT NULL,
    song_uris jsonb NOT NULL GENERATED ALWAYS AS
        (jsonb_path_query_array(discs, '$[*].tracks[*].songUri')) STORED
);
CREATE INDEX ON edition (album);
CREATE INDEX ON edition USING gin (song_uris jsonb_path_ops);

CREATE TABLE song (
    id uuid PRIMARY KEY REFERENCES thing,
    title text NOT NULL,
    disambiguation text,
    artist text NOT NULL, -- as printed
    artist_uris text[] NOT NULL,
    length_ms integer,
    video boolean NOT NULL,
    released text,
    isrcs text[] NOT NULL,
    made_from jsonb NOT NULL,
    made_into jsonb NOT NULL,
    works jsonb NOT NULL
);
CREATE INDEX ON song USING gin (artist_uris);
CREATE INDEX ON song USING gin (isrcs);
CREATE INDEX ON song USING gin (works jsonb_path_ops);
