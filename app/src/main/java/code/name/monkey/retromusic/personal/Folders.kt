// SPDX-License-Identifier: GPL-3.0-or-later
package code.name.monkey.retromusic.personal

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.provider.MediaStore
import android.system.Os
import android.util.AtomicFile
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.io.File
import org.json.JSONObject

object Folders {
    val generations = java.util.concurrent.ConcurrentHashMap<Long,Long>()
    private fun prefs(c: Context) = c.getSharedPreferences("personal_library", Context.MODE_PRIVATE)
    fun epoch(c: Context) = prefs(c).getLong("epoch", 0)
    // + recursive, = direct children, - exclusion
    fun rules(c: Context) = prefs(c).getStringSet("folders", emptySet()).orEmpty().sorted()
    fun save(c: Context, rules: List<String>) {
        prefs(c).edit().putStringSet("folders", rules.toSet()).apply()
    }

    private val extensions = setOf("mp3","flac","m4a","aac","wav","ogg","oga","opus","alac","aiff","wma","ape","mp4","amr","mka")

    suspend fun refresh(c: Context, full: Boolean, progress: (Int,Int) -> Unit): IntArray {
        val filters = rules(c)
        val roots = filters.filterNot { it.startsWith("-") }.toMutableSet()
        val excluded = filters.filter { it.startsWith("-") }.map { it.drop(1) }
        val indexed = mutableMapOf<String, Long>()
        val auto = roots.isEmpty()
        val (where, args) = FolderRules.query(filters)
        val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        checkNotNull(c.contentResolver.query(uri, arrayOf("_data","_size"),
            where.ifBlank { null }, args.takeIf { it.isNotEmpty() }, null)).use { cursor ->
            while (cursor.moveToNext()) {
                val path = cursor.getString(0) ?: continue
                indexed[path] = cursor.getLong(1)
                if (auto) File(path).parent?.let { roots.add("=$it") }
            }
        }
        if (auto) for (folder in listOf(Environment.DIRECTORY_MUSIC, Environment.DIRECTORY_DOWNLOADS)) {
            val dir = Environment.getExternalStoragePublicDirectory(folder)
            if (dir.isDirectory) roots.add("+$dir")
        }
        val cache = AtomicFile(File(c.filesDir, "personal-index.json"))
        val previous = runCatching { JSONObject(String(cache.readFully(), Charsets.UTF_8)) }.getOrElse { JSONObject() }
        val next = JSONObject()
        val pending = linkedSetOf<String>()
        var errors = 0
        for (root in roots) {
            val dir = File(root.drop(1))
            if (!dir.canRead()) { errors++; continue }
            val files = dir.walkTopDown().maxDepth(if (root.startsWith("=")) 1 else 128)
                .onFail { _, _ -> errors++ }
                .onEnter { d -> !File(d,".nomedia").exists() &&
                    excluded.none { d.path == it || d.path.startsWith("$it/") } && d.canonicalPath == d.path }
            for (file in files) {
                currentCoroutineContext().ensureActive()
                val path = file.path
                if (next.has(path) || file.extension.lowercase() !in extensions || !file.isFile) continue
                val stat = runCatching { Os.stat(path) }.getOrNull()
                if (stat == null) { errors++; continue }
                val stamp = "${stat.st_size}:${stat.st_mtime}:${stat.st_ctime}:${stat.st_ino}"
                next.put(path,stamp)
                if (full || indexed[path] != stat.st_size ||
                    (previous.has(path) && previous.optString(path) != stamp)) pending.add(path)
            }
        }
        for (path in indexed.keys) {
            val file = File(path)
            if (!next.has(path) && file.parentFile?.canRead() == true && !file.exists()) pending.add(path)
        }
        var done = 0
        for (batch in pending.chunked(32)) {
            currentCoroutineContext().ensureActive()
            progress(done, pending.size)
            val replies = Channel<Pair<String,Boolean>>(Channel.UNLIMITED)
            MediaScannerConnection.scanFile(c, batch.toTypedArray(), null) { path, result ->
                replies.trySend(path to (result != null))
            }
            val outstanding = batch.toMutableSet()
            withTimeoutOrNull(30000L) {
                while (outstanding.isNotEmpty()) {
                    val (path, success) = replies.receive()
                    if (success || !next.has(path)) outstanding.remove(path)
                    else { outstanding.remove(path); next.put(path, "retry"); errors++ }
                }
            }
            replies.close()
            outstanding.forEach { if (next.has(it)) next.put(it,"retry"); errors++ }
            done += batch.size - outstanding.size
            if (outstanding.isNotEmpty()) break
        }
        if (done == pending.size) {
            val out = cache.startWrite()
            try {
                out.write(next.toString().toByteArray())
                cache.finishWrite(out)
            } catch (e: Exception) {
                cache.failWrite(out)
                throw e
            }
        }
        if (full || (android.os.Build.VERSION.SDK_INT < 30 && done > 0)) {
            prefs(c).edit().putLong("epoch",System.currentTimeMillis()).apply()
        }
        return intArrayOf(next.length(),done,errors)
    }
}
