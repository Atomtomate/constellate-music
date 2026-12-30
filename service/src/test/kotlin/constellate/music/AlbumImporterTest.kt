package constellate.music

import constellate.framework.NotFound
import io.ktor.client.engine.mock.respond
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

private fun page(kind: String, id: String) = "https://musicbrainz.org/$kind/$id"

class AlbumImporterTest {
    private fun TestScope.answering(answer: String) = FakeMusicBrainz(this) { respond(answer) }

    /** An artist with the releases [theirs]; [whole] holds albums asked for by themselves. */
    private fun TestScope.holding(
        theirs: String,
        counts: Map<String, Int>,
        whole: Map<String, String> = emptyMap(),
    ) = FakeMusicBrainz(this) {
        val asked = it.url.parameters
        val answer = when {
            it.url.encodedPath == "/ws/2/recording" -> recordings()
            "query" in asked.names() -> counts(counts)
            "artist" in asked.names() -> theirs
            "release-group" in asked.names() -> whole.getValue(asked["release-group"]!!)
            else -> artist()
        }
        respond(answer)
    }

    private suspend fun FakeMusicBrainz.albumsOfArtist() =
        importer.import(address(BAND)).toList().filterIsInstance<Album>()

    private suspend fun FakeMusicBrainz.album(id: String = ALBUM) =
        albums.import(page("release-group", id)).toList().filterIsInstance<Album>().single()

    private suspend fun TestScope.importing(vararg releases: String) =
        answering(releases(*releases)).album()

    @Test
    fun `an album in several editions over two pages becomes one, its editions by date`() =
        runTest {
            val discs = listOf(
                medium(listOf(track(SONG, "Tide"), track(BEN, "Ebb (live)"))),
                medium(listOf(track(ANA, "Silt")), format = "DVD-Video", title = "On stage"),
            )
            val reissue = release(
                REISSUE, "Low Water Again", date = "2003", country = "AU",
                disambiguation = "remastered", media = discs,
            )
            val musicBrainz = FakeMusicBrainz(this) {
                val first = it.url.parameters["offset"] == "0"
                val page = if (first) arrayOf(reissue, release()) else arrayOf(release(TAPE))
                respond(releases(*page, count = 3))
            }
            fun played(song: String, title: String) =
                Track(page("recording", song), title, null, "The Paper Herons")
            val tide = listOf(Disc("CD", null, listOf(played(SONG, "Tide"))))
            fun pressed(id: String) = Edition(
                page("release", id), "Low Water", null, "1993-04-02", "NZ", "Official", tide,
            )
            val again = Edition(
                page("release", REISSUE), "Low Water Again", "remastered", "2003", "AU",
                "Official",
                listOf(
                    Disc("CD", null, listOf(played(SONG, "Tide"), played(BEN, "Ebb (live)"))),
                    Disc("DVD-Video", "On stage", listOf(played(ANA, "Silt"))),
                ),
            )
            val expected = Album(
                page("release-group", ALBUM), "Low Water", null, "The Paper Herons",
                listOf(page("artist", BAND)), "Album", emptyList(), "1993-04-02",
                listOf(pressed(PRESSING), pressed(TAPE), again),
            )

            assertEquals(expected, musicBrainz.album())

            val asked = "https://musicbrainz.org/ws/2/release?release-group=$ALBUM" +
                "&inc=recordings+release-groups+media+recording-level-rels+artist-credits+isrcs" +
                "+work-rels+recording-rels&limit=100"
            assertEquals(
                listOf("$asked&offset=0&fmt=json", "$asked&offset=2&fmt=json"),
                musicBrainz.requests.map { it.url.toString() },
            )
        }

    @Test
    fun `the order of an answer does not change the item`() = runTest {
        val one = group(traits = listOf("Live", "Remix"))
        val other = group(traits = listOf("Remix", "Live"))

        assertEquals(
            importing(release(PRESSING, album = one), release(TAPE, album = one)),
            importing(release(TAPE, album = other), release(PRESSING, album = other)),
        )
    }

    @Test
    fun `the track before the first and the data tracks behind the last are in the list`() =
        runTest {
            val disc = medium(
                listOf(track(SONG, "Tide")),
                pregap = track(ANA, "Hum"),
                data = listOf(track(BEN, "Film")),
            )

            val album = importing(release(media = listOf(disc)))

            val titles = album.editions.single().discs.single().tracks.map { it.title }
            assertEquals(listOf("Hum", "Tide", "Film"), titles)
        }

