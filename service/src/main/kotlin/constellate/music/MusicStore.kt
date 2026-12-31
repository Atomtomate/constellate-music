package constellate.music

import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.time.ZoneOffset
import javax.sql.DataSource
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinInstant
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid
import kotlin.uuid.toKotlinUuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** What Music keeps, in Postgres. */
class MusicStore(private val database: DataSource) {
    /**
     * Stores one item, all of it or nothing, and returns Music's id of it. [asked] is an earlier
     * MusicBrainz address that led to it.
     */
    suspend fun store(item: MusicItem, asked: String? = null): Uuid = connected {
        autoCommit = false
        // One writer at a time, so that two imports never make two things of one address.
        statement("SELECT pg_advisory_xact_lock(1)").execute()
        val id = thingOf(item, asked)
        when (item) {
            is Artist -> put(id, item)
            is Album -> put(id, item)
            is Song -> put(id, item)
        }
        commit()
        id
    }

    /** The addresses to ask again after all of an import of [artist], begun at [start], came. */
    suspend fun missed(artist: Uuid, start: Instant): List<String> = connected {
        val since = start.toJavaInstant().atOffset(ZoneOffset.UTC)
        statement(MISSED, artist, since).executeQuery().map { getString(1) }
    }

    /** Notes that an import of all of [artist]'s albums and songs has now ended whole. */
    suspend fun markWhole(artist: Uuid): Unit = connected {
        statement("UPDATE artist SET whole_at = now() WHERE id = ?", artist).executeUpdate()
    }

    /** The database's clock, which dates all that is stored. */
    suspend fun now(): Instant = connected {
        val time = statement("SELECT now()").executeQuery()
            .map { getObject(1, OffsetDateTime::class.java) }
        time.single().toInstant().toKotlinInstant()
    }

    // Closing a connection before its commit rolls the transaction back.
    private suspend fun <T> connected(block: Connection.() -> T): T =
        withContext(Dispatchers.IO) { database.connection.use(block) }
}

/** An address that is known, and which thing it is of. */
private data class Address(val uri: String, val thing: Uuid)

/** The id of the thing [item] is: a new one, or the known one, after merging two into one. */
private fun Connection.thingOf(item: MusicItem, asked: String?): Uuid {
    val kind = when (item) {
        is Artist -> "artist"
        is Album -> "album"
        is Song -> "song"
    }
    val addresses = setOfNotNull(item.uri, asked)
    val known = statement(KNOWN, addresses).executeQuery()
        .map {
            val thing = getObject("thing", java.util.UUID::class.java)
            Address(getString("uri"), thing.toKotlinUuid())
        }
    // In the order of who stays.
    val things = known.map { it.thing }.distinct()
    val id = things.firstOrNull() ?: Uuid.generateV7()
    statement(PUT_THING, id, kind).executeUpdate()
    things.drop(1).forEach { merge(kind, it, id) }
    // A plain insert: an address that another thing took meanwhile fails the whole item.
    (addresses - known.map { it.uri }.toSet()).forEach {
        statement("INSERT INTO address (uri, thing) VALUES (?, ?)", it, id).executeUpdate()
    }
    return id
}

private fun Connection.merge(kind: String, other: Uuid, into: Uuid) {
    statement("UPDATE address SET thing = ? WHERE thing = ?", into, other).executeUpdate()
    statement("UPDATE edition SET album = ? WHERE album = ?", into, other).executeUpdate()
    statement("DELETE FROM $kind WHERE id = ?", other).executeUpdate()
    val point = "UPDATE thing SET merged_into = ? WHERE id = ? OR merged_into = ?"
    statement(point, into, other, other).executeUpdate()
}

private fun Connection.put(id: Uuid, artist: Artist) {
    statement(
        PUT_ARTIST, id, artist.name, artist.disambiguation, artist.kind, artist.country,
        artist.origin, artist.from, artist.until, artist.ended, Json.encodeToString(artist.links),
    ).executeUpdate()
    statement(PUT_LINEUP, id, Json.encodeToString(artist.members), id).executeUpdate()
}

private fun Connection.put(id: Uuid, album: Album) {
    statement(
        PUT_ALBUM, id, album.title, album.disambiguation, album.artist, album.artistUris,
        album.kind, album.traits, album.released,
    ).executeUpdate()
    album.editions.forEach {
        statement(
            PUT_EDITION, it.uri, id, it.title, it.disambiguation, it.released, it.country,
            it.status, Json.encodeToString(it.discs),
        ).executeUpdate()
    }
}

private fun Connection.put(id: Uuid, song: Song) {
    statement(
        PUT_SONG, id, song.title, song.disambiguation, song.artist, song.artistUris,
        song.length?.inWholeMilliseconds?.toInt(), song.video, song.released, song.isrcs,
        Json.encodeToString(song.madeFrom), Json.encodeToString(song.madeInto),
        Json.encodeToString(song.works),
    ).executeUpdate()
}

