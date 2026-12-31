package constellate.music

import constellate.framework.Importer
import constellate.framework.NotFound
import kotlin.uuid.Uuid

/** Stores what an address leads to. */
class Import(private val importers: List<Importer<MusicItem>>, private val store: MusicStore) {
    /**
     * Stores all that [uri] brings and returns Music's id of what it names. An artist's import
     * then asks again for what did not come, to notice what the source merged.
     */
    suspend fun run(uri: String): Uuid {
        val start = store.now()
        val named = bring(uri)
        if (named.item is Artist) {
            // Before asking again: what only comes then did not come with this artist.
            val end = store.now()
            store.missed(named.id, start).forEach { askAgain(it) }
            store.markWhole(named.id, start, end)
        }
        return named.id
    }

    private suspend fun askAgain(uri: String) {
        try {
            bring(uri)
        } catch (_: NotFound) {
            // What the source no longer has stays as Music has it.
        }
    }

    /** Stores what comes from [uri] and returns the first, which is what it names. */
    private suspend fun bring(uri: String): Named {
        val importer = requireNotNull(importers.find { it.accepts(uri) }) {
            "No importer takes $uri"
        }
        var named: Named? = null
        importer.import(uri).collect { item ->
            // Only the first item is what was asked for, so only it was reached by this address.
            val id = store.store(item, if (named == null) oneForm(uri) else null)
            named = named ?: Named(item, id)
        }
        return checkNotNull(named) { "Nothing came from $uri" }
    }
}

private data class Named(val item: MusicItem, val id: Uuid)
