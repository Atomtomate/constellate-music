package constellate.music

import constellate.framework.Importer
import constellate.framework.NotFound
import kotlin.time.Duration.Companion.milliseconds
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

private val ON_MUSICBRAINZ = onMusicBrainz("recording")

/** The kinds of tie whose "forward" leads to the source. */
private val SOURCE_FORWARD = setOf(
    "edit", "remaster", "compilation", "DJ-mix", "remix", "samples material", "mashes up",
)

/** The kinds of tie whose "backward" leads to the source. */
private val SOURCE_BACKWARD = setOf(
    "a cappella", "instrumental", "karaoke", "music video", "commentary", "first track release",
)

/** Brings a song from MusicBrainz, by its address there. */
class SongImporter(private val musicBrainz: MusicBrainz) : Importer<MusicItem>() {
    override fun accepts(uri: String): Boolean = ON_MUSICBRAINZ.matches(uri)

    override fun import(uri: String): Flow<MusicItem> = flow {
        val match = requireNotNull(ON_MUSICBRAINZ.matchEntire(uri)) { "Not a song's address: $uri" }
        val id = Uuid.parse(match.groupValues[1])
        val recording = musicBrainz.recording(id) ?: throw NotFound(uri)
        emit(recording.toSong())
    }
}

internal fun Recording.toSong() = Song(
    uri = address("recording", id),
    title = title,
    disambiguation = disambiguation.ifEmpty { null },
    artist = artistCredit.printed(),
    artistUris = artistCredit.map { address("artist", it.artist.id) },
    length = length?.milliseconds,
    video = video,
    released = knownDate(firstReleaseDate),
    isrcs = isrcs.sorted(),
    madeFrom = ties(toSource = true),
    madeInto = ties(toSource = false),
    works = works(),
)

/** Every song on these albums once, in the order of the albums and their tracks. */
internal fun songsOn(albums: List<Album>, releases: List<ReleaseAnswer>): List<Song> {
    val recordings = releases
        .flatMap { it.media }
        .flatMap { it.allTracks }
        .map { it.recording }
        .distinctBy { it.id }
        .associateBy { address("recording", it.id) }
    return albums
        .flatMap { it.editions }
        .flatMap { it.discs }
        .flatMap { it.tracks }
        .map { it.songUri }
        .distinct()
        .map { recordings.getValue(it).toSong() }
}

/** The ties to the songs this one was made from, or else to those made from it. */
private fun Recording.ties(toSource: Boolean): List<Tie> = relations
    .filter { it.targetType == "recording" }
    .filter { leadsToSource(it) == toSource }
    .map { Tie(it.type, address("recording", it.recording!!.id)) }
    .distinct()
    .sortedWith(compareBy(Tie::songUri, Tie::kind))

private fun Recording.leadsToSource(tie: SongRelation): Boolean = when (tie.type) {
    in SOURCE_FORWARD -> tie.direction == "forward"
    in SOURCE_BACKWARD -> tie.direction == "backward"
    else -> error("Unknown kind of tie '${tie.type}' of ${address("recording", id)}")
}

/** A composition may be named more than once, so its marks are joined. */
private fun Recording.works(): List<Work> = relations
    .filter { it.targetType == "work" }
    .groupBy({ it.work!! }, { it.attributes })
    .map { (work, marks) ->
        Work(address("work", work.id), work.title, marks.flatten().distinct().sorted())
    }
    .sortedBy { it.uri }
