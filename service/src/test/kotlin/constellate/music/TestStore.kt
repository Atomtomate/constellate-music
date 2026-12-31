package constellate.music

import java.sql.Connection
import java.sql.ResultSet
import kotlin.time.Duration.Companion.milliseconds
import org.flywaydb.core.Flyway
import org.postgresql.ds.PGSimpleDataSource
import org.testcontainers.postgresql.PostgreSQLContainer

// One Postgres for the whole run. Everyone stored in it is invented.
private val database by lazy {
    val postgres = PostgreSQLContainer("postgres:17-alpine").apply { start() }
    val database = PGSimpleDataSource().apply {
        setURL(postgres.jdbcUrl)
        user = postgres.username
        password = postgres.password
    }
    Flyway.configure().dataSource(database).load().migrate()
    database
}

/** A store on empty tables. */
fun emptyStore(): MusicStore {
    execute("TRUNCATE thing CASCADE")
    return MusicStore(database)
}

private fun <T> connected(block: Connection.() -> T): T = database.connection.use(block)

fun execute(sql: String): Boolean = connected { createStatement().use { it.execute(sql) } }

/** What a query finds, a line each row, its columns joined with a space. */
fun rows(query: String): List<String> =
    connected { createStatement().use { it.executeQuery(query).lines() } }

private fun ResultSet.lines(): List<String> {
    val columns = 1..metaData.columnCount
    return buildList { while (next()) add(columns.joinToString(" ") { "${getString(it)}" }) }
}

/** The thing an address leads to now. */
fun thingAt(uri: String): String = rows("SELECT thing FROM address WHERE uri = '$uri'").single()

private fun mb(kind: String, number: Int) =
    "https://musicbrainz.org/$kind/00000000-0000-4000-8000-${"$number".padStart(12, '0')}"

fun artistAt(number: Int) = mb("artist", number)

fun albumAt(number: Int) = mb("release-group", number)

fun releaseAt(number: Int) = mb("release", number)

fun songAt(number: Int) = mb("recording", number)

fun anArtist(number: Int, members: List<Member> = emptyList()) = Artist(
    artistAt(number), "Band $number", null, "Group", null, null, "1991", null, false, members,
    emptyList(),
)

fun aMember(name: String) = Member(artistAt(900), name, listOf("drums"), "1991", null, false)

fun anAlbum(number: Int, vararg editions: Edition, by: List<Int> = listOf(1)) = Album(
    albumAt(number), "Album $number", null, "as printed", by.map(::artistAt), "Album", emptyList(),
    "1993", editions.toList(),
)

fun anEdition(number: Int, vararg songs: Int) = Edition(
    releaseAt(number), "Edition $number", null, "1993", null, "Official",
    listOf(Disc("CD", null, songs.map { Track(songAt(it), "Song $it", null, "as printed") })),
)

fun aSong(number: Int, by: Int = 1, title: String = "Song $number") = Song(
    songAt(number), title, null, "as printed", listOf(artistAt(by)), 1000.milliseconds, false,
    null, emptyList(), emptyList(), emptyList(), emptyList(),
)
