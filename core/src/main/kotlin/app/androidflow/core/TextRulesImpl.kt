package app.androidflow.core

/** Deterministic text rules ported from the Mac implementation (TextRules.swift). */
internal object TextRulesImpl {
    private val OPTS = setOf(RegexOption.IGNORE_CASE)
    private fun re(p: String) = Regex(p, OPTS)

    private const val SOUND = "(?:um+|uh+|uhm+|erm+|hmm+|hm+|hum|mm+|mhm+|ah+|er+)"
    private val fillerWrapped = re("""\b(and|but|or|so|that|the|to|should|is),[ \t]+$SOUND,(?=[ \t])""")
    private val fillerPlain = re("""(?<![\p{L}\p{N}'-])$SOUND(?![\p{L}\p{N}'-])[,…]?""")
    private val doubled = re("""\b(the|a|an|and|to|of|we|my)(?:[ \t]+\1\b)+""")

    fun removeFillers(text: String): String {
        var result = fillerWrapped.replace(text, "$1")
        result = fillerPlain.replace(result, "")
        result = doubled.replace(result, "$1")
        return tidy(result, capitalize = result != text)
    }

    private val scratch = re("""(?:^|(?<=[.!?\n]))[^.!?\n]*?(?:[.!?][ \t]*)?(?<![\p{L}])scratch that(?![\p{L}])[.!,]?[ \t]*""")
    private val quotes = re("""[,]?[ \t]*(?<![\p{L}])(?:open quote|quote)[,.]?[ \t]+(.+?)[,.]?[ \t]*(?<![\p{L}])(?:close quote|end quote|unquote)(?![\p{L}])""")
    private val breaks = listOf("new paragraph" to "\n\n", "new ?line" to "\n", "line break" to "\n").map { (phrase, lb) ->
        Triple(
            re("""(^|[.!?,;:\n])[ \t]*$phrase(?![\p{L}])[.,;:]?[ \t]*"""),
            re("""[ \t]*(?<![\p{L}])(?<!\ba )(?<!\bthe )$phrase(?:[.,;:]|$)[ \t]*"""),
            lb,
        )
    }
    /** Mid-sentence "new line" / "new paragraph" (Parakeet rarely punctuates around them), except "a new line of …". */
    private val midBreaks = listOf("new paragraph" to "\n\n", "new line" to "\n").map { (phrase, lb) ->
        re("""[ \t,]*(?<![\p{L}])(?<!\b(?:a|the|this|that|our|my|your|their|another|one) )$phrase(?![\p{L}])(?![ \t]+of\b)[.,;:]?[ \t]*""") to lb
    }
    private val commaBeforeBreak = Regex("[,;:](?=\n)")

    fun applySpokenCommands(text: String): String {
        var result = text
        var guard = 0
        while (guard++ < 200) {
            val m = scratch.find(result) ?: break
            result = result.replaceRange(m.range, " ")
        }
        result = quotes.replace(result, " \"$1\"")
        for ((before, after, lb) in breaks) {
            result = before.replace(result) { m -> m.groupValues[1] + lb }
            result = after.replace(result) { lb }
        }
        for ((mid, lb) in midBreaks) result = mid.replace(result) { lb }
        if (result == text) return text
        result = commaBeforeBreak.replace(result, "")
        return tidy(result, capitalize = true)
    }

    private val multiSpace = Regex("[ \\t]+")
    private val spaceBeforePunct = Regex(" +(?=[,.!?;:])")
    private val repeatedPunct = Regex("([,;:])(?:[ ]*[,;:])+")
    private val stopThenComma = Regex("([.!?])[ ]*,")
    /** "restaurant question mark?" → "restaurant??" → "restaurant?"; a spoken ? or ! wins over a full stop. */
    private val endMarks = Regex("[.!?](?:[ ]*[.!?])+")
    private val leadingPunct = Regex("(?m)^[ ]*[,;:.][ ]*")
    private val lineEdges = Regex("(?m)^[ ]+|[ ]+$")

    fun tidy(text: String, capitalize: Boolean): String {
        var r = multiSpace.replace(text, " ")
        r = spaceBeforePunct.replace(r, "")
        r = repeatedPunct.replace(r, "$1")
        r = stopThenComma.replace(r, "$1")
        r = endMarks.replace(r) { m -> val v = m.value.filter { it != ' ' }; if (v.all { it == '.' } && v.length == 3) v else v.firstOrNull { it == '?' || it == '!' }?.toString() ?: "." }
        r = leadingPunct.replace(r, "")
        r = lineEdges.replace(r, "")
        r = r.trim()
        return if (capitalize) capitalizeSentences(r) else r
    }

