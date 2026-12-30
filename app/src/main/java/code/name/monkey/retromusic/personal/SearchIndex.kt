// SPDX-License-Identifier: GPL-3.0-or-later
package code.name.monkey.retromusic.personal

import java.text.Normalizer

/** Index immutable library snapshots. Keep the original order within a rank. */
object SearchIndex {
    private val punctuation = Regex("""[^\p{L}\p{N}\p{M}]+""")
    private val quotes = Regex("""['’‘`]""")
    fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)
        .lowercase().replace(quotes, "").replace(punctuation, " ").trim()

    fun identity(name: String) = normalize(Credits.key(name)).replace(" ", "")

    class Query(raw: String) {
        val text = normalize(raw)
        val exact = identity(raw)
        private val words = text.split(' ').distinct().sortedByDescending { it.length }
        fun matches(value: String) = text.isNotEmpty() && words.all { value.contains(it) }
    }

    enum class Part { SOLO, JOINT, REMIX, GUEST, OTHER_MIX, PARTIAL }

    class Track(artist: String, title: String, album: String, albumArtist: String, remixer: String = "") {
        private val members: List<Pair<String, Credits.Role>>
        private val performers: String
        private val hasRemix: Boolean
        init {
            val roles = Credits.roles(artist, title, remixer)
            hasRemix = Credits.Role.REMIX in roles.values
            members = roles.map { (name, role) -> identity(name) to role }
            performers = normalize(roles.keys.joinToString(" "))
        }
        private val song = normalize(title)
        private val all = "$performers $song " + normalize("$artist $album $albumArtist")
        fun titleRank(query: Query) = when {
            query.text.isEmpty() -> -1
            song == query.text -> 0
            song.startsWith(query.text) -> 1
            query.matches(song) -> 2
            else -> -1
        }

        fun part(query: Query, strict: Boolean): Part? {
            if (query.text.isEmpty()) return null
            val role = members.firstOrNull { it.first == query.exact }?.second
            return when {
                role == null -> if (!strict && query.matches(performers)) Part.PARTIAL else null
                role == Credits.Role.REMIX -> Part.REMIX
                role == Credits.Role.GUEST -> Part.GUEST
                hasRemix -> Part.OTHER_MIX
                role == Credits.Role.JOINT -> Part.JOINT
                else -> Part.SOLO
            }
        }

        fun rank(query: Query, strict: Boolean): Int {
            if (query.text.isEmpty()) return -1
            for ((id, role) in members) if (id == query.exact) {
                return when (role) {
                    Credits.Role.SOLO -> 0
                    Credits.Role.JOINT -> 1
                    else -> 2
                }
            }
            if (strict || !query.matches(all)) return -1
            return when {
                query.matches(performers) -> 3
                query.matches(song) -> 4
                else -> 5
            }
        }
    }

    class Entry<T>(val item: T, label: String, extra: String = "") {
        private val name = normalize(label)
        private val id = identity(label)
        private val text = if (extra.isEmpty()) name else "$name " + normalize(extra)
        fun rank(q: Query) = when {
            q.exact == id -> 0
            name.startsWith(q.text) -> 1
            q.matches(text) -> 2
            else -> -1
        }
    }
}
