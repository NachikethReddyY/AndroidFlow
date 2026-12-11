package app.androidflow.core

internal object VocabularyImpl {
    private fun fold(s: String) = s.lowercase().split(Regex("[\\s-]+")).filter { it.isNotEmpty() }.joinToString(" ")

    fun replaceHeard(text: String, entries: List<VocabEntry>): String {
        val table = LinkedHashMap<String, String>()
        for (e in entries) {
            val term = e.term.trim()
            if (term.isEmpty()) continue
            for (v in e.heardAs) {
                val key = fold(v.text)
                if (key.isNotEmpty() && key !in table) table[key] = term
            }
        }
        if (table.isEmpty()) return text
        val alternation = table.keys.sortedByDescending { it.length }.joinToString("|") { key ->
            key.split(' ').joinToString("[\\s-]+") { Regex.escape(it) }
        }
        val regex = Regex("(?<![\\p{L}\\p{N}_])(?:$alternation)(?![\\p{L}\\p{N}_])", RegexOption.IGNORE_CASE)
        return regex.replace(text) { m -> table[fold(m.value)] ?: m.value }
    }

    /** Max variants kept per term; lowest count (then oldest) dropped first. */
    const val MAX_VARIANTS = 20

    fun capVariants(variants: List<HeardVariant>): List<HeardVariant> {
        if (variants.size <= MAX_VARIANTS) return variants
        val keep = variants.withIndex()
            .sortedWith(compareByDescending<IndexedValue<HeardVariant>> { it.value.count }
                .thenByDescending { it.value.lastSeen }.thenBy { it.index })
            .take(MAX_VARIANTS).map { it.index }.toSet()
        return variants.filterIndexed { i, _ -> i in keep }
    }
}

internal object VocabularyCsvImpl {
    private const val FORMULA = "=+-@"

    private fun quoted(field: String): String {
        val safe = if (field.isNotEmpty() && FORMULA.contains(field[0])) "'$field" else field
        return if (safe.any { it in ",\"\n\r" } || safe != field) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    fun export(entries: List<VocabEntry>): String {
        val rows = ArrayList<String>()
        rows.add("term,heard_as")
        for (e in entries) {
            if (e.heardAs.isEmpty()) rows.add("${quoted(e.term)},")
            else e.heardAs.forEach { rows.add("${quoted(e.term)},${quoted(it.text)}") }
        }
        return rows.joinToString("\n") + "\n"
    }

    fun import(csv: String): List<VocabEntry> {
        val result = ArrayList<VocabEntry>()
        val index = HashMap<String, Int>()
        for ((n, row) in rows(csv).withIndex()) {
            val cells = row.map { c ->
                var v = c.trim()
                if (v.length > 1 && v[0] == '\'' && FORMULA.contains(v[1])) v = v.substring(1)
                v
            }
            val term = cells.firstOrNull() ?: continue
            if (term.isEmpty()) continue
            if (n == 0 && term.lowercase() in setOf("term", "word", "vocabulary")) continue
            val aliases = cells.drop(1).flatMap { it.split(';') }.map { it.trim() }.filter { it.isNotEmpty() }
            val key = term.lowercase()
            val at = index[key]
            val existing = if (at == null) null else result[at]
            val merged = ArrayList(existing?.heardAs ?: emptyList())
            for (a in aliases) {
                if (a != term && merged.none { it.text.equals(a, ignoreCase = true) }) merged.add(HeardVariant(a))
            }
            val entry = VocabEntry(existing?.term ?: term, VocabularyImpl.capVariants(merged))
            if (at == null) { index[key] = result.size; result.add(entry) } else result[at] = entry
        }
        return result
    }

    private fun rows(raw: String): List<List<String>> {
        val text = raw.replace("\r\n", "\n").replace("﻿", "")
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { cell.append('"'); i++ } else inQuotes = false
                } else cell.append(c)
            } else when (c) {
                '"' -> inQuotes = true
                ',' -> { row.add(cell.toString()); cell.clear() }
                '\n', '\r' -> { row.add(cell.toString()); rows.add(row); row = ArrayList(); cell.clear() }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row.add(cell.toString()); rows.add(row) }
        return rows
    }
}
