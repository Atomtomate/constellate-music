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

/** A date as far as it is known: MusicBrainz writes "??" for an unknown part. */
private val KNOWN_DATE = Regex("""^\d{4}(-\d\d){0,2}""")

internal fun knownDate(date: String?): String? = date?.let { KNOWN_DATE.find(it)?.value }

/** The page at MusicBrainz of the [kind] of thing with this id. */
internal fun address(kind: String, id: Uuid): String = "https://musicbrainz.org/$kind/$id"

/** The addresses of a [kind] of thing there; the first group is the id. */
internal fun onMusicBrainz(kind: String) = Regex(
    """https?://(?:www\.|beta\.)?musicbrainz\.org/$kind/""" +
        """(\p{XDigit}{8}(?:-\p{XDigit}{4}){3}-\p{XDigit}{12})(?:/[a-z-]*)?(?:\?.*)?""",
)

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

    /** Every release of an artist, or null when there is no such artist. */
    suspend fun releasesOfArtist(id: Uuid): List<ReleaseAnswer>? = releases("artist", id)

    /** Every release of an album, or null when there is no such album. */
    suspend fun releasesOfAlbum(id: Uuid): List<ReleaseAnswer>? = releases("release-group", id)

    /** How many releases each of these albums has, by the search, whose index may lag. */
    suspend fun editionCounts(albums: List<Uuid>): Map<Uuid, Int> = albums
        .chunked(100)
        .flatMap { some ->
            val found = ask<SearchAnswer>("release-group") {
                parameter("query", some.joinToString(" OR ", "rgid:(", ")"))
                parameter("limit", 100)
            } ?: error("MusicBrainz has no search for albums")
            found.albums
        }
        .associate { it.id to it.count }

    /** All pages of them. Fails unless they keep one count, and as many releases came. */
    private suspend fun releases(of: String, id: Uuid): List<ReleaseAnswer>? {
        val releases = mutableListOf<ReleaseAnswer>()
        var counted: Int? = null
        do {
            val page = ask<ReleasesAnswer>("release") {
                parameter(of, id)
                parameter("inc", "recordings release-groups artist-credits media")
                parameter("limit", 100)
                parameter("offset", releases.size)
            } ?: if (releases.isEmpty()) return null else error("A later page of $of $id is gone")
            releases += page.releases
            counted = counted ?: page.count
            check(page.count == counted) {
                "MusicBrainz counted $counted releases of $of $id, then ${page.count}"
            }
        } while (page.releases.isNotEmpty() && releases.size < counted)
        // One that came twice means the list shifted between pages, and another was passed over.
        val came = releases.distinctBy { it.id }.size
        check(came == counted) { "$came releases of $of $id came, MusicBrainz counts $counted" }
        return releases
    }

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

@Serializable
data class ReleasesAnswer(
    @SerialName("release-count") val count: Int,
    val releases: List<ReleaseAnswer>,
)

@Serializable
data class SearchAnswer(@SerialName("release-groups") val albums: List<FoundAlbum>)

/** An album as the search names it; [count] is of its releases. */
@Serializable
data class FoundAlbum(val id: Uuid, val count: Int)

@Serializable
data class ReleaseAnswer(
    val id: Uuid,
    val title: String,
    val disambiguation: String,
    val date: String? = null,
    val country: String? = null,
    val status: String?,
    @SerialName("release-group") val releaseGroup: ReleaseGroup,
    val media: List<Medium>,
)

@Serializable
data class ReleaseGroup(
    val id: Uuid,
    val title: String,
    val disambiguation: String,
    @SerialName("primary-type") val primaryType: String?,
    @SerialName("secondary-types") val secondaryTypes: List<String>,
    @SerialName("first-release-date") val firstReleaseDate: String? = null,
    @SerialName("artist-credit") val artistCredit: List<Credit>,
)

/** One artist of several, as printed: [joinphrase] leads to the next. */
@Serializable
data class Credit(val name: String, val joinphrase: String, val artist: RelatedArtist)

/** A disc or download. [pregap] is hidden before the first track. */
@Serializable
data class Medium(
    val format: String?,
    val title: String,
    val pregap: TrackAnswer? = null,
    val tracks: List<TrackAnswer> = emptyList(),
    @SerialName("data-tracks") val dataTracks: List<TrackAnswer> = emptyList(),
)

@Serializable
data class TrackAnswer(val title: String, val recording: Recording)

@Serializable
data class Recording(val id: Uuid)
