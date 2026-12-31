package constellate.music

import kotlin.time.Duration
import kotlinx.serialization.Serializable

/**
 * An album, single or EP, with all its editions, whoever they credit. An artist import has all
 * of them only as far as MusicBrainz's search has caught up.
 */
data class Album(
    override val uri: String,
    val title: String,
    val disambiguation: String?,
    val artist: String,
    val artistUris: List<String>,
    val kind: String?,
    val traits: List<String>,
    val released: String?,
    val editions: List<Edition>,
) : MusicItem

/** One release of an album. */
data class Edition(
    val uri: String,
    val title: String,
    val disambiguation: String?,
    val released: String?,
    val country: String?,
    val status: String?,
    val discs: List<Disc>,
)

/** One disc or download of an edition, hidden and data tracks included. */
@Serializable
data class Disc(val format: String?, val title: String?, val tracks: List<Track>)

/** A song's place on a disc: title, length and artist as this edition has them. */
@Serializable
data class Track(val songUri: String, val title: String, val length: Duration?, val artist: String)
