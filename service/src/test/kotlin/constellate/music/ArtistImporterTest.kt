package constellate.music

import constellate.framework.NotFound
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodedPath
import io.ktor.http.headersOf
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

private val HERONS = listOf(
    member(ANA, "Ana Reed", "lead vocals", "original", begin = "1991"),
    member(ANA, "Ana Reed", "guitar", "original", begin = "1991"),
    member(
        BEN, "Ben Hale", "drums", "task",
        begin = "2001-05-20", values = mapOf("task" to "leader"),
    ),
    member(BEN, "Ben Hale", "drums", begin = "1991", end = "1994"),
    member(OTHER, "The Tin Choir", direction = "forward"),
    member(OTHER, "The Tin Choir", type = "tribute"),
    page("official homepage", "https://herons.example"),
    page("free streaming", SPOTIFY),
    page("social network", "https://old.herons.example", ended = true),
)

/** MusicBrainz where no artist has a release or song; [answer] replies to every other request. */
private fun TestScope.withoutReleases(answer: MockRequestHandler) = FakeMusicBrainz(this) {
    when (it.url.encodedPath) {
        "/ws/2/release" -> respond(releases())
        "/ws/2/recording" -> respond(recordings())
        else -> answer(it)
    }
}

class ArtistImporterTest {
    private suspend fun TestScope.importing(answer: String) =
        withoutReleases { respond(answer) }.import()

    @Test
    fun `a band comes with its members, one entry a period, and its pages in use`() = runTest {
        val expected = Artist(
            uri = address(BAND),
            name = "The Paper Herons",
            disambiguation = "invented trio",
            kind = "Group",
            country = "NZ",
            origin = "Invented Harbour",
            from = "1991-03",
            until = null,
            ended = false,
            members = listOf(
                Member(
                    address(ANA), "Ana Reed", listOf("guitar", "lead vocals", "original"),
                    "1991", null, false,
                ),
                Member(address(BEN), "Ben Hale", listOf("drums"), "1991", "1994", true),
                Member(address(BEN), "Ben Hale", listOf("drums", "leader"), "2001-05-20", null, false),
            ),
            links = listOf(
                Link("official homepage", "https://herons.example"),
                Link("free streaming", SPOTIFY),
            ),
        )

        assertEquals(expected, importing(artist(HERONS)))
    }

    @Test
    fun `the order of an answer does not change the item`() = runTest {
        assertEquals(importing(artist(HERONS)), importing(artist(HERONS.reversed())))
    }

    @Test
    fun `what MusicBrainz does not know is missing, a date from its first unknown part on`() =
        runTest {
            val answer = artist(
                listOf(member(ANA, "Ana Reed", begin = "1994-05-??", end = "????-05-20")),
                type = null,
                country = null,
                origin = null,
                disambiguation = "",
                begin = "????-05-20",
                end = "1994-??-20",
            )

            val expected = Artist(
                address(BAND), "The Paper Herons", null, null, null, null, null, "1994", true,
                listOf(Member(address(ANA), "Ana Reed", emptyList(), "1994-05", null, true)),
                emptyList(),
            )
            assertEquals(expected, importing(answer))
        }

    @Test
    fun `an old id leads to the current address, with a request that says who asks`() = runTest {
        val musicBrainz = withoutReleases {
            val moved = headersOf(HttpHeaders.Location, "https://musicbrainz.org/ws/2/artist/$BAND")
            respond(artist(), HttpStatusCode.MovedPermanently, moved)
        }

        assertEquals(address(BAND), musicBrainz.import(address(OTHER)).uri)

        val request = musicBrainz.requests.first()
        assertEquals(
            "https://musicbrainz.org/ws/2/artist/$OTHER?inc=url-rels+artist-rels&fmt=json",
            request.url.toString(),
        )
        assertEquals(
            "constellate-music/0.1 (https://github.com/Atomtomate/constellate-music)",
            request.headers[HttpHeaders.UserAgent],
        )
    }

    @Test
    fun `a Spotify link leads to its artist, asked for in its plain form`() = runTest {
        val musicBrainz = withoutReleases {
            respond(if (it.url.encodedPath == "/ws/2/url") linked(BAND, BAND) else artist())
        }
        val asked = "https://open.spotify.com/intl-de/artist/InventedArtist00000001?si=x"

        assertEquals(address(BAND), musicBrainz.import(asked).uri)

        assertEquals(SPOTIFY, musicBrainz.requests.first().url.parameters["resource"])
        assertEquals(List(4) { 1.seconds }, musicBrainz.pauses)
    }

