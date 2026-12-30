package constellate.music

import constellate.framework.Importer
import constellate.framework.NotFound
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

private val ON_MUSICBRAINZ = onMusicBrainz("artist")
private val ON_SPOTIFY = Regex(
    """(?:spotify:artist:|https?://open\.spotify\.com/(?:intl-[a-zA-Z-]+/)?artist/)""" +
        """([0-9A-Za-z]{22})/?(?:\?.*)?""",
)

/**
 * Brings an artist by MusicBrainz or Spotify address, then every album with a release of theirs,
 * then every song on those albums and every other song that credits the artist.
 */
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
        val releases = musicBrainz.releasesOfArtist(answer.id)
            ?: error("${address("artist", answer.id)} is there, but its releases are not")
        val all = completed(releases)
        val albums = all.toAlbums()
        albums.forEach { emit(it) }
        val onAlbums = songsOn(albums, all)
        onAlbums.forEach { emit(it) }
        others(answer.id, onAlbums).forEach { emit(it) }
    }

    /** The artist's songs that are not among [came], by address. */
    private suspend fun others(artist: Uuid, came: List<Song>): List<Song> {
        val emitted = came.mapTo(HashSet()) { it.uri }
        return musicBrainz.recordingsOfArtist(artist)
            .map { it.toSong() }
            .filterNot { it.uri in emitted }
            .sortedBy { it.uri }
    }

    private suspend fun bySpotify(uri: String): ArtistAnswer {
        val match = requireNotNull(ON_SPOTIFY.matchEntire(uri)) { "Not an artist's address: $uri" }
        // MusicBrainz knows only this form of the link.
        val link = "https://open.spotify.com/artist/${match.groupValues[1]}"
        val ids = musicBrainz.artistsWith(link)
        if (ids.isEmpty()) throw NotFound(uri)
        check(ids.size == 1) {
            "Several artists have $uri: ${ids.joinToString { address("artist", it) }}"
        }
        val id = ids.single()
        return musicBrainz.artist(id)
            ?: error("${address("artist", id)} has $uri, but is not there")
    }

    /** These releases, and the others of their albums. */
    private suspend fun completed(releases: List<ReleaseAnswer>): List<ReleaseAnswer> {
        val albums = releases.groupBy { it.releaseGroup.id }
        val counts = musicBrainz.editionCounts(albums.keys.toList())
        return albums.flatMap { (id, came) -> if (counts[id] == came.size) came else allOf(id) }
    }

    private suspend fun allOf(album: Uuid): List<ReleaseAnswer> {
        val releases = musicBrainz.releasesOfAlbum(album).orEmpty()
        check(releases.isNotEmpty()) {
            "MusicBrainz has no release of ${address("release-group", album)}"
        }
        return releases
    }
}

private fun ArtistAnswer.toArtist() = Artist(
    uri = address("artist", id),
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
            uri = address("artist", person.id),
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
