package constellate.music

import constellate.framework.NotFound
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodedPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

private fun at(kind: String, id: String) = "https://musicbrainz.org/$kind/$id"

class SongImporterTest {
    private suspend fun TestScope.importing(answer: String) =
        FakeMusicBrainz(this) { respond(answer) }
            .songs.import(at("recording", SONG)).single() as Song

    /** An artist with the releases [theirs]; [list] replies to the question for their songs. */
    private fun TestScope.holding(theirs: String, list: MockRequestHandler) =
        FakeMusicBrainz(this) {
            when (it.url.encodedPath) {
                "/ws/2/release" -> respond(theirs)
                "/ws/2/release-group" -> respond(counts(mapOf(ALBUM to 1, OTHER to 1)))
                "/ws/2/recording" -> list(it)
                else -> respond(artist())
            }
        }

    @Test
    fun `a song comes with all its fields, its lists sorted`() = runTest {
        val answer = recording(
            disambiguation = "single version", length = 201_000, released = "1993-04-??",
            isrcs = listOf("XX0000000002", "XX0000000001"),
            relations = listOf(
                tie("samples material", BEN),
                tie("edit", ANA),
                tie("edit", ANA),
                tie("remix", BEN, "backward"),
                composition(OTHER, "Tides", "cover"),
            ),
        )
        val musicBrainz = FakeMusicBrainz(this) { respond(answer) }

        val song = musicBrainz.songs.import(at("recording", SONG)).single()

        val expected = Song(
            at("recording", SONG), "Tide", "single version", "The Paper Herons",
            listOf(at("artist", BAND)), 201.seconds, false, "1993-04",
            listOf("XX0000000001", "XX0000000002"),
            listOf(
                Tie("edit", at("recording", ANA)),
                Tie("samples material", at("recording", BEN)),
            ),
            listOf(Tie("remix", at("recording", BEN))),
            listOf(Work(at("work", OTHER), "Tides", listOf("cover"))),
        )
        assertEquals(expected, song)
        assertEquals(
            "https://musicbrainz.org/ws/2/recording/$SONG" +
                "?inc=artist-credits+isrcs+work-rels+recording-rels&fmt=json",
            musicBrainz.requests.single().url.toString(),
        )
    }

    @Test
    fun `a song with nothing but a title comes`() = runTest {
        val bare = """{
            "id": "$SONG", "title": "Tide", "disambiguation": "",
            "artist-credit": [${credited(BAND, "The Paper Herons")}]
        }"""

        val expected = Song(
            at("recording", SONG), "Tide", null, "The Paper Herons", listOf(at("artist", BAND)),
            null, false, null, emptyList(), emptyList(), emptyList(), emptyList(),
        )
        assertEquals(expected, importing(bare))
    }

    @Test
    fun `a video is marked as one`() = runTest {
        assertTrue(importing(recording(video = true)).video)
    }

    @Test
    fun `a remix names its original, and the original names the remix`() = runTest {
        val remix = importing(recording(OTHER, relations = listOf(tie("remix", SONG))))
        val original = importing(recording(relations = listOf(tie("remix", OTHER, "backward"))))

        assertEquals(listOf(Tie("remix", at("recording", SONG))), remix.madeFrom)
        assertEquals(emptyList(), remix.madeInto)
        assertEquals(emptyList(), original.madeFrom)
        assertEquals(listOf(Tie("remix", at("recording", OTHER))), original.madeInto)
    }

    @Test
    fun `which way leads to the original depends on the kind of the tie`() = runTest {
        val forward = listOf(
            "edit", "remaster", "compilation", "DJ-mix", "remix", "samples material", "mashes up",
        )
        val backward = listOf(
            "a cappella", "instrumental", "karaoke", "music video", "commentary",
            "first track release",
        )
        val ties = (forward + backward).flatMap {
            listOf(tie(it, ANA, "forward"), tie(it, BEN, "backward"))
        }

        val song = importing(recording(relations = ties))

        val ana = at("recording", ANA)
        val ben = at("recording", BEN)
        val from = forward.map { Tie(it, ana) } + backward.map { Tie(it, ben) }
        val into = forward.map { Tie(it, ben) } + backward.map { Tie(it, ana) }
        assertEquals(from.toSet(), song.madeFrom.toSet())
        assertEquals(into.toSet(), song.madeInto.toSet())
    }

    @Test
    fun `a kind of tie that is not known is a failure`() = runTest {
        val answer = recording(relations = listOf(tie("medley", ANA)))

        val failure = assertFailsWith<IllegalStateException> { importing(answer) }

        val unknown = "Unknown kind of tie 'medley' of ${at("recording", SONG)}"
        assertEquals(unknown, failure.message)
    }

    @Test
    fun `a guest stays behind the artist who is printed first`() = runTest {
        val credit = listOf(credited(BEN, "B", " feat. "), credited(ANA, "A"))

        val song = importing(recording(credit = credit))

        assertEquals("B feat. A", song.artist)
        assertEquals(listOf(at("artist", BEN), at("artist", ANA)), song.artistUris)
    }