private fun Connection.statement(sql: String, vararg values: Any?): PreparedStatement =
    prepareStatement(sql).apply {
        values.forEachIndexed { index, value -> setObject(index + 1, forJdbc(value)) }
    }

private fun Connection.forJdbc(value: Any?): Any? = when (value) {
    is Uuid -> value.toJavaUuid()
    is Collection<*> -> createArrayOf("text", value.toTypedArray())
    else -> value
}

private fun <T> ResultSet.map(row: ResultSet.() -> T): List<T> =
    buildList { while (next()) add(row()) }

/** Who stays when two are one: the one with a permanent id, else the older. */
private const val KNOWN = """
    SELECT uri, thing FROM address JOIN thing ON id = thing WHERE uri = ANY (?)
    ORDER BY permanent_id IS NULL, created_at, id
"""

private const val PUT_THING = """
    INSERT INTO thing (id, kind) VALUES (?, ?)
    ON CONFLICT (id) DO UPDATE SET imported_at = now()
"""

private const val PUT_ARTIST = """
    INSERT INTO artist (id, name, disambiguation, kind, country, origin, active_from,
        active_until, ended, links)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
    ON CONFLICT (id) DO UPDATE SET (name, disambiguation, kind, country, origin, active_from,
        active_until, ended, links) = (excluded.name, excluded.disambiguation, excluded.kind,
        excluded.country, excluded.origin, excluded.active_from, excluded.active_until,
        excluded.ended, excluded.links)
"""

private const val PUT_LINEUP = """
    INSERT INTO lineup (artist, members)
    SELECT ?, members FROM (SELECT ?::jsonb AS members) AS came
    WHERE members IS DISTINCT FROM
        (SELECT members FROM lineup WHERE artist = ? ORDER BY seen_at DESC LIMIT 1)
"""

private const val PUT_ALBUM = """
    INSERT INTO album (id, title, disambiguation, artist, artist_uris, kind, traits, released)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT (id) DO UPDATE SET (title, disambiguation, artist, artist_uris, kind, traits,
        released) = (excluded.title, excluded.disambiguation, excluded.artist,
        excluded.artist_uris, excluded.kind, excluded.traits, excluded.released)
"""

private const val PUT_EDITION = """
    INSERT INTO edition (uri, album, title, disambiguation, released, country, status, discs)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb)
    ON CONFLICT (uri) DO UPDATE SET (album, imported_at, title, disambiguation, released,
        country, status, discs) = (excluded.album, now(), excluded.title,
        excluded.disambiguation, excluded.released, excluded.country, excluded.status,
        excluded.discs)
"""

private const val PUT_SONG = """
    INSERT INTO song (id, title, disambiguation, artist, artist_uris, length_ms, video, released,
        isrcs, made_from, made_into, works)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb)
    ON CONFLICT (id) DO UPDATE SET (title, disambiguation, artist, artist_uris, length_ms, video,
        released, isrcs, made_from, made_into, works) = (excluded.title, excluded.disambiguation,
        excluded.artist, excluded.artist_uris, excluded.length_ms, excluded.video,
        excluded.released, excluded.isrcs, excluded.made_from, excluded.made_into,
        excluded.works)
"""

/**
 * What did not come since a time: the artist's albums and songs; albums left without an edition;
 * and songs on no edition that credit no artist kept here. The last two are how others' things
 * that came with this artist are seen again. One address each, as the source redirects the rest.
 * The loose songs are found as whole sets: an index look-up for every song takes half a minute.
 */
private const val MISSED = """
    WITH me AS (SELECT array_agg(uri) AS uris FROM address WHERE thing = ?),
    kept AS (SELECT uri FROM address JOIN artist ON id = thing),
    listed AS (SELECT jsonb_array_elements_text(song_uris) AS uri FROM edition),
    loose AS (
        SELECT id FROM song
        EXCEPT SELECT thing FROM address JOIN listed USING (uri)
        EXCEPT SELECT id FROM song CROSS JOIN unnest(artist_uris) AS uri JOIN kept USING (uri)
    ),
    wanted AS (
        SELECT id FROM album, me WHERE artist_uris && uris
        UNION SELECT id FROM song, me WHERE artist_uris && uris
        UNION SELECT id FROM album WHERE NOT EXISTS
            (SELECT FROM edition WHERE edition.album = album.id)
        UNION SELECT id FROM loose
    )
    SELECT min(uri) FROM wanted JOIN thing USING (id) JOIN address ON address.thing = id
    WHERE imported_at < ?
    GROUP BY id
    ORDER BY 1
"""
