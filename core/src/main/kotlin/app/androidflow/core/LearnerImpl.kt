package app.androidflow.core

/** Learns spellings from edits (CorrectionLearner.swift, with a phonetic check and an embedded word list). */
internal object LearnerImpl {
    private class Tok(val word: String, val sentenceStart: Boolean)

    private val trimChars = ".,!?;:\"'“”‘’()[]{}…"

    private fun tokens(text: String): List<Tok> {
        val out = ArrayList<Tok>()
        var prevEnd = true
        var lastEnd = 0
        for (m in Regex("\\S+").findAll(text)) {
            val gap = text.substring(lastEnd, m.range.first)
            val raw = m.value
            val w = raw.trim { it in trimChars }
            val start = out.isEmpty() || prevEnd || gap.contains('\n')
            lastEnd = m.range.last + 1
            prevEnd = raw.lastOrNull()?.let { it in ".!?" } == true
            if (w.isNotEmpty()) out.add(Tok(w, start))
        }
        return out
    }

    private class Pair(val heard: List<String>, val corrected: List<Tok>)

    fun learn(inserted: String, edited: String): List<CorrectionLearner.Correction> {
        val before = tokens(inserted)
        var after = tokens(edited)
        if (before.isEmpty() || after.isEmpty() || before.size > 300) return emptyList()
        if (after.size > 3000) after = after.takeLast(3000)
        val (pairs, matched) = align(before.map { it.word }, after)
        val n = before.size
        if (matched < n * 0.5) return emptyList()
        // Changing more than 40% of the words is rewriting, not fixing spellings.
        if ((n - matched) > n * 0.4) return emptyList()
        if (pairs.size > 4) return emptyList()
        val out = ArrayList<CorrectionLearner.Correction>()
        for (p in pairs) {
            val heard = p.heard.joinToString(" ")
            val corrected = p.corrected.joinToString(" ") { it.word }
            if (heard == corrected) continue
            val inner = p.corrected.any { hasInnerUpper(it.word) }
            // Pure case changes only count when the capitals are inside the word.
            if (heard.lowercase() == corrected.lowercase() && !inner) continue
            out.add(CorrectionLearner.Correction(heard, corrected, isConfident(heard, p.corrected)))
        }
        return out.distinctBy { it.heard.lowercase() to it.corrected }
    }

    private fun hasInnerUpper(w: String) = w.drop(1).any { it.isUpperCase() }

    private fun isConfident(heard: String, corrected: List<Tok>): Boolean {
        val correctedText = corrected.joinToString(" ") { it.word }
        val a = letters(heard)
        val b = letters(correctedText)
        val acronym = corrected.any { it.word.length >= 2 && it.word.all { c -> c.isUpperCase() || c.isDigit() } && it.word.any { c -> c.isUpperCase() } }
        if (a.isEmpty() || b.length < 2 || (b.length < 3 && !acronym)) return false
        if (!soundsAlike(a, b)) return false
        return looksLikeTerm(corrected)
    }

    private fun letters(s: String) = s.lowercase().filter { it.isLetter() || it.isDigit() }

    internal fun soundsAlike(a: String, b: String): Boolean {
        if (normDistance(a, b) <= 0.5) return true
        val pa = Phonetic.key(a)
        val pb = Phonetic.key(b)
        return pa.isNotEmpty() && pb.isNotEmpty() && normDistance(pa, pb) <= 0.5
    }

    private fun normDistance(a: String, b: String): Double =
        editDistance(a, b).toDouble() / maxOf(a.length, b.length, 1)

    private fun looksLikeTerm(words: List<Tok>): Boolean = words.any { t ->
        val w = t.word
        val lower = w.lowercase().filter { it.isLetter() }
        hasInnerUpper(w) ||
            w.any { it.isDigit() } ||
            (w.length >= 2 && w.all { it.isUpperCase() }) ||
            (w[0].isUpperCase() && !t.sentenceStart) ||
            (lower.isNotEmpty() && lower !in CommonWords.set)
    }

    internal fun editDistance(a: String, b: String): Int {
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var diag = row[0]
            row[0] = i
            for (j in 1..b.length) {
                val next = minOf(row[j] + 1, row[j - 1] + 1, diag + if (a[i - 1] == b[j - 1]) 0 else 1)
                diag = row[j]
                row[j] = next
            }
        }
        return row[b.length]
    }

    private fun align(before: List<String>, after: List<Tok>): kotlin.Pair<List<Pair>, Int> {
        val n = before.size
        val m = after.size
        val lb = before.map { it.lowercase() }
        val la = after.map { it.word.lowercase() }
        val score = Array(n + 1) { IntArray(m + 1) }
        for (i in 1..n) score[i][0] = -i
        for (i in 1..n) for (j in 1..m) {
            val same = if (lb[i - 1] == la[j - 1]) 2 else -1
            score[i][j] = maxOf(score[i - 1][j - 1] + same, score[i - 1][j] - 1, score[i][j - 1] - 1)
        }
        var j = m
        for (c in m downTo 0) if (score[n][c] > score[n][j]) j = c
        var i = n
        var matched = 0
        val pairs = ArrayList<Pair>()
        var heard = ArrayList<String>()
        var corrected = ArrayList<Tok>()
        fun flush() {
            if (heard.isNotEmpty() && corrected.isNotEmpty() && heard.size <= 3 && corrected.size <= 3) {
                pairs.add(Pair(heard.reversed(), corrected.reversed()))
            }
            heard = ArrayList(); corrected = ArrayList()
        }
        while (i > 0) {
            if (j > 0 && lb[i - 1] == la[j - 1] && score[i][j] == score[i - 1][j - 1] + 2) {
                flush()
                if (before[i - 1] != after[j - 1].word) pairs.add(Pair(listOf(before[i - 1]), listOf(after[j - 1])))
                matched++; i--; j--
            } else if (j > 0 && score[i][j] == score[i - 1][j - 1] - 1) {
                heard.add(before[i - 1]); corrected.add(after[j - 1]); i--; j--
            } else if (score[i][j] == score[i - 1][j] - 1) {
                heard.add(before[i - 1]); i--
            } else {
                corrected.add(after[j - 1]); j--
            }
        }
        flush()
        return pairs.reversed() to matched
    }
}

