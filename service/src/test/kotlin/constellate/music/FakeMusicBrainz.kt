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
