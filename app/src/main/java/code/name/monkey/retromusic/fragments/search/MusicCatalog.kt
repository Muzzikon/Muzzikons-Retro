// SPDX-License-Identifier: GPL-3.0-or-later
package code.name.monkey.retromusic.fragments.search

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import code.name.monkey.retromusic.personal.ImportTrack
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.util.concurrent.TimeUnit

internal object MusicCatalog {
    data class Offer(val artist: String, val title: String, val seconds: Int,
                     val provider: String, val license: String, val url: String) {
        fun label() = "$artist — $title\n$provider · " +
            (if (seconds > 0) "%d:%02d · ".format(seconds/60, seconds%60) else "") + license
    }
    data class Results(val items: List<Offer>, val failed: List<String>)
    private val client = OkHttpClient.Builder()
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                Dns.SYSTEM.lookup(hostname).filter {
                    !it.isAnyLocalAddress && !it.isLoopbackAddress && !it.isLinkLocalAddress &&
                    !it.isSiteLocalAddress && !it.isMulticastAddress &&
                    !(it.address.size == 16 && it.address[0].toInt() and 254 == 252) &&
                    !(it.address[0].toInt() == 100 && it.address[1].toInt() and 192 == 64)
                }.ifEmpty { throw java.net.UnknownHostException() }
        }).followRedirects(false).followSslRedirects(false)
        .connectTimeout(10,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS).build()

    private suspend fun <T> request(url: String, block: suspend (ResponseBody) -> T): T = coroutineScope {
        var address = url.toHttpUrl()
        repeat(5) {
            require(address.isHttps && address.username.isEmpty() && address.password.isEmpty() &&
                address.port == 443 && address.host.none { it == ':' } &&
                !address.host.all { it.isDigit() || it == '.' })
            val call = client.newCall(Request.Builder().url(address).build())
            val cancel = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                try { awaitCancellation() } finally { call.cancel() }
            }
            try {
                ensureActive()
                call.execute().use { response ->
                    if (response.isRedirect) {
                        address = requireNotNull(address.resolve(requireNotNull(response.header("Location"))))
                    } else {
                        require(response.code == 200)
                        return@coroutineScope block(response.body)
                    }
                }
            } finally { cancel.cancel() }
        }
        error("Redirect limit")
    }

    private suspend fun searchOne(query: String, audius: Boolean): List<Offer> {
        val url = if (audius) "https://api.audius.co/v1/tracks/search?limit=25&query="
            else "https://api.openverse.org/v1/audio/?license=cc0,pdm&page_size=20&q="
        return request(url + Uri.encode(query)) { body ->
            val source = body.source()
            require(!source.request(4L*1024*1024))
            val rows = JSONObject(source.readUtf8()).getJSONArray(if (audius) "data" else "results")
            buildList {
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    val title = row.optString("title").trim()
                    if (title.isEmpty()) continue
                    if (audius) {
                        if (!row.optBoolean("is_downloadable") || row.optBoolean("is_download_gated",true) ||
                            !row.isNull("download_conditions")) continue
                        val file = row.optJSONObject("download")?.optString("url") ?: continue
                        if (file.startsWith("https://")) add(Offer(row.getJSONObject("user").getString("name"),
                            title,row.optInt("duration"),"Audius",row.optString("license",""),file))
                    } else {
                        val license = row.optString("license")
                        val file = row.optString("url")
                        if (license in setOf("cc0","pdm") && file.startsWith("https://"))
                            add(Offer(row.optString("creator",""),title,row.optInt("duration")/1000,
                                "Openverse",license.uppercase(),file))
                    }
                }
            }
        }
    }

    suspend fun search(query: String): Results = withContext(Dispatchers.IO) {
        val responses = listOf("Audius","Openverse").map { name ->
            async {
                try { name to searchOne(query,name == "Audius") }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { name to null }
            }
        }.awaitAll()
        Results(responses.flatMap { it.second.orEmpty() },responses.filter { it.second == null }.map { it.first })
    }

    private fun format(file: File): Pair<String,String> {
        val bytes = ByteArray(12)
        file.inputStream().use { require(it.read(bytes) == 12) }
        val header = String(bytes,Charsets.ISO_8859_1)
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            require(extractor.trackCount == 1)
            val audio = extractor.getTrackFormat(0)
            val mime = audio.getString(MediaFormat.KEY_MIME).orEmpty()
            require(mime.startsWith("audio/"))
            extractor.selectTrack(0)
            require(extractor.sampleTime >= 0)
            return when {
                header.startsWith("RIFF") && header.endsWith("WAVE") -> "wav" to "audio/wav"
                header.startsWith("OggS") -> "ogg" to "audio/ogg"
                header.startsWith("fLaC") -> "flac" to "audio/flac"
                header.substring(4,8) == "ftyp" -> "m4a" to "audio/mp4"
                mime == "audio/mpeg" -> "mp3" to mime
                mime == "audio/mp4a-latm" -> "aac" to "audio/aac"
                else -> error("Unsupported format")
            }
        } finally { extractor.release() }
    }

    suspend fun download(context: Context, offer: Offer, tree: Uri, progress: (Int) -> Unit) =
        withContext(Dispatchers.IO) {
            val file = File.createTempFile("retro-", ".part",context.cacheDir)
            try {
                request(offer.url) { body ->
                    val limit = 256L*1024*1024
                    val total = body.contentLength()
                    require(total in -1..limit && total != 0L)
                    var size = 0L
                    var percent = -1
                    file.outputStream().use { out ->
                        val input = body.byteStream()
                        val buffer = ByteArray(65536)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            size += count
                            require(size <= limit)
                            out.write(buffer,0,count)
                            if (total > 0 && (size*100/total).toInt() != percent) {
                                percent = (size*100/total).toInt()
                                withContext(Dispatchers.Main) { progress(percent) }
                            }
                        }
                    }
                    require(size > 0 && (total < 0 || size == total))
                }
                withContext(Dispatchers.Main) { progress(101) }
                val (ext,mime) = format(file)
                val stem = (offer.artist + " - " + offer.title).replace(Regex("[\\\\/:*?\"<>|\\p{Cc}]"),"_")
                    .trim().take(60)
                ImportTrack.save(context,tree,"$stem.$ext",mime) { file.inputStream() }
            } finally { file.delete() }
        }
}
