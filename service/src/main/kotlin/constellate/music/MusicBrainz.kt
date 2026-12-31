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

/** The names of these artists, as printed. */
internal fun List<Credit>.printed(): String = joinToString("") { it.name + it.joinphrase }

/** What is asked of every song. */
private const val OF_A_SONG = "artist-credits isrcs work-rels recording-rels"

/** The page at MusicBrainz of the [kind] of thing with this id. */
internal fun address(kind: String, id: Uuid): String = "https://musicbrainz.org/$kind/$id"

/** The addresses of a [kind] of thing there; the first group is the id. */
internal fun onMusicBrainz(kind: String) = Regex(
    """https?://(?:www\.|beta\.)?musicbrainz\.org/$kind/""" +
        """(\p{XDigit}{8}(?:-\p{XDigit}{4}){3}-\p{XDigit}{12})(?:/[a-z-]*)?(?:\?.*)?""",
)

/** [uri] as [address] writes it, or null when it is no artist's, album's or song's there. */
internal fun oneForm(uri: String): String? =
    listOf("artist", "release-group", "recording").firstNotNullOfOrNull { kind ->
        val match = onMusicBrainz(kind).matchEntire(uri)
        match?.let { address(kind, Uuid.parse(it.groupValues[1])) }
    }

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

    /** The song with this id or an older one of its own, or null when there is none. */
    suspend fun recording(id: Uuid): Recording? =
        ask<Recording>("recording/$id") { parameter("inc", OF_A_SONG) }

    /** Every song that credits an artist who is there; without a list, it fails. */
    suspend fun recordingsOfArtist(id: Uuid): List<Recording> =
        allPages("recordings of artist $id", Recording::id) { offset ->
            ask<RecordingsAnswer>("recording") {
                parameter("artist", id)
                parameter("inc", OF_A_SONG)
                parameter("limit", 100)
                parameter("offset", offset)
            }
        } ?: error("MusicBrainz has no list of the recordings of artist $id")

    private suspend fun releases(of: String, id: Uuid): List<ReleaseAnswer>? =
        allPages("releases of $of $id", ReleaseAnswer::id) { offset ->
            ask<ReleasesAnswer>("release") {
                parameter(of, id)
                // Only a list of releases takes "recording-level-rels".
                parameter("inc", "recordings release-groups media recording-level-rels $OF_A_SONG")
                parameter("limit", 100)
                parameter("offset", offset)
            }
        }

    /** All pages of a list, or null on a 404. Fails unless they keep one count and all came. */
    private suspend fun <T> allPages(
        what: String,
        id: (T) -> Uuid,
        page: suspend (offset: Int) -> ListAnswer<T>?,
    ): List<T>? {
        val entries = mutableListOf<T>()
        var counted: Int? = null
        do {
            val answer = page(entries.size)
                ?: if (entries.isEmpty()) return null else error("A later page of $what is gone")
            entries += answer.entries
            counted = counted ?: answer.count
            check(answer.count == counted) {
                "MusicBrainz counted $counted $what, then ${answer.count}"
            }
        } while (answer.entries.isNotEmpty() && entries.size < counted)
        // One that came twice means the list shifted between pages, and another was passed over.
        val came = entries.distinctBy(id).size
        check(came == counted) { "$came $what came, MusicBrainz counts $counted" }
        return entries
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

/** One page of a list that has [count] entries in all. */
interface ListAnswer<T> {
    val count: Int
    val entries: List<T>
}

@Serializable
data class ReleasesAnswer(
    @SerialName("release-count") override val count: Int,
    @SerialName("releases") override val entries: List<ReleaseAnswer>,
) : ListAnswer<ReleaseAnswer>

@Serializable
data class RecordingsAnswer(
    @SerialName("recording-count") override val count: Int,
    @SerialName("recordings") override val entries: List<Recording>,
) : ListAnswer<Recording>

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
) {
    /** The hidden one, the listed ones and those of data, in that order. */
    val allTracks: List<TrackAnswer> get() = listOfNotNull(pregap) + tracks + dataTracks
}

/** A song's place on a disc; [length] is in milliseconds. */
@Serializable
data class TrackAnswer(
    val title: String,
    val length: Long? = null,
    @SerialName("artist-credit") val artistCredit: List<Credit>,
    val recording: Recording,
)

/** A song; [length] is in milliseconds. */
@Serializable
data class Recording(
    val id: Uuid,
    val title: String,
    val disambiguation: String,
    val length: Long? = null,
    val video: Boolean = false,
    @SerialName("artist-credit") val artistCredit: List<Credit>,
    @SerialName("first-release-date") val firstReleaseDate: String? = null,
    val isrcs: List<String> = emptyList(),
    val relations: List<SongRelation> = emptyList(),
)

/** A tie from a song to a composition or to another song; which of the two, [targetType] says. */
@Serializable
data class SongRelation(
    val type: String,
    @SerialName("target-type") val targetType: String,
    val direction: String,
    val attributes: List<String>,
    val work: RelatedWork? = null,
    val recording: RelatedSong? = null,
)

@Serializable
data class RelatedWork(val id: Uuid, val title: String)

@Serializable
data class RelatedSong(val id: Uuid)