    @Test
    fun `a track keeps its own length and artist`() = runTest {
        val song = recording(length = 201_000)
        val here = track(
            SONG, "Tide", song, length = 190_000, credit = listOf(credited(ANA, "A. Reed")),
        )

        val album = importing(release(media = listOf(medium(listOf(here)))))

        val expected = Track(page("recording", SONG), "Tide", 190.seconds, "A. Reed")
        assertEquals(expected, album.editions.single().discs.single().tracks.single())
    }

    @Test
    fun `what MusicBrainz leaves out, empties or nulls is missing`() = runTest {
        val bare = """{
            "id": "$PRESSING", "title": "Low Water", "disambiguation": "", "status": null,
            "release-group": {
                "id": "$ALBUM", "title": "Low Water", "disambiguation": "",
                "primary-type": null, "secondary-types": [],
                "artist-credit": [${credited(BAND, "The Paper Herons")}]
            },
            "media": [{"format": null, "title": ""}]
        }"""
        val emptied = release(
            TAPE, date = "", country = null, status = null,
            album = group(released = "", kind = null), media = emptyList(),
        )
        fun unknown(id: String, discs: List<Disc>) =
            Edition(page("release", id), "Low Water", null, null, null, null, discs)

        val album = importing(bare, emptied)

        assertEquals(null, album.kind)
        assertEquals(null, album.released)
        val bareDisc = Disc(null, null, emptyList())
        assertEquals(
            listOf(unknown(PRESSING, listOf(bareDisc)), unknown(TAPE, emptyList())),
            album.editions,
        )
    }

    @Test
    fun `a bootleg comes, and a release without a status, each marked`() = runTest {
        val album = importing(
            release(PRESSING, status = "Bootleg"),
            release(TAPE, status = null),
        )

        assertEquals(listOf("Bootleg", null), album.editions.map { it.status })
    }

    @Test
    fun `an album without any release is a failure`() = runTest {
        val musicBrainz = answering(releases())

        assertFailsWith<IllegalStateException> { musicBrainz.album() }
    }

    @Test
    fun `fewer releases than counted is a failure, after the artist has come`() = runTest {
        val musicBrainz = FakeMusicBrainz(this) {
            val offset = it.url.parameters["offset"]
            when {
                offset == null -> respond(artist())
                offset == "0" -> respond(releases(release(), count = 2))
                else -> respond(releases(count = 2))
            }
        }
        val came = mutableListOf<MusicItem>()

        assertFailsWith<IllegalStateException> {
            musicBrainz.importer.import(address(BAND)).collect { came += it }
        }

        assertEquals(listOf(address(BAND)), came.map { it.uri })
        assertEquals(3, musicBrainz.requests.size)
    }

    @Test
    fun `a release that comes twice is a failure, as another was passed over`() = runTest {
        val musicBrainz = answering(releases(release(), release(), count = 2))

        assertFailsWith<IllegalStateException> { musicBrainz.album() }
    }

    @Test
    fun `an old id leads to the current address`() = runTest {
        val musicBrainz = answering(releases(release()))

        val album = musicBrainz.album(OTHER)

        assertEquals(page("release-group", ALBUM), album.uri)
    }

    @Test
    fun `a 404 is NotFound`() = runTest {
        val musicBrainz = FakeMusicBrainz(this) { unknown() }

        val failure = assertFailsWith<NotFound> { musicBrainz.album() }

        assertEquals(page("release-group", ALBUM), failure.uri)
    }

    @Test
    fun `a 404 on a later page is a failure, not an album that is not there`() = runTest {
        val musicBrainz = FakeMusicBrainz(this) {
            val first = it.url.parameters["offset"] == "0"
            if (first) respond(releases(release(), count = 2)) else unknown()
        }

        assertFailsWith<IllegalStateException> { musicBrainz.album() }
    }

    @Test
    fun `several artists come with the name as printed`() = runTest {
        val credit = listOf(
            credited(BAND, "Paper Herons", " feat. "),
            credited(ANA, "A. Reed"),
        )

        val album = importing(release(album = group(credit = credit)))

        assertEquals("Paper Herons feat. A. Reed", album.artist)
        assertEquals(listOf(page("artist", BAND), page("artist", ANA)), album.artistUris)
    }

