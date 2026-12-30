package constellate.music

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import kotlin.time.Duration
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

// Everyone here is invented, their ids and links too.
const val BAND = "00000000-0000-4000-8000-000000000001"
const val OTHER = "00000000-0000-4000-8000-000000000002"
const val ANA = "00000000-0000-4000-8000-000000000003"
const val BEN = "00000000-0000-4000-8000-000000000004"
const val ALBUM = "00000000-0000-4000-8000-000000000005"
const val PRESSING = "00000000-0000-4000-8000-000000000006"
const val REISSUE = "00000000-0000-4000-8000-000000000007"
const val TAPE = "00000000-0000-4000-8000-000000000008"
const val SONG = "00000000-0000-4000-8000-000000000009"
const val SPOTIFY = "https://open.spotify.com/artist/InventedArtist00000001"

fun address(id: String) = "https://musicbrainz.org/artist/$id"

/** MusicBrainz and the clock of one test: [answer] replies, and no wait takes real time. */
class FakeMusicBrainz(test: TestScope, answer: MockRequestHandler) {
    val requests = mutableListOf<HttpRequestData>()
    val pauses = mutableListOf<Duration>()
    private val engine = MockEngine.create {
        dispatcher = StandardTestDispatcher(test.testScheduler)
        addHandler {
            requests += it
            answer(it)
        }
    }
    val client = MusicBrainz(engine) {
        pauses += it
        delay(it)
    }
    val importer = ArtistImporter(client)
    val albums = AlbumImporter(client)
    val songs = SongImporter(client)

    suspend fun import(uri: String = address(BAND)) = importer.import(uri).single()
}

fun MockRequestHandleScope.busy() = respond("", HttpStatusCode.ServiceUnavailable)

fun MockRequestHandleScope.unknown() =
    respond("""{"error":"Not Found"}""", HttpStatusCode.NotFound)

private fun quoted(value: String?) = value?.let { "\"$it\"" } ?: "null"

fun artist(
    relations: List<String> = emptyList(),
    type: String? = "Group",
    country: String? = "NZ",
    origin: String? = "Invented Harbour",
    disambiguation: String = "invented trio",
    begin: String? = "1991-03",
    end: String? = null,
) = """{
    "id": "$BAND", "name": "The Paper Herons", "sort-name": "Paper Herons, The",
    "disambiguation": "$disambiguation", "type": ${quoted(type)}, "country": ${quoted(country)},
    "begin-area": ${origin?.let { """{"name": "$it"}""" }},
    "life-span": {"begin": ${quoted(begin)}, "end": ${quoted(end)}, "ended": ${end != null}},
    "relations": $relations
}"""

private fun relation(
    type: String,
    target: String,
    direction: String = "forward",
    begin: String? = null,
    end: String? = null,
    ended: Boolean = end != null,
    roles: List<String> = emptyList(),
    values: Map<String, String> = emptyMap(),
) = """{
    "type": "$type", "direction": "$direction", "begin": ${quoted(begin)}, "end": ${quoted(end)},
    "ended": $ended, "attributes": ${roles.map(::quoted)},
    "attribute-values": {${values.entries.joinToString { """"${it.key}": "${it.value}"""" }}},
    $target
}"""

fun member(
    id: String,
    name: String,
    vararg roles: String,
    begin: String? = null,
    end: String? = null,
    direction: String = "backward",
    type: String = "member of band",
    values: Map<String, String> = emptyMap(),
) = relation(
    type,
    """"target-type": "artist", "artist": {"id": "$id", "name": "$name"}""",
    direction,
    begin,
    end,
    roles = roles.toList(),
    values = values,
)

fun page(type: String, url: String, ended: Boolean = false) =
    relation(type, """"target-type": "url", "url": {"resource": "$url"}""", ended = ended)

/** The answer to the question whose page a link is on: one relation per artist and kind. */
fun linked(vararg ids: String) = """{"resource": "$SPOTIFY", "relations": ${
    ids.map { member(it, "Someone", type = "free streaming") }
}}"""

