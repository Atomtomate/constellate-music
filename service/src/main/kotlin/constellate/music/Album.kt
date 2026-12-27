package constellate.music

/** An album, single or EP; one that came with an artist has only the editions crediting them. */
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
data class Disc(val format: String?, val title: String?, val tracks: List<Track>)

/** A song's place on a disc, with its title as printed there. */
data class Track(val songUri: String, val title: String)
