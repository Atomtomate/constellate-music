package constellate.music

import constellate.framework.Importer
import constellate.framework.NotFound
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

private val ON_MUSICBRAINZ = onMusicBrainz("release-group")

/** Brings an album from MusicBrainz, by its address there. */
class AlbumImporter(private val musicBrainz: MusicBrainz) : Importer<MusicItem>() {
    override fun accepts(uri: String): Boolean = ON_MUSICBRAINZ.matches(uri)

    override fun import(uri: String): Flow<MusicItem> = flow {
        val match =
            requireNotNull(ON_MUSICBRAINZ.matchEntire(uri)) { "Not an album's address: $uri" }
        val id = Uuid.parse(match.groupValues[1])
        val releases = musicBrainz.releasesOfAlbum(id) ?: throw NotFound(uri)
        check(releases.isNotEmpty()) { "MusicBrainz has no release of $uri" }
        emit(releases.toAlbums().single())
    }
}

/** The albums these releases are editions of. */
internal fun List<ReleaseAnswer>.toAlbums(): List<Album> =
    groupBy { it.releaseGroup.id }
        .values
        .map { releases -> releases.first().releaseGroup.toAlbum(releases) }
        .sortedWith(compareBy(nullsLast<String>(), Album::released).thenBy(Album::uri))

private fun ReleaseGroup.toAlbum(releases: List<ReleaseAnswer>) = Album(
    uri = address("release-group", id),
    title = title,
    disambiguation = disambiguation.ifEmpty { null },
    artist = artistCredit.joinToString("") { it.name + it.joinphrase },
    artistUris = artistCredit.map { address("artist", it.artist.id) },
    kind = primaryType,
    traits = secondaryTypes.sorted(),
    released = knownDate(firstReleaseDate),
    editions = releases
        .map { it.toEdition() }
        .sortedWith(compareBy(nullsLast<String>(), Edition::released).thenBy(Edition::uri)),
)

private fun ReleaseAnswer.toEdition() = Edition(
    uri = address("release", id),
    title = title,
    disambiguation = disambiguation.ifEmpty { null },
    released = knownDate(date),
    country = country,
    status = status,
    discs = media.map { it.toDisc() },
)

private fun Medium.toDisc() = Disc(
    format = format,
    title = title.ifEmpty { null },
    tracks = (listOfNotNull(pregap) + tracks + dataTracks)
        .map { Track(address("recording", it.recording.id), it.title) },
)