    @Test
    fun `an artist import brings the artist, then the albums by date, undated ones last`() =
        runTest {
            val undated = group(SONG, "Sketches", released = "")
            val single = group(OTHER, "Ebb", released = "1992", kind = "Single")
            val found = releases(
                release(TAPE, album = undated),
                release(PRESSING),
                release(REISSUE, album = single),
            )
            val musicBrainz = holding(found, mapOf(ALBUM to 1, OTHER to 1, SONG to 1))

            val came = musicBrainz.importer.import(address(OTHER)).toList()

            assertEquals(
                listOf(
                    address(BAND), page("release-group", OTHER), page("release-group", ALBUM),
                    page("release-group", SONG), page("recording", SONG),
                ),
                came.map { it.uri },
            )
            // The artist's current id, not the old one that was asked.
            assertEquals(BAND, musicBrainz.requests[1].url.parameters["artist"])
        }

    @Test
    fun `an album of another artist comes complete, a complete one is not asked again`() = runTest {
        val theirs = group(OTHER, "Choirs", credit = listOf(credited(ANA, "The Tin Choir")))
        val here = release(TAPE, album = theirs)
        val musicBrainz = holding(
            releases(release(), here),
            mapOf(ALBUM to 1, OTHER to 2),
            mapOf(OTHER to releases(here, release(REISSUE, album = theirs))),
        )

        val editions = musicBrainz.albumsOfArtist().map { it.editions.size }

        assertEquals(listOf(2, 1), editions)
        val alone = musicBrainz.requests.mapNotNull { it.url.parameters["release-group"] }
        assertEquals(listOf(OTHER), alone)
    }

    @Test
    fun `an album the search does not know is asked for by itself`() = runTest {
        val whole = mapOf(ALBUM to releases(release(), release(TAPE)))
        val musicBrainz = holding(releases(release()), emptyMap(), whole)

        assertEquals(2, musicBrainz.albumsOfArtist().single().editions.size)
    }

    @Test
    fun `an album without any release by itself is a failure of the artist's import`() = runTest {
        val whole = mapOf(ALBUM to releases())
        val musicBrainz = holding(releases(release()), emptyMap(), whole)

        val failure = assertFailsWith<IllegalStateException> { musicBrainz.albumsOfArtist() }

        val missing = "MusicBrainz has no release of ${page("release-group", ALBUM)}"
        assertEquals(missing, failure.message)
    }

    @Test
    fun `more than 100 albums are searched for in two requests`() = runTest {
        val ids = (100..200).map { "00000000-0000-4000-8000-000000000$it" }
        val theirs = ids.map { release(it, album = group(it)) }.toTypedArray()
        val musicBrainz = holding(releases(*theirs), ids.associateWith { 1 })

        assertEquals(101, musicBrainz.albumsOfArtist().size)

        val searched = musicBrainz.requests.mapNotNull { it.url.parameters["query"] }
        val chunks = searched.map { it.removeSurrounding("rgid:(", ")").split(" OR ") }
        assertEquals(listOf(ids.take(100), ids.drop(100)), chunks)
    }

    @Test
    fun `a count that changes between pages is a failure`() = runTest {
        val musicBrainz = FakeMusicBrainz(this) {
            val first = it.url.parameters["offset"] == "0"
            val count = if (first) 3 else 2
            respond(releases(release(if (first) PRESSING else TAPE), count = count))
        }

        val failure = assertFailsWith<IllegalStateException> { musicBrainz.album() }

        val changed = "MusicBrainz counted 3 releases of release-group $ALBUM, then 2"
        assertEquals(changed, failure.message)
    }

    @Test
    fun `it accepts an album's address at MusicBrainz, and no other`() = runTest {
        val musicBrainz = answering(releases())
        val accepted = listOf(
            page("release-group", ALBUM),
            "http://www.musicbrainz.org/release-group/$ALBUM/",
            "https://beta.musicbrainz.org/release-group/$ALBUM/details?page=2",
        )
        val refused = listOf(
            page("release-group", "not-an-id"),
            page("release", ALBUM),
            page("artist", ALBUM),
            "https://musicbrainz.example/release-group/$ALBUM",
        )

        accepted.forEach { assertTrue(musicBrainz.albums.accepts(it), it) }
        refused.forEach { assertFalse(musicBrainz.albums.accepts(it), it) }
        assertFailsWith<IllegalArgumentException> {
            musicBrainz.albums.import(refused.first()).single()
        }
        assertEquals(0, musicBrainz.requests.size)
    }
}