/** Compact Metaphone-style key. */
internal object Phonetic {
    private fun vowel(c: Char?) = c != null && c in "aeiou"

    fun key(input: String): String {
        var s = input.lowercase().filter { it.isLetter() || it.isDigit() }
        if (s.isEmpty()) return ""
        for (p in listOf("kn", "gn", "pn", "wr", "ps")) if (s.startsWith(p)) { s = s.drop(1); break }
        if (s.startsWith("x")) s = "s" + s.drop(1)
        if (s.startsWith("wh")) s = "w" + s.drop(2)
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val prev = s.getOrNull(i - 1)
            val next = s.getOrNull(i + 1)
            val next2 = s.getOrNull(i + 2)
            if (c == prev && c != 'c') { i++; continue }
            when (c) {
                in 'a'..'z' -> when (c) {
                    'a', 'e', 'i', 'o', 'u' -> if (i == 0) out.append('A')
                    'b' -> if (!(prev == 'm' && next == null)) out.append('B')
                    'c' -> when {
                        next == 'i' && next2 == 'a' -> out.append('X')
                        next == 'h' -> { out.append('X'); i++ }
                        next != null && next in "iey" -> { if (prev != 's') out.append('S') }
                        else -> out.append('K')
                    }
                    'd' -> if (next == 'g' && next2 != null && next2 in "eiy") { out.append('J'); i++ } else out.append('T')
                    'g' -> when {
                        next == 'h' && !vowel(next2) -> {}
                        next == 'n' && (next2 == null || (next2 == 'e' && s.getOrNull(i + 3) == 'd')) -> {}
                        next != null && next in "iey" && prev != 'g' -> out.append('J')
                        else -> out.append('K')
                    }
                    'h' -> if (vowel(next) && !(prev != null && prev in "cgpst")) out.append('H')
                    'k' -> if (prev != 'c') out.append('K')
                    'p' -> if (next == 'h') { out.append('F'); i++ } else out.append('P')
                    'q' -> out.append('K')
                    's' -> when {
                        next == 'h' -> { out.append('X'); i++ }
                        next == 'i' && (next2 == 'o' || next2 == 'a') -> out.append('X')
                        else -> out.append('S')
                    }
                    't' -> when {
                        next == 'i' && (next2 == 'a' || next2 == 'o') -> out.append('X')
                        next == 'h' -> { out.append('0'); i++ }
                        next == 'c' && next2 == 'h' -> {}
                        else -> out.append('T')
                    }
                    'v' -> out.append('F')
                    'w', 'y' -> if (vowel(next)) out.append(c.uppercaseChar())
                    'x' -> out.append("KS")
                    'z' -> out.append('S')
                    else -> out.append(c.uppercaseChar())
                }
                else -> out.append(c)
            }
            i++
        }
        return out.toString()
    }
}

internal object CommonWords {
    val set: Set<String> = (
        "the be to of and a in that have i it for not on with he as you do at this but his by from they we say her she or an will my one all would there their what so up out if about who get which go me when make can like time no just him know take people into year your good some could them see other than then now look only come its over think also back after use two how our work first well way even new want because any these give day most us is was are were been has had did said each tell does set three need " +
            "home read hand large end put add follow act why ask men change went light kind off turn move right boy old too same tell does mean also play small number off always those both paper together got group often run important until children side feet car mile night walk white sea began grow took river four carry state once book hear stop without second later miss idea enough eat face watch far real almost let above girl sometimes mountain cut young talk soon list song being leave family it's " +
            "meeting noon morning evening tomorrow today yesterday tonight week month send sent email message call phone please thanks thank report file document project team plan review check update push pushed pull ready done issue bug fix build ship release friday monday tuesday wednesday thursday saturday sunday feel love hope hello hey okay sure yes yeah maybe really very much more many such here where while should would might must shall " +
            "put long little own find still life man woman world school place thing house point problem part number eye hand case company system program question during government fact area money story lot right study book job word business lead less nothing something anything everything someone everyone around before between through under again never next last great high different small large another found called made going told asked started seemed helped talked turned showed tried used worked wanted looked needed took gave knew thought"
        ).split(' ').filter { it.isNotEmpty() }.toSet()
}
