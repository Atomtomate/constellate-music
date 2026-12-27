package constellate.music

import constellate.framework.Importer
import constellate.framework.NotFound
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

private val ON_MUSICBRAINZ = Regex(
    """https?://(?:www\.|beta\.)?musicbrainz\.org/artist/""" +
        """(\p{XDigit}{8}(?:-\p{XDigit}{4}){3}-\p{XDigit}{12})(?:/[a-z-]*)?(?:\?.*)?""",
)
private val ON_SPOTIFY = Regex(
    """(?:spotify:artist:|https?://open\.spotify\.com/(?:intl-[a-zA-Z-]+/)?artist/)""" +
        """([0-9A-Za-z]{22})/?(?:\?.*)?""",
)

/** A date as far as it is known: MusicBrainz writes "??" for an unknown part. */
private val KNOWN_DATE = Regex("""^\d{4}(-\d\d){0,2}""")

/** Brings an artist from MusicBrainz, by its address there or on Spotify. */
class ArtistImporter(private val musicBrainz: MusicBrainz) : Importer<MusicItem>() {
    override fun accepts(uri: String): Boolean =
        ON_MUSICBRAINZ.matches(uri) || ON_SPOTIFY.matches(uri)

    override fun import(uri: String): Flow<MusicItem> = flow {
        val id = ON_MUSICBRAINZ.matchEntire(uri)?.groupValues?.get(1)
        val answer = if (id == null) {
            bySpotify(uri)
        } else {
            musicBrainz.artist(Uuid.parse(id)) ?: throw NotFound(uri)
        }
        emit(answer.toArtist())
    }

    private suspend fun bySpotify(uri: String): ArtistAnswer {
        val match = requireNotNull(ON_SPOTIFY.matchEntire(uri)) { "Not an artist's address: $uri" }
        // MusicBrainz knows only this form of the link.
        val link = "https://open.spotify.com/artist/${match.groupValues[1]}"
        val ids = musicBrainz.artistsWith(link)
        if (ids.isEmpty()) throw NotFound(uri)
        check(ids.size == 1) { "Several artists have $uri: ${ids.joinToString { address(it) }}" }
        val id = ids.single()
        return musicBrainz.artist(id) ?: error("${address(id)} has $uri, but is not there")
    }
}

private fun address(id: Uuid): String = "https://musicbrainz.org/artist/$id"

private fun knownDate(date: String?): String? = date?.let { KNOWN_DATE.find(it)?.value }

private fun ArtistAnswer.toArtist() = Artist(
    uri = address(id),
    name = name,
    disambiguation = disambiguation.ifEmpty { null },
    kind = type,
    country = country,
    origin = beginArea?.name,
    from = knownDate(lifeSpan.begin),
    until = knownDate(lifeSpan.end),
    ended = lifeSpan.ended,
    members = members(),
    links = relations
        .filter { it.targetType == "url" && !it.ended }
        .map { Link(it.type, it.url!!.resource) }
        .sortedWith(compareBy(Link::url, Link::kind)),
)

/** MusicBrainz often has a relation per instrument, so those of one period become one. */
private fun ArtistAnswer.members(): List<Member> = relations
    // Forward, the same relation names a band that this artist is in.
    .filter { it.type == "member of band" && it.direction == "backward" }
    .groupBy { relation ->
        val person = relation.artist!!
        Member(
            uri = address(person.id),
            name = person.name,
            roles = emptyList(),
            from = knownDate(relation.begin),
            until = knownDate(relation.end),
            ended = relation.ended,
        )
    }
    .map { (period, same) ->
        // An attribute such as "task" says nothing without its value.
        val roles = same.flatMap { relation ->
            relation.attributes.map { relation.attributeValues[it] ?: it }
        }
        period.copy(roles = roles.distinct().sorted())
    }
    .sortedWith(
        compareBy(Member::name, Member::uri, Member::from, Member::until, Member::ended),
    )
