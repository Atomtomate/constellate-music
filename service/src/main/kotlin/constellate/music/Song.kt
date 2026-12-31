package constellate.music

import kotlin.time.Duration
import kotlinx.serialization.Serializable

/** One take of a song: a live version or a remix is a song of its own. */
data class Song(
    override val uri: String,
    val title: String,
    val disambiguation: String?,
    val artist: String,
    val artistUris: List<String>,
    val length: Duration?,
    val video: Boolean,
    val released: String?,
    val isrcs: List<String>,
    val madeFrom: List<Tie>,
    val madeInto: List<Tie>,
    val works: List<Work>,
) : MusicItem

/** A tie to another song, and its kind: "remix", "edit", "music video", ... */
@Serializable
data class Tie(val kind: String, val songUri: String)

/** The composition a song plays, and how: "live", "cover", "instrumental", ... */
@Serializable
data class Work(val uri: String, val title: String, val traits: List<String>)
