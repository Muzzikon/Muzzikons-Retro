// SPDX-License-Identifier: GPL-3.0-or-later
package code.name.monkey.retromusic.personal

object FolderRules {
    fun query(rules: List<String>): Pair<String, Array<String>> {
        val args = mutableListOf<String>()
        fun match(rule: String): String {
            val prefix = rule.drop(1).replace("[","[[]").replace("*","[*]").replace("?","[?]") + "/"
            args.add(prefix + "*")
            if (!rule.startsWith("=")) return "_data GLOB ?"
            args.add(prefix + "*/*")
            return "(_data GLOB ? AND _data NOT GLOB ?)"
        }
        val positive = rules.filterNot { it.startsWith("-") }.map(::match)
        val negative = rules.filter { it.startsWith("-") }.map(::match)
        val parts = mutableListOf<String>()
        if (positive.isNotEmpty()) parts.add(positive.joinToString(" OR ", "(", ")"))
        if (negative.isNotEmpty()) parts.add(negative.joinToString(" OR ", "NOT (", ")"))
        return parts.joinToString(" AND ") to args.toTypedArray()
    }

}
