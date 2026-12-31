// SPDX-License-Identifier: GPL-3.0-or-later
package code.name.monkey.retromusic.personal

/** Metadata only. Ignore M3U locations, including private URLs and local paths. */
object LibraryDiff {
    const val LIMIT = 2 * 1024 * 1024
    data class Row(val artist: String, val title: String) {
        val song = SearchIndex.normalize(title)
        val credit = Credits.names(artist).map(SearchIndex::identity).distinct().sorted().joinToString(";")
        val key = "$credit\t$song"
        override fun toString() = "$artist — $title"
    }
    data class ListData(val rows: List<Row>, val skipped: Int)
    data class Report(val missing: List<Row>, val review: List<Row>, val found: Int, val added: List<Row>,
                      val candidates: Map<String, Set<String>>)
    private val dash = Regex("""\s+[-–—]\s+""")
    private val header = setOf("artist\ttitle","исполнитель\tназвание")
    fun parse(input: String): ListData {
        require(input.length <= LIMIT && '\u0000' !in input && '\uFFFD' !in input)
        val unique = linkedMapOf<String,Row>()
        var skipped = 0
        val lines = input.removePrefix("\uFEFF").lineSequence()
        val playlist = lines.any { it.trimStart().startsWith("#EXTINF:") }
        for (raw in lines) {
            val line = raw.trim()
            if (line.isBlank() || line.lowercase() in header) continue
            if (playlist && !line.startsWith("#EXTINF:")) continue
            if (!playlist && line.startsWith("#EXTM3U")) continue
            val text = if (playlist) line.substringAfter(',', "") else line
            if (text.length > 1024 || "://" in text || '\\' in text || '<' in text) {
                skipped++
                continue
            }
            val parts = if ('\t' in text) text.split('\t') else text.split(dash, limit = 2)
            if (parts.size != 2 || parts.any { it.isBlank() || it.any(Char::isISOControl) }) {
                skipped++
                continue
            }
            val row = Row(parts[0].trim(), parts[1].trim())
            if (row.credit.isBlank() || row.song.isBlank()) skipped++
            else unique.putIfAbsent(row.key, row)
            require(unique.size <= 20000)
        }
        require(unique.isNotEmpty())
        return ListData(unique.values.toList(), skipped)
    }

    fun merge(incoming: ListData, previous: ListData): ListData {
        require(incoming.skipped == 0 && previous.skipped == 0)
        val rows = (incoming.rows + previous.rows).distinctBy { it.key }
        require(rows.size <= 20000)
        return ListData(rows,0)
    }

    fun compare(list: List<Row>, local: Iterable<Row>, previous: List<Row>?): Report {
        val wanted = list.mapTo(hashSetOf()) { it.song }
        val songs = hashMapOf<String, MutableSet<String>>()
        val keys = hashSetOf<String>()
        for (row in local) {
            if (row.song in wanted) songs.getOrPut(row.song) { linkedSetOf() }.add(row.artist)
            keys.add(row.key)
        }
        val old = previous?.mapTo(hashSetOf()) { it.key }
        val missing = mutableListOf<Row>()
        val review = mutableListOf<Row>()
        val added = mutableListOf<Row>()
        for (row in list) {
            if (row.key in keys) continue
            if (row.song in songs) review.add(row)
            else {
                missing.add(row)
                if (old != null && row.key !in old) added.add(row)
            }
        }
        return Report(missing, review, list.size - missing.size - review.size, added, songs)
    }
}
