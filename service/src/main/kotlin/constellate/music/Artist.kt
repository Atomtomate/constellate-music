package constellate.music

import constellate.framework.Item
import kotlinx.serialization.Serializable

/** Anything Music keeps. */
sealed interface MusicItem : Item

/** A band or a person who makes music. */
data class Artist(
    override val uri: String,
    val name: String,
    val disambiguation: String?,
    val kind: String?,
    val country: String?,
    val origin: String?,
    val from: String?,
    val until: String?,
    val ended: Boolean,
    val members: List<Member>,
    val links: List<Link>,
) : MusicItem

/** One period of one person in a band. [roles] are the source's words, "original" among them. */
@Serializable
data class Member(
    val uri: String,
    val name: String,
    val roles: List<String>,
    val from: String?,
    val until: String?,
    val ended: Boolean,
)

/** A page about an artist, and what kind of page the source calls it. */
@Serializable
data class Link(val kind: String, val url: String)
