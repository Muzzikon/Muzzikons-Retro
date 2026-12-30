// SPDX-License-Identifier: GPL-3.0-or-later
package code.name.monkey.retromusic.personal

import java.io.RandomAccessFile
import java.io.IOException

/** Read only the frames needed by the caller. Large covers are skipped by seeking. */
object EmbeddedId3 {
    private val fields = setOf("TIT2","TPE1","TPE2","TALB","TRCK","TPOS","TYER","TDRC")
    private val encodings = listOf(Charsets.ISO_8859_1, Charsets.UTF_16, Charsets.UTF_16BE, Charsets.UTF_8)

    fun tags(path: String) = read(path, false).first
    fun cover(path: String) = read(path, true).second

    private fun size(bytes: ByteArray, offset: Int, sync: Boolean): Int {
        var result = 0
        for (i in offset until offset + 4) {
            val b = bytes[i].toInt() and 255
            if (sync && b >= 128) return -1
            result = (result shl (if (sync) 7 else 8)) or b
        }
        return result
    }

    private fun read(path: String, art: Boolean): Pair<Map<String,String>, ByteArray?> {
        val tags = mutableMapOf<String,String>()
        try {
            RandomAccessFile(path,"r").use { file ->
                val h = ByteArray(10)
                file.readFully(h)
                val version = h[3].toInt()
                val end = 10L + size(h,6,true)
                if (String(h,0,3,Charsets.US_ASCII) != "ID3" || version !in 3..4 ||
                    h[5].toInt() and 0xc0 != 0 || end !in 10L..file.length()) return tags to null
                var count = 0
                while (file.filePointer + 10 <= end && count++ < 512) {
                    file.readFully(h)
                    val key = String(h,0,4,Charsets.US_ASCII)
                    val length = size(h,4,version == 4)
                    val next = file.filePointer + length
                    if (length <= 0 || next > end) break
                    if (h[9].toInt() == 0) {
                        if (!art && key in fields && key !in tags && length in 2..65536) {
                            val data = ByteArray(length)
                            file.readFully(data)
                            encodings.getOrNull(data[0].toInt())?.let {
                                val value = String(data,1,length-1,it).trimEnd('\u0000')
                                    .replace("\u0000", ", ").trim()
                                if (value.isNotEmpty()) tags[key] = value
                            }
                        } else if (art && key == "APIC" && length in 6..(16 * 1024 * 1024)) {
                            val encoding = file.readUnsignedByte()
                            var mime = 0
                            while (file.filePointer < next && mime++ < 256 && file.readUnsignedByte() != 0) Unit
                            if (mime > 256 || file.filePointer >= next) break
                            file.readUnsignedByte()
                            val wide = encoding == 1 || encoding == 2
                            var skipped = 0
                            while (file.filePointer < next && skipped++ < 4096) {
                                val char = if (wide) file.readUnsignedShort() else file.readUnsignedByte()
                                if (char == 0 && file.filePointer < next) {
                                    return tags to ByteArray((next-file.filePointer).toInt()).also { file.readFully(it) }
                                }
                            }
                        }
                    }
                    file.seek(next)
                }
            }
        } catch (_: IOException) { return emptyMap<String,String>() to null }
          catch (_: SecurityException) { return emptyMap<String,String>() to null }
        return tags to null
    }
}