    private val dotLetter = Regex("\\.[a-z]")

    fun capitalizeSentences(text: String): String {
        val chars = text.toCharArray()
        var atStart = true
        var sawEnd = false
        for (i in chars.indices) {
            val c = chars[i]
            if (c == '\n' || c == '\r') {
                atStart = true; sawEnd = false
            } else if (c == '.' || c == '!' || c == '?') {
                sawEnd = true
            } else if (c.isWhitespace()) {
                if (sawEnd) atStart = true
            } else {
                if (atStart && c.isLowerCase()) {
                    var e = i
                    while (e < chars.size && chars[e].isLetter()) e++
                    val word = String(chars, i, e - i)
                    var t = i
                    while (t < chars.size && !chars[t].isWhitespace()) t++
                    val token = String(chars, i, t - i)
                    val isCode = token.contains('/') || token.contains('_') || token.contains('@') || dotLetter.containsMatchIn(token)
                    if (!isCode && word.drop(1).none { it.isUpperCase() }) chars[i] = c.uppercaseChar()
                }
                atStart = false; sawEnd = false
            }
        }
        return String(chars)
    }
}

/** Spoken symbol names to characters (SpokenSymbols.swift). */
internal object SpokenSymbolsImpl {
    private enum class Join { NEXT, BOTH, PREVIOUS, APART }
    private class Sym(val spoken: List<String>, val symbol: String, val join: Join)

    private fun s(symbol: String, join: Join, vararg spoken: String) = Sym(spoken.toList(), symbol, join)

    private val symbols = listOf(
        s("/", Join.BOTH, "forward", "slash"), s("/", Join.BOTH, "forwardslash"),
        s("\\", Join.BOTH, "backward", "slash"), s("\\", Join.BOTH, "back", "slash"), s("\\", Join.BOTH, "backslash"),
        s("//", Join.BOTH, "double", "slash"), s("/", Join.BOTH, "slash"),
        s("#", Join.NEXT, "hash", "tag"), s("#", Join.NEXT, "hashtag"), s("#", Join.NEXT, "hash", "sign"), s("#", Join.NEXT, "pound", "sign"),
        s("@", Join.BOTH, "at", "sign"), s("@", Join.BOTH, "at", "symbol"),
        s("_", Join.BOTH, "underscore"), s("_", Join.BOTH, "under", "score"), s("-", Join.BOTH, "hyphen"),
        s(";", Join.PREVIOUS, "semicolon"), s(";", Join.PREVIOUS, "semi", "colon"), s(":", Join.PREVIOUS, "colon"),
        s(",", Join.PREVIOUS, "comma"), s("?", Join.PREVIOUS, "question", "mark"),
        s("!", Join.PREVIOUS, "exclamation", "mark"), s("!", Join.PREVIOUS, "exclamation", "point"),
        s("(", Join.NEXT, "open", "parenthesis"), s(")", Join.PREVIOUS, "close", "parenthesis"),
        s("[", Join.NEXT, "open", "bracket"), s("]", Join.PREVIOUS, "close", "bracket"),
        s("{", Join.NEXT, "open", "brace"), s("}", Join.PREVIOUS, "close", "brace"),
        s("$", Join.NEXT, "dollar", "sign"), s("%", Join.PREVIOUS, "percent", "sign"),
        s("*", Join.BOTH, "asterisk"), s("~", Join.NEXT, "tilde"),
        s("&", Join.APART, "ampersand"), s("=", Join.APART, "equals", "sign"), s("+", Join.APART, "plus", "sign"),
    )

    private val endings = setOf(
        "com", "org", "net", "io", "ai", "app", "dev", "co", "edu", "gov", "in", "sg", "uk", "us", "me", "xyz",
        "so", "sh", "gg", "tv", "swift", "py", "js", "ts", "tsx", "jsx", "json", "md", "txt", "pdf", "png", "jpg",
        "csv", "html", "css", "yml", "yaml", "toml", "rs", "go", "java", "kt", "c", "h", "cpp", "zip", "env",
    )
    private val schemes = setOf("http", "https", "ftp", "mailto", "file", "ssh")
    const val PROTECTED = "/\\#@_"

    private class Word(val core: String, val trailing: String) { val key: String get() = core.lowercase() }

