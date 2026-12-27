package constellate.music

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.request
import io.ktor.http.HttpStatusCode
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val API = "https://musicbrainz.org/ws/2"
private const val AGENT = "constellate-music/0.1 (https://github.com/Atomtomate/constellate-music)"
private val JSON = Json { ignoreUnknownKeys = true }

/** Asks MusicBrainz, at the pace it allows. Throws when it gives no usable answer. */
class MusicBrainz(
    engine: HttpClientEngine,
    private val pause: suspend (Duration) -> Unit,
) : AutoCloseable {
    private val oneAtATime = Mutex()
    private val client = HttpClient(engine) {
        // A merged artist's 301 already holds the artist; following it would break the pace.
        followRedirects = false
        install(UserAgent) { agent = AGENT }
        install(HttpRequestRetry) {
            retryOnServerErrors(maxRetries = 9)
            retryOnException(retryOnTimeout = true)
            // MusicBrainz's Retry-After says only a second or two, however long it stays busy.
            exponentialDelay(
                maxDelayMs = 30.seconds.inWholeMilliseconds,
                randomizationMs = 0,
                respectRetryAfterHeader = false,
            )
            delay { pause(it.milliseconds) }
        }
        // Installed after the retries, so that a try that runs out of time is tried again.
        install(HttpTimeout) { requestTimeoutMillis = 15.seconds.inWholeMilliseconds }
    }

    /** The artist with this id or an older one of theirs, or null when there is none. */
    suspend fun artist(id: Uuid): ArtistAnswer? =
        ask<ArtistAnswer>("artist/$id") { parameter("inc", "url-rels artist-rels") }

    /** The ids of the artists that have [link] on their page. */
    suspend fun artistsWith(link: String): List<Uuid> =
        ask<UrlAnswer>("url") {
            parameter("resource", link)
            parameter("inc", "artist-rels")
        }?.relations?.mapNotNull { it.artist?.id }?.distinct().orEmpty()

    /** One request, a second after any other. Null on a 404. */
    private suspend inline fun <reified T> ask(
        path: String,
        crossinline query: HttpRequestBuilder.() -> Unit,
    ): T? {
        val response = oneAtATime.withLock {
            pause(1.seconds)
            client.get("$API/$path") {
                query()
                parameter("fmt", "json")
            }
        }
        return when (response.status) {
            HttpStatusCode.NotFound -> null
            HttpStatusCode.OK, HttpStatusCode.MovedPermanently ->
                JSON.decodeFromString<T>(response.bodyAsText())
            else -> error("MusicBrainz answered ${response.status} to ${response.request.url}")
        }
    }

    override fun close() = client.close()
}

// What is read of MusicBrainz's answers, in its own words.

@Serializable
data class ArtistAnswer(
    val id: Uuid,
    val name: String,
    val disambiguation: String,
    val type: String?,
    val country: String?,
    @SerialName("begin-area") val beginArea: Area?,
    @SerialName("life-span") val lifeSpan: LifeSpan,
    val relations: List<Relation>,
)

@Serializable
data class Area(val name: String)

@Serializable
data class LifeSpan(val begin: String?, val end: String?, val ended: Boolean)

/** A tie to another artist or to a page; which of the two, [targetType] says. */
@Serializable
data class Relation(
    val type: String,
    @SerialName("target-type") val targetType: String,
    val direction: String,
    val begin: String?,
    val end: String?,
    val ended: Boolean,
    val attributes: List<String>,
    @SerialName("attribute-values") val attributeValues: Map<String, String>,
    val artist: RelatedArtist? = null,
    val url: Page? = null,
)

@Serializable
data class RelatedArtist(val id: Uuid, val name: String)

@Serializable
data class Page(val resource: String)

@Serializable
data class UrlAnswer(val relations: List<Relation>)
