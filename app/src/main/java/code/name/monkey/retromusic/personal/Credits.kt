// SPDX-License-Identifier: GPL-3.0-or-later
package code.name.monkey.retromusic.personal

object Credits {
    enum class Role { ALL, SOLO, JOINT, REMIX, GUEST }
    private val bandsList = listOf("Camo & Krooked", "Dodge & Fuski", "Chase & Status", "Above & Beyond",
        "Simon & Garfunkel", "Guns N' Roses", "Earth, Wind & Fire", "Hi, I'm Ghost", "Hi I'm Ghost")
    private val separator = Regex("""(?i)\s*(?:;|,|&|\s+[x×]\s+|\s+vs\.?\s+)\s*""")
    private val feature = Regex("""(?i)\b(?:feat(?:uring)?|ft)\.?\s+""")
    private val guest = Regex("""(?i)[(\[]\s*(?:feat(?:uring)?|ft)\.?\s+([^)\]]+)""")
    private val remix = Regex("""(?i)[(\[]([^()\[\]]+?)\s+(?:remix|flip|bootleg|rework)[)\]]""")
    // A quoted mix subtitle after a credit is not part of the remixer's name.
    private val mixSubtitle = Regex("""\s+(?:'[^']+'|"[^"]+"|‘[^’]+’|“[^”]+”|«[^»]+»)\s*$""")
    val links = listOf(listOf("SLUGZ", "SNAILS"), listOf("Code: Pandorum", "INHUMAN"),
        listOf("Ewun", "Kill The Noise"))
    val variants = listOf(listOf("Snails","SNAILS"), listOf("heRobust","Herobust","HeRobust"),
        listOf("oddprophet","Oddprophet"), listOf("Code:Pandorum","Code: Pandorum","Code Pandorum"))
    private val bands = Regex("(?<![\\p{L}\\d])(" + bandsList.joinToString("|") { Regex.escape(it) } +
        ")(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)

    fun names(text: String): List<String> {
        val spans = bands.findAll(text).map { it.range }.toList()
        val parts = mutableListOf<String>()
        var start = 0
        for (split in separator.findAll(text)) {
            if (spans.any { split.range.first in it }) continue
            parts.add(text.substring(start, split.range.first).trim())
            start = split.range.last + 1
        }
        parts.add(text.substring(start).trim())
        return parts.filter { it.isNotBlank() }.distinctBy(::key)
    }

    fun key(name: String): String =
        variants.firstOrNull { names -> names.any { it.equals(name,true) } }
            ?.firstOrNull()?.lowercase() ?: name.replace('’', '\'').lowercase()

    fun roles(artist: String, title: String, remixer: String = ""): Map<String, Role> {
        val parts = feature.split(artist)
        val primary = names(parts.first().trimEnd(' ', '(', '['))
        val result = linkedMapOf<String, Role>()
        primary.forEach { result[it] = if (primary.size > 1) Role.JOINT else Role.SOLO }
        val guests = parts.drop(1).map { it.trimEnd(')',']') } + guest.findAll(title).map { it.groupValues[1] }
        guests.flatMap(::names).forEach { result[it] = Role.GUEST }
        if (remixer.isNotBlank()) {
            names(remixer).forEach { result[it] = Role.REMIX }
        } else remix.findAll(title).forEach { match ->
            names(match.groupValues[1].replace(mixSubtitle, "").replace(Regex("""(?i)['’]s$"""),"")).forEach { result[it] = Role.REMIX }
        }
        return result
    }

    fun topNames(artist: String, title: String, remixer: String = "", guests: Boolean = false): List<String> {
        val roles = roles(artist,title,remixer)
        val mix = roles.values.any { it == Role.REMIX }
        return roles.filterValues {
            if (mix) it == Role.REMIX else guests || it != Role.GUEST
        }.keys.filterNot { it.equals("<unknown>",true) }.distinctBy(::key)
    }

    // Negative IDs live outside MediaStore and remain stable across rescans.
    fun id(name: String): Long = key(name).fold(1125899906842597L) { h,c ->
        31L * h + c.code
    } or Long.MIN_VALUE
}