    @Test
    fun `a Spotify link that MusicBrainz does not know is NotFound`() = runTest {
        val musicBrainz = FakeMusicBrainz(this) { unknown() }

        assertEquals(SPOTIFY, assertFailsWith<NotFound> { musicBrainz.import(SPOTIFY) }.uri)
    }

    @Test
    fun `a Spotify link of two artists is a failure that names both`() = runTest {
        val musicBrainz = FakeMusicBrainz(this) { respond(linked(BAND, OTHER)) }

        val failure = assertFailsWith<IllegalStateException> { musicBrainz.import(SPOTIFY) }

        assertContains(failure.message!!, address(BAND))
        assertContains(failure.message!!, address(OTHER))
    }

    @Test
    fun `a linked artist that is not there is a failure, not NotFound`() = runTest {
        val musicBrainz = FakeMusicBrainz(this) {
            if (it.url.encodedPath == "/ws/2/url") respond(linked(BAND)) else unknown()
        }

        assertFailsWith<IllegalStateException> { musicBrainz.import(SPOTIFY) }
    }

    @Test
    fun `a 404 on the address asked is NotFound, at once`() = runTest {
        val musicBrainz = FakeMusicBrainz(this) { unknown() }

        assertFailsWith<NotFound> { musicBrainz.import() }

        assertEquals(1, musicBrainz.requests.size)
    }

    @Test
    fun `a busy MusicBrainz is asked again`() = runTest {
        var tries = 0
        val musicBrainz = FakeMusicBrainz(this) {
            if (++tries < 3) busy() else respond(artist())
        }

        assertEquals(Uuid.parse(BAND), musicBrainz.client.artist(Uuid.parse(BAND))?.id)
    }

    @Test
    fun `after ten busy tries with pauses of up to half a minute the import fails`() = runTest {
        val musicBrainz = FakeMusicBrainz(this) { busy() }

        assertFailsWith<IllegalStateException> { musicBrainz.import() }

        assertEquals(10, musicBrainz.requests.size)
        // The first is the pace, the others are between the tries.
        val seconds = listOf(1, 1, 2, 4, 8, 16, 30, 30, 30, 30)
        assertEquals(seconds.map { it.seconds }, musicBrainz.pauses)
    }

    @Test
    fun `a try that runs out of time is repeated, and in the end fails without cancelling`() =
        runTest {
            var tries = 0
            val musicBrainz = FakeMusicBrainz(this) {
                tries++
                delay(1.hours)
                respond(artist())
            }

            assertFailsWith<IOException> { musicBrainz.import() }

            assertEquals(10, tries)
        }

    @OptIn(ExperimentalCoroutinesApi::class) // the test's clock
    @Test
    fun `requests are a second apart, also when two are wanted at once`() = runTest {
        val times = mutableListOf<Long>()
        val musicBrainz = FakeMusicBrainz(this) {
            times += testScheduler.currentTime
            respond(artist())
        }

        List(2) { async { musicBrainz.client.artist(Uuid.parse(BAND)) } }.awaitAll()

        assertEquals(listOf(1000L, 2000L), times)
    }

    @Test
    fun `it accepts an artist's address at MusicBrainz or Spotify, and no other`() = runTest {
        val musicBrainz = FakeMusicBrainz(this) { unknown() }
        val accepted = listOf(
            address(BAND),
            "http://www.musicbrainz.org/artist/$BAND/",
            "https://beta.musicbrainz.org/artist/$BAND/releases?page=2",
            "spotify:artist:InventedArtist00000001",
            SPOTIFY,
            "http://open.spotify.com/intl-pt/artist/InventedArtist00000001/?si=x",
        )
        val refused = listOf(
            address("not-an-id"),
            address(BAND) + "0",
            "https://musicbrainz.org/release/$BAND",
            "https://musicbrainz.example/artist/$BAND",
            "spotify:album:InventedArtist00000001",
            "https://open.spotify.com/artist/TooShort",
        )

        accepted.forEach { assertTrue(musicBrainz.importer.accepts(it), it) }
        refused.forEach { assertFalse(musicBrainz.importer.accepts(it), it) }
        assertFailsWith<IllegalArgumentException> { musicBrainz.import(refused.first()) }
        assertEquals(0, musicBrainz.requests.size)
    }
}
