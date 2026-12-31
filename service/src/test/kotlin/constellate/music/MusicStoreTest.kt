package constellate.music

import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json

class MusicStoreTest {
    private val store = emptyStore()

    private suspend fun storeAll(vararg items: MusicItem) = items.map { store.store(it) }

    private fun mergedInto(id: Any) =
        rows("SELECT merged_into FROM thing WHERE id = '$id'").single()

    @Test
    fun `two imports at once make one thing of each, and none fails`() = runBlocking {
        repeat(20) { number ->
            coroutineScope {
                repeat(4) { launch { store.store(anAlbum(number, anEdition(number, 1))) } }
            }
        }

        assertEquals(listOf("20 20"), rows("SELECT count(*), count(DISTINCT thing) FROM address"))
        assertEquals(listOf("20"), rows("SELECT count(*) FROM thing"))
    }

    @Test
    fun `two that are one become one, and both ids lead to the older`(): Unit = runBlocking {
        val (older, younger) = storeAll(aSong(1), aSong(2))

        val kept = store.store(aSong(2), asked = songAt(1))

        assertEquals(older, kept)
        assertEquals(older.toString(), mergedInto(younger))
        assertEquals(older.toString(), thingAt(songAt(1)))
        assertEquals(older.toString(), thingAt(songAt(2)))
        assertEquals(listOf("$older Song 2"), rows("SELECT id, title FROM song"))
    }

    @Test
    fun `the one with a permanent id stays, and all that led to the other follow`() = runBlocking {
        val (first, permanent, third) = storeAll(aSong(1), aSong(2), aSong(3))
        execute("UPDATE thing SET permanent_id = 'P' WHERE id = '$third'")
        store.store(aSong(2), asked = songAt(1))

        val kept = store.store(aSong(3), asked = songAt(2))

        assertEquals(third, kept)
        assertEquals(third.toString(), mergedInto(first))
        assertEquals(third.toString(), mergedInto(permanent))
        assertEquals("null", mergedInto(third))
    }

    @Test
    fun `an edition that did not come is kept, and one that moved is on one album`() = runBlocking {
        val album = store.store(anAlbum(1, anEdition(1, 1), anEdition(2, 1)))
        store.store(anAlbum(1, anEdition(1, 1)))

        val older = """
            SELECT e.uri FROM edition e JOIN thing t ON t.id = album
            WHERE e.imported_at < t.imported_at
        """
        assertEquals(listOf(releaseAt(2)), rows(older))

        val other = store.store(anAlbum(2, anEdition(2, 1)))

        assertEquals(
            listOf("${releaseAt(1)} $album", "${releaseAt(2)} $other"),
            rows("SELECT uri, album FROM edition ORDER BY uri"),
        )
    }

    @Test
    fun `an item that cannot be stored whole leaves nothing, not even its merge`() = runBlocking {
        storeAll(anAlbum(1, anEdition(1, 1)), anAlbum(2))
        // Postgres takes no NUL, so the second edition fails after all before it was written.
        val unstorable = anEdition(3, 1).copy(title = "\u0000")
        val things = rows("SELECT * FROM thing ORDER BY id")

        assertFailsWith<SQLException> {
            store.store(anAlbum(2, anEdition(2, 1), unstorable), asked = albumAt(1))
        }

        assertEquals(things, rows("SELECT * FROM thing ORDER BY id"))
        assertEquals(listOf(releaseAt(1)), rows("SELECT uri FROM edition"))
    }

    @Test
    fun `a line-up gets a row only when it differs from the newest one`() = runBlocking {
        val ana = aMember("Ana Reed")
        val ben = aMember("Ben Hale")
        listOf(listOf(ana), listOf(ana), listOf(ben), listOf(ana), listOf(ana))
            .forEach { store.store(anArtist(1, it)) }

        assertEquals(
            listOf("Ana Reed", "Ben Hale", "Ana Reed"),
            rows("SELECT members->0->>'name' FROM lineup ORDER BY seen_at"),
        )
    }

    @Test
    fun `not even a merged thing can be deleted or get another id`() = runBlocking {
        val (_, merged) = storeAll(aSong(1), aSong(2))
        store.store(aSong(2), asked = songAt(1))

        listOf("DELETE FROM thing", "UPDATE thing SET id = gen_random_uuid()").forEach {
            val failure = assertFailsWith<SQLException> { execute("$it WHERE id = '$merged'") }
            assertContains(failure.message.orEmpty(), "never deleted and keeps its id")
        }
    }

    @Test
    fun `what is stored as json keeps the names the rows already have`() = runBlocking {
        val length = 187.seconds
        val track = Track(songAt(1), "Tide", length, "as printed")
        store.store(anArtist(1, listOf(aMember("Ana Reed")))
            .copy(links = listOf(Link("official homepage", "https://band.example"))))
        store.store(anAlbum(1, anEdition(1).copy(discs = listOf(Disc("CD", null, listOf(track))))))
        store.store(
            aSong(1).copy(
                length = length,
                madeFrom = listOf(Tie("remix", songAt(2))),
                madeInto = listOf(Tie("edit", songAt(3))),
                works = listOf(Work("https://example.org/work", "Tide", listOf("live"))),
            ),
        )

        fun stored(query: String) = Json.parseToJsonElement(rows(query).single())
        fun assertStored(expected: String, query: String) =
            assertEquals(Json.parseToJsonElement(expected), stored(query))
        assertStored(
            """[{"kind": "official homepage", "url": "https://band.example"}]""",
            "SELECT links FROM artist",
        )
        assertStored(
            """[{"uri": "${artistAt(900)}", "name": "Ana Reed", "roles": ["drums"],
                "from": "1991", "until": null, "ended": false}]""",
            "SELECT members FROM lineup",
        )
        assertStored(
            """[{"format": "CD", "title": null, "tracks": [{"songUri": "${songAt(1)}",
                "title": "Tide", "length": "PT3M7S", "artist": "as printed"}]}]""",
            "SELECT discs FROM edition",
        )
        assertStored("""["${songAt(1)}"]""", "SELECT song_uris FROM edition")
        assertStored("""[{"kind": "remix", "songUri": "${songAt(2)}"}]""",
            "SELECT made_from FROM song")
        assertStored("""[{"kind": "edit", "songUri": "${songAt(3)}"}]""",
            "SELECT made_into FROM song")
        assertStored(
            """[{"uri": "https://example.org/work", "title": "Tide", "traits": ["live"]}]""",
            "SELECT works FROM song",
        )
        assertEquals(listOf("187000"), rows("SELECT length_ms FROM song"))
    }
}
