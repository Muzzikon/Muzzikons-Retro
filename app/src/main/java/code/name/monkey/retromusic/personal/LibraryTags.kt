// SPDX-License-Identifier: GPL-3.0-or-later
package code.name.monkey.retromusic.personal

import code.name.monkey.retromusic.model.Song
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

object LibraryTags {
    private val lock = Mutex()
    private val suffix = Regex("""(?i)(?:\s+(?:[-–—]\s*)?|\s+[(\[])(?:ep|single)[)\]]?$""")
    private data class Fix(val source: Song, val song: Song)
    @Volatile private var fixes = emptyMap<Long, Fix>()

    fun resolve(song: Song): Song = fixes[song.id]?.takeIf { it.source == song }?.song ?: song
    fun needsCover(id: Long) = fixes.containsKey(id)
    fun sourceAlbums(id: Long) = fixes.values.filter { it.song.albumId == id }
        .map { it.source.albumId }.plus(id).distinct()

    private fun Song.key() = Pair(albumArtist.orEmpty().ifBlank { artistName }.trim().lowercase(),
        albumName.trim().lowercase())

    // Called only on a complete, filtered library snapshot on Dispatchers.IO.
    suspend fun inspect(raw: List<Song>): List<Song> = lock.withLock {
        val albums = raw.groupBy { it.key() }
        val suspect = mutableSetOf<Pair<String,String>>()
        for (key in albums.keys) {
            val base = key.first to key.second.replace(suffix,"").trim()
            if (base != key && base in albums) {
                suspect.add(base)
                suspect.add(key)
            }
        }
        val next = mutableMapOf<Long,Fix>()
        val result = raw.map { s ->
            currentCoroutineContext().ensureActive()
            if (!s.data.endsWith(".mp3",true)) return@map s
            val folder = s.albumName == s.data.substringBeforeLast('/').substringAfterLast('/')
            if (!folder && s.albumName.isNotBlank() && s.artistName != "<unknown>" &&
                s.artistName.isNotBlank() && s.key() !in suspect) return@map s
            val t = EmbeddedId3.tags(s.data)
            if (t.isEmpty()) return@map s
            val title = t["TIT2"] ?: s.title
            val artist = t["TPE1"] ?: s.artistName
            val albumArtist = t["TPE2"] ?: s.albumArtist.orEmpty().ifBlank { artist }
            val unnamed = t["TALB"] == null && (folder || s.albumName.isBlank())
            val album = t["TALB"] ?: if (unnamed) title else s.albumName
            val key = albumArtist.trim().lowercase() to album.trim().lowercase()
            val target = albums[key]?.map { it.albumId }?.distinct()?.singleOrNull()
            val albumId = when {
                unnamed -> -2L - s.id
                key == s.key() -> s.albumId
                target != null -> target
                else -> UUID.nameUUIDFromBytes((key.first + "\u0000" + key.second).toByteArray())
                    .mostSignificantBits or Long.MIN_VALUE
            }
            val track = t["TRCK"]?.substringBefore('/')?.toIntOrNull()?.takeIf { it in 1..999 }
            val disc = t["TPOS"]?.substringBefore('/')?.toIntOrNull()?.takeIf { it in 1..999 }
            val year = (t["TDRC"] ?: t["TYER"])?.take(4)?.toIntOrNull()
            val fixed = Song(s.id,title,track?.let { (disc ?: (s.trackNumber / 1000))*1000 + it }
                ?: s.trackNumber,year ?: s.year,s.duration,s.data,s.dateModified,albumId,album,
                s.artistId,artist,s.composer,albumArtist)
            if (fixed != s) next[s.id] = Fix(s,fixed)
            fixed
        }
        currentCoroutineContext().ensureActive()
        fixes = next
        result
    }
}