/** A page of releases, of [count] in all. */
fun releases(vararg releases: String, count: Int = releases.size) =
    """{"release-count": $count, "release-offset": 0, "releases": ${releases.toList()}}"""

/** The search's answer: how many releases each album has. */
fun counts(albums: Map<String, Int>) = """{"release-groups": ${
    albums.map { """{"id": "${it.key}", "count": ${it.value}}""" }
}}"""

fun release(
    id: String = PRESSING,
    title: String = "Low Water",
    date: String = "1993-04-02",
    country: String? = "NZ",
    status: String? = "Official",
    disambiguation: String = "",
    album: String = group(),
    media: List<String> = listOf(medium(listOf(track(SONG, "Tide")))),
) = """{
    "id": "$id", "title": "$title", "disambiguation": "$disambiguation", "date": "$date",
    "country": ${quoted(country)}, "status": ${quoted(status)}, "release-group": $album,
    "media": $media
}"""

/** A release group, which is an album; [credit] is who it is by. */
fun group(
    id: String = ALBUM,
    title: String = "Low Water",
    released: String = "1993-04-02",
    kind: String? = "Album",
    traits: List<String> = emptyList(),
    disambiguation: String = "",
    credit: List<String> = listOf(credited(BAND, "The Paper Herons")),
) = """{
    "id": "$id", "title": "$title", "disambiguation": "$disambiguation",
    "primary-type": ${quoted(kind)}, "secondary-types": ${traits.map(::quoted)},
    "first-release-date": "$released", "artist-credit": $credit
}"""

fun credited(id: String, name: String, joinphrase: String = "") = """{
    "name": "$name", "joinphrase": "$joinphrase", "artist": {"id": "$id", "name": "Elsewise"}
}"""

fun medium(
    tracks: List<String>,
    format: String? = "CD",
    title: String = "",
    pregap: String? = null,
    data: List<String> = emptyList(),
) = """{
    "format": ${quoted(format)}, "title": "$title", "tracks": $tracks, "data-tracks": $data
    ${pregap?.let { """, "pregap": $it""" }.orEmpty()}
}"""

fun track(
    song: String,
    title: String,
    recording: String = recording(song, title),
    length: Long? = null,
    credit: List<String> = listOf(credited(BAND, "The Paper Herons")),
) = """{"title": "$title", "length": $length, "artist-credit": $credit, "recording": $recording}"""

fun recording(
    id: String = SONG,
    title: String = "Tide",
    credit: List<String> = listOf(credited(BAND, "The Paper Herons")),
    disambiguation: String = "",
    length: Long? = null,
    video: Boolean = false,
    released: String? = null,
    isrcs: List<String> = emptyList(),
    relations: List<String> = emptyList(),
) = """{
    "id": "$id", "title": "$title", "disambiguation": "$disambiguation", "length": $length,
    "video": $video, "first-release-date": ${quoted(released)}, "artist-credit": $credit,
    "isrcs": ${isrcs.map(::quoted)}, "relations": $relations
}"""

/** A song's tie to a composition it plays. */
fun composition(id: String, title: String, vararg marks: String) = """{
    "type": "performance", "target-type": "work", "direction": "forward",
    "attributes": ${marks.map(::quoted)}, "work": {"id": "$id", "title": "$title"}
}"""

/** A song's tie to another; its [type] says which [direction] leads to the original. */
fun tie(type: String, id: String, direction: String = "forward") = """{
    "type": "$type", "target-type": "recording", "direction": "$direction",
    "attributes": [], "recording": {"id": "$id", "title": "Elsewise"}
}"""

/** A page of an artist's songs, of [count] in all. */
fun recordings(vararg recordings: String, count: Int = recordings.size) =
    """{"recording-count": $count, "recording-offset": 0, "recordings": ${recordings.toList()}}"""
