package app.androidflow.core

internal object CleanupNeedImpl {
    val plainStyles = setOf("natural", "message", "very-casual")

    private val cues = Regex(
        """\b(actually|wait|i mean|sorry|rather|instead|scratch|um+|uh+|erm+|hmm+|you know|yeah|yep|yup|basically|kind of|sort of|i guess|over here|first(?:ly)?|second(?:ly)?|third(?:ly)?|number (?:one|two|three)|bullet|dot|slash|underscore|hashtag|comma|period|full stop|question mark|new (?:line|paragraph)|capital|quote|emoji|literally|okay so|so yeah|hum|no no)\b|,\s*like\s*,|\blike\b(?!\s+(?:to|it|that|this|them|him|her|you|me)\b)|\bat\s+[\w-]+\.(?:com|net|org|io|co|in|me|dev|app|ai|uk|edu)\b|\b(\w+)\s+\2\b""",
        RegexOption.IGNORE_CASE,
    )

    fun canSkipModel(text: String, style: DictationStyle, maxWords: Int): Boolean {
        if (style.id !in plainStyles || style.allowRewrite) return false
        if (CleanupGuardImpl.words(text).size > maxWords) return false
        val first = text.firstOrNull() ?: return false
        if (!(first.isUpperCase() || first.isDigit())) return false
        val last = text.last()
        if (last !in ".?!") return false
        return !cues.containsMatchIn(text)
    }
}

internal object CleanupGuardImpl {
    private val assistantOpenings = listOf(
        "i'm sorry", "i am sorry", "i apologize", "i apologise", "i cannot", "i can't assist", "i can't help",
        "as an ai", "as a language model", "sure, here", "sure! here", "certainly", "here is the", "here's the",
        "here is your", "here's your", "of course",
    )
    private val nonAlnum = Regex("[^\\p{L}\\p{N}]+")

    fun words(text: String): List<String> =
        text.lowercase().replace("’", "").replace("'", "").split(nonAlnum).filter { it.isNotEmpty() }

    fun rejection(raw: String, cleaned: String, allowRewrite: Boolean, vocabulary: List<String>): String? {
        val output = cleaned.trim()
        if (output.isEmpty()) return "The model returned nothing."

        val lowerOutput = output.lowercase().replace("’", "'")
        val lowerRaw = raw.lowercase().replace("’", "'")
        if (assistantOpenings.any { lowerOutput.startsWith(it) && !lowerRaw.contains(it) }) {
            return "The model replied instead of cleaning."
        }
        if (allowRewrite) {
            return if (output.length > maxOf(raw.length * 5, 600)) "The model's output was far too long." else null
        }

        val spoken = words(raw)
        val written = words(output)
        if (written.size > (spoken.size * 1.4).toInt() + 6) return "The model added text."
        if (spoken.size >= 5 && written.size < spoken.size / 3) return "The model dropped most of the text."

        val source = HashSet(spoken)
        for (i in 0 until spoken.size - 1) source.add(spoken[i] + spoken[i + 1])
        vocabulary.forEach { source.addAll(words(it)) }
        val content = written.filter { it.length > 3 && !it.all { c -> c.isDigit() } }
        if (content.isNotEmpty()) {
            val known = content.count { w -> w in source || source.any { it.length > 3 && it.take(4) == w.take(4) } }
            val needed = if (content.size >= 3) 0.6 else 0.5
            if (known.toDouble() / content.size < needed) return "The model changed the wording too much."
        }
        return null
    }
}
