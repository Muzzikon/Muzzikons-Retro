// SPDX-License-Identifier: GPL-3.0-or-later
package code.name.monkey.retromusic.personal

import android.content.Context
import android.content.Intent
import code.name.monkey.retromusic.model.Song
import org.json.JSONObject

/** Only import confirmed tags for the selected file. Android does not expose a remixer column. */
object EditorCredits {
    private val cache = java.util.concurrent.ConcurrentHashMap<Long, String>()
    private val revisions = java.util.concurrent.ConcurrentHashMap<Long, Long>()
    fun revision(id: Long) = revisions[id] ?: 0L
    fun remixer(id: Long) = cache[id].orEmpty()

    private fun prefs(context: Context) = context.getSharedPreferences("editor_credits",Context.MODE_PRIVATE)

    fun load(context: Context, song: Song) {
        val raw = prefs(context).getString(song.id.toString(),null) ?: return
        val stored = runCatching { JSONObject(raw) }.getOrNull() ?: return
        if (stored.optString("path") == song.data && stored.optString("title") == song.title &&
            stored.optString("artist") == song.artistName &&
            stored.optLong("generation") == (Folders.generations[song.id] ?: song.dateModified)) {
            cache[song.id] = stored.optString("remixer")
            revisions[song.id] = stored.optLong("revision")
        } else {
            cache.remove(song.id)
            revisions.remove(song.id)
        }
    }

    fun receive(context: Context, song: Song, data: Intent) {
        val edited = data.getBooleanExtra("edited", false)
        val revision = if (edited) System.currentTimeMillis() else revision(song.id)
        val remixer = data.getStringExtra("remixer").orEmpty()
        val decision = JSONObject().put("path",song.data).put("artist",song.artistName)
            .put("title",song.title).put("remixer",remixer).put("revision",revision)
            .put("generation",Folders.generations[song.id] ?: song.dateModified)
        prefs(context).edit().putString(song.id.toString(),decision.toString()).apply()
        cache[song.id] = remixer
        revisions[song.id] = revision
    }
}