    private fun words(line: String): List<Word> =
        line.split(' ', '\t').filter { it.isNotEmpty() }.map { piece ->
            var core = piece
            var trailing = ""
            while (core.length > 1 && ".,;:!?".contains(core.last())) {
                trailing = core.last() + trailing
                core = core.dropLast(1)
            }
            Word(core, trailing)
        }

    fun apply(text: String): String = text.split("\n").joinToString("\n") { convert(it) }

    private class Piece(var text: String, val gap: Boolean)

    private fun convert(line: String): String {
        val list = joinSpelledSchemes(words(line))
        var changed = false
        val output = ArrayList<Piece>()
        var glueNext = false
        var inAddress = false
        var index = 0

        fun push(t: String, space: Boolean) { output.add(Piece(t, space)) }
        fun stripBefore() {
            val last = output.lastOrNull() ?: return
            while (last.text.length > 1 && ".,".contains(last.text.last())) last.text = last.text.dropLast(1)
        }

        while (index < list.size) {
            val word = list[index]
            if (word.key == "dot" && index + 1 < list.size && output.isNotEmpty() && (word.trailing.isEmpty() || word.trailing == ".")) {
                val following = list[index + 1]
                if (following.key in endings || inAddress || output.last().text.lowercase().endsWith("www")) {
                    stripBefore()
                    push(".", false)
                    push(following.key + following.trailing, false)
                    inAddress = following.trailing.isEmpty()
                    changed = true
                    glueNext = false
                    index += 2
                    continue
                }
            }
            val match = symbols.firstOrNull { e ->
                e.spoken.size <= list.size - index && e.spoken.indices.all { list[index + it].key == e.spoken[it] }
            }
            if (match != null) {
                var join = match.join
                val prev = output.lastOrNull()?.text?.lowercase()
                if (match.symbol == ":" && prev != null && prev in schemes) { join = Join.BOTH; inAddress = true }
                if (match.symbol.startsWith("/") && (output.lastOrNull()?.text?.endsWith(":") == true || output.lastOrNull()?.text?.endsWith("/") == true)) {
                    join = Join.BOTH; inAddress = true
                }
                val trailing = list[index + match.spoken.size - 1].trailing.filter { !",.".contains(it) }
                when (join) {
                    Join.NEXT -> { push(match.symbol, !glueNext && output.isNotEmpty()); glueNext = true }
                    Join.BOTH -> { stripBefore(); push(match.symbol, output.isEmpty()); glueNext = true }
                    Join.PREVIOUS -> { stripBefore(); push(match.symbol, output.isEmpty()); glueNext = false }
                    Join.APART -> { push(match.symbol, output.isNotEmpty()); glueNext = false }
                }
                if (trailing.isNotEmpty()) push(trailing, false)
                changed = true
                index += match.spoken.size
                continue
            }
            var written = word.core + word.trailing
            if (inAddress && glueNext) written = written.lowercase()
            push(written, !glueNext && output.isNotEmpty())
            if (!glueNext) inAddress = false
            if (word.trailing.isNotEmpty()) inAddress = false
            glueNext = false
            index += 1
        }
        if (!changed) return line
        val sb = StringBuilder()
        for (p in output) { if (p.gap && sb.isNotEmpty()) sb.append(' '); sb.append(p.text) }
        return tidyAddress(sb.toString())
    }

    private fun joinSpelledSchemes(list: List<Word>): List<Word> {
        val result = ArrayList<Word>()
        var index = 0
        while (index < list.size) {
            var matched = false
            for (scheme in listOf("https", "http", "www")) {
                if (index + scheme.length <= list.size &&
                    scheme.indices.all { list[index + it].key == scheme[it].toString() }
                ) {
                    result.add(Word(scheme, list[index + scheme.length - 1].trailing))
                    index += scheme.length
                    matched = true
                    break
                }
            }
            if (!matched) { result.add(list[index]); index++ }
        }
        return result
    }

    private fun tidyAddress(text: String): String {
        if (text.contains(' ') || text.lastOrNull() != '.' || text.dropLast(1).none { "/#@_.\\".contains(it) }) {
            return text.replace("Https://", "https://").replace("Http://", "http://")
        }
        return tidyAddress(text.dropLast(1))
    }

    /** Whether a rewrite lost symbols that were put there. */
    fun lost(before: String, after: String): Boolean =
        PROTECTED.any { sym -> after.count { it == sym } < before.count { it == sym } }
}
