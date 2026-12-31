package constellate.music

import constellate.framework.Importer
import constellate.framework.NotFound
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking

/** A source that answers as a test says, and has nothing at any other address. */
private class Source : Importer<MusicItem>() {
    private val answers = mutableMapOf<String, Flow<MusicItem>>()
    val asked = mutableListOf<String>()

    fun answer(uri: String, vararg items: MusicItem) = answer(uri, items.asFlow())

    fun answer(uri: String, items: Flow<MusicItem>) {
        answers[uri] = items
    }

    override fun accepts(uri: String) = true

    override fun import(uri: String): Flow<MusicItem> {
        asked += uri
        return answers[uri] ?: flow { throw NotFound(uri) }
    }
}

class ImportTest {
    private val store = emptyStore()
    private val source = Source()
    private val import = Import(listOf(source), store)

    private suspend fun importArtist(vararg items: MusicItem): String {
        source.answer(artistAt(1), anArtist(1), *items)
        source.asked.clear()
        return import.run(artistAt(1)).toString()
    }

    private fun whole() = rows("SELECT whole_at IS NOT NULL FROM artist ORDER BY name")

    @Test
    fun `importing again keeps every id and takes what changed`() = runBlocking {
        val things = "SELECT id, kind FROM thing ORDER BY id"
        val first = importArtist(anAlbum(1, anEdition(1, 1)), aSong(1))
        val before = rows(things)

        val second = importArtist(anAlbum(1, anEdition(1, 1)), aSong(1, title = "Renamed"))

        assertEquals(first, second)
        assertEquals(before, rows(things))
        assertEquals(listOf("Renamed"), rows("SELECT title FROM song"))
        assertEquals(listOf("t"), whole())
    }

    @Test
    fun `after a whole import, what did not come is asked again and found merged`() = runBlocking {
        importArtist(
            anAlbum(1, anEdition(1, 1)),
            anAlbum(2, anEdition(2, 2, 3), by = listOf(1, 9)), // a split
            anAlbum(4, anEdition(4, 1), by = listOf(9)), // a compilation by others
            aSong(1), aSong(2), aSong(3, by = 9),
        )
        val (song, album, compilation) =
            listOf(songAt(3), albumAt(1), albumAt(4)).map(::thingAt)

        // The source has merged song 3 into song 7, album 1 into 3, and album 4 into 5.
        source.answer(songAt(3), aSong(7, by = 9))
        source.answer(albumAt(1), anAlbum(3, anEdition(1, 1)))
        source.answer(albumAt(4), anAlbum(5, anEdition(4, 1), by = listOf(9)))
        // The first import to show this breaks off; its repeat still finds what was merged.
        source.answer(artistAt(1), flow {
            emit(anArtist(1))
            emit(anAlbum(2, anEdition(2, 2, 7), by = listOf(1, 9)))
            emit(aSong(7, by = 9))
            throw IOException("cut off")
        })
        assertFailsWith<IOException> { import.run(artistAt(1)) }
        importArtist(
            anAlbum(3, anEdition(1, 1)),
            anAlbum(2, anEdition(2, 2, 7), by = listOf(1, 9)),
            anAlbum(5, anEdition(4, 1), by = listOf(9)),
            aSong(1), aSong(2), aSong(7, by = 9),
        )

        assertEquals(
            listOf(artistAt(1), songAt(3), albumAt(1), albumAt(4)).sorted(),
            source.asked.sorted(),
        )
        assertEquals(song, thingAt(songAt(7)))
        assertEquals(album, thingAt(albumAt(3)))
        assertEquals(compilation, thingAt(albumAt(5)))
        assertEquals(listOf("3"), rows("SELECT count(*) FROM thing WHERE merged_into IS NOT NULL"))
    }

    @Test
    fun `what the source no longer has stays as it is`() = runBlocking {
        // Song 3 is by others: only the last whole import says that it came with this artist.
        importArtist(anAlbum(1, anEdition(1, 1, 3)), aSong(1), aSong(2), aSong(3, by = 9))

        importArtist()

        val gone = listOf(albumAt(1), songAt(1), songAt(2), songAt(3))
        assertEquals((gone + artistAt(1)).sorted(), source.asked.sorted())
        assertEquals(listOf("Album 1"), rows("SELECT title FROM album"))
        assertEquals(listOf("3"), rows("SELECT count(*) FROM song"))
        assertEquals(listOf("t"), whole())
    }

    @Test
    fun `what by others no longer comes is asked once, whether the source has it or not`() =
        runBlocking {
            source.answer(songAt(3), aSong(3, by = 9))
            importArtist(aSong(1), aSong(3, by = 9), aSong(4, by = 9))

            importArtist(aSong(1))
            assertEquals(listOf(artistAt(1), songAt(3), songAt(4)), source.asked)

            importArtist(aSong(1))
            assertEquals(listOf(artistAt(1)), source.asked)
        }

    @Test
    fun `what did not come with the last whole import, by others, is not asked`() = runBlocking {
        // Band 8 is stored while this import runs, as by one beside it.
        importArtist(anArtist(8), aSong(1))
        source.answer(songAt(5), aSong(5, by = 9))
        import.run(songAt(5))

        importArtist(aSong(1))

        assertEquals(listOf(artistAt(1)), source.asked)
    }

    @Test
    fun `a broken import keeps what came and is not whole`() = runBlocking {
        source.answer(artistAt(1), flow {
            emit(anArtist(1))
            emit(aSong(1))
            throw IOException("cut off")
        })

        assertFailsWith<IOException> { import.run(artistAt(1)) }

        assertEquals(listOf("artist", "song"), rows("SELECT kind FROM thing ORDER BY kind"))
        assertEquals(listOf("f"), whole())
    }

    @Test
    fun `an old address in any form is kept in its one form, and leads to the artist`() =
        runBlocking {
            val old = importArtist()
            val asked = artistAt(1).replace("https://", "http://www.") + "/relationships"
            source.answer(asked, anArtist(2), aSong(1, by = 2))

            val renamed = import.run(asked)

            assertEquals(old, renamed.toString())
            assertEquals(old, thingAt(artistAt(2)))
            assertEquals(listOf("2"), rows("SELECT count(*) FROM address WHERE thing = '$old'"))
        }

    @Test
    fun `a Spotify address is not stored`() = runBlocking {
        val spotify = "https://open.spotify.com/artist/InventedArtist00000001"
        source.answer(spotify, anArtist(1))

        import.run(spotify)

        assertEquals(listOf(artistAt(1)), rows("SELECT uri FROM address"))
    }
}