    @Test
    fun `each work comes once, with all its marks`() = runTest {
        val works = listOf(
            composition(BEN, "Ebb", "live"),
            composition(ANA, "Silt"),
            composition(BEN, "Ebb", "live", "cover"),
        )

        val song = importing(recording(relations = works))

        val expected = listOf(
            Work(at("work", ANA), "Silt", emptyList()),
            Work(at("work", BEN), "Ebb", listOf("cover", "live")),
        )
        assertEquals(expected, song.works)
    }

    @Test
    fun `an old id of a song leads to the current address`() = runTest {
        val musicBrainz = FakeMusicBrainz(this) {
            respond(recording(), HttpStatusCode.MovedPermanently)
        }

        val song = musicBrainz.songs.import(at("recording", OTHER)).single()

        assertEquals(at("recording", SONG), song.uri)
    }

    @Test
    fun `a song that is not there is NotFound`() = runTest {
        val musicBrainz = FakeMusicBrainz(this) { unknown() }

        val failure = assertFailsWith<NotFound> {
            musicBrainz.songs.import(at("recording", SONG)).single()
        }

        assertEquals("Nothing at ${at("recording", SONG)}", failure.message)
    }

    @Test
    fun `it accepts a song's address at MusicBrainz, and no other`() = runTest {
        val musicBrainz = FakeMusicBrainz(this) { unknown() }
        val accepted = listOf(
            at("recording", SONG),
            "http://beta.musicbrainz.org/recording/$SONG/details?page=2",
        )
        val refused = listOf(at("work", SONG), at("recording", "not-an-id"))

        accepted.forEach { assertTrue(musicBrainz.songs.accepts(it), it) }
        refused.forEach { assertFalse(musicBrainz.songs.accepts(it), it) }
        val failure = assertFailsWith<IllegalArgumentException> {
            musicBrainz.songs.import(refused.first()).single()
        }
        assertEquals("Not a song's address: ${refused.first()}", failure.message)
        assertEquals(0, musicBrainz.requests.size)
    }

    @Test
    fun `an album import brings the album, then each of its songs once`() = runTest {
        val choir = recording(ANA, "Hymn", listOf(credited(OTHER, "The Tin Choir")))
        val later = medium(
            listOf(track(BEN, "Ebb"), track(SONG, "Tide"), track(ANA, "Hymn", choir)),
        )
        val first = medium(listOf(track(SONG, "Tide"), track(BEN, "Ebb")))
        val answer = releases(
            release(REISSUE, date = "2003", media = listOf(later)),
            release(media = listOf(first)),
        )
        val musicBrainz = FakeMusicBrainz(this) { respond(answer) }

        val came = musicBrainz.albums.import(at("release-group", ALBUM)).toList()

        val songs = listOf(SONG, BEN, ANA).map { at("recording", it) }
        assertEquals(listOf(at("release-group", ALBUM)) + songs, came.map { it.uri })
        assertEquals("The Tin Choir", (came.last() as Song).artist)
    }

    @Test
    fun `an artist import brings the songs of the albums, then the others by address`() = runTest {
        val earlier = medium(listOf(track(BEN, "Ebb"), track(SONG, "Tide")))
        val single = group(OTHER, "Ebb", released = "1992")
        val found = releases(release(), release(TAPE, album = single, media = listOf(earlier)))
        val musicBrainz = holding(found) {
            val page = if (it.url.parameters["offset"] == "0") {
                arrayOf(recording(TAPE), recording(SONG))
            } else {
                arrayOf(recording(REISSUE), recording(PRESSING))
            }
            respond(recordings(*page, count = 4))
        }

        val came = musicBrainz.importer.import(address(BAND)).toList()

        val albums = listOf(OTHER, ALBUM).map { at("release-group", it) }
        val songs = listOf(BEN, SONG, PRESSING, REISSUE, TAPE).map { at("recording", it) }
        assertEquals(listOf(address(BAND)) + albums + songs, came.map { it.uri })
        val asked = "https://musicbrainz.org/ws/2/recording?artist=$BAND" +
            "&inc=artist-credits+isrcs+work-rels+recording-rels&limit=100"
        assertEquals(
            listOf("$asked&offset=0&fmt=json", "$asked&offset=2&fmt=json"),
            musicBrainz.requests.takeLast(2).map { it.url.toString() },
        )
    }

    @Test
    fun `a list of songs that is not there is a failure`() = runTest {
        val musicBrainz = holding(releases()) { unknown() }

        val failure = assertFailsWith<IllegalStateException> {
            musicBrainz.importer.import(address(BAND)).toList()
        }

        val missing = "MusicBrainz has no list of the recordings of artist $BAND"
        assertEquals(missing, failure.message)
    }
}
