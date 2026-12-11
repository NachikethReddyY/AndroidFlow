package app.androidflow.core

import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.io.File

// ─────────────────────────────────────────────────────────────────────────────
// Shared contracts. Every module codes against these signatures; keep them
// stable. Implemented in the sibling files of this package.
// ─────────────────────────────────────────────────────────────────────────────

// ── Styles ───────────────────────────────────────────────────────────────────

@Serializable
data class DictationStyle(
    val id: String,
    val name: String,
    /** Plain-English instructions for the reformatter model. */
    val instructions: String,
    /** Rewrite freely (e.g. "edit selection by voice"); the guard only checks length. */
    val allowRewrite: Boolean = false,
    val builtIn: Boolean = true,
)

object Styles {
    val NATURAL = DictationStyle("natural", "Natural", "Write naturally with correct punctuation. Keep the speaker's words.")
    val MESSAGE = DictationStyle("message", "Casual message", "This is a relaxed chat message. Keep the casual wording, slang and contractions.")
    val VERY_CASUAL = DictationStyle("very-casual", "Very casual", "This is a very casual chat message. Keep the wording exactly and use light punctuation.")
    val FORMAL = DictationStyle("formal", "Formal", "Write formally and professionally. Use complete sentences and expand contractions.")
    val EMAIL = DictationStyle("email", "Email", "This is an email. Put a greeting and a sign-off on their own lines, use short paragraphs and professional punctuation.")
    val NOTES = DictationStyle("notes", "Notes", "These are notes. When the speaker lists things, use a bulleted or numbered list. Keep it concise.")
    val CODE = DictationStyle("code", "Code and AI prompts", "This is for a developer tool or AI coding assistant. Keep technical terms, file names, commands and identifiers exactly.")
    val builtIns: List<DictationStyle> get() = listOf(NATURAL, MESSAGE, VERY_CASUAL, FORMAL, EMAIL, NOTES, CODE)
    fun byId(id: String, custom: List<DictationStyle> = emptyList()): DictationStyle =
        builtIns.firstOrNull { it.id == id } ?: custom.firstOrNull { it.id == id } ?: NATURAL
    /** Styles that only need tidying (no reformatter pass) unless the text has list/format cues. */
    fun isPlain(style: DictationStyle): Boolean = style.id in CleanupNeedImpl.plainStyles

    /**
     * S1-mini handles every built-in style itself through its control line; the reformatter
     * only runs for custom styles and rewrite / edit-by-voice.
     */
    fun needsReformatter(style: DictationStyle): Boolean = !style.builtIn || style.allowRewrite
}

/** Same as [Styles.needsReformatter]. */
fun needsReformatter(style: DictationStyle): Boolean = Styles.needsReformatter(style)

@Serializable
data class AppRule(val packageName: String, val styleId: String)

object AppRules {
    /** e.g. WhatsApp/Messages/Telegram → message, Gmail/Outlook → email, Keep/Docs → notes. */
    val defaults: List<AppRule> = listOf(
        "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.thoughtcrime.securesms",
        "com.google.android.apps.messaging", "com.samsung.android.messaging", "com.facebook.orca",
        "com.discord", "com.Slack", "com.instagram.android", "com.google.android.apps.dynamite",
    ).map { AppRule(it, "message") } + listOf(
        "com.google.android.gm", "com.microsoft.office.outlook", "ch.protonmail.android",
        "com.yahoo.mobile.client.android.mail",
    ).map { AppRule(it, "email") } + listOf(
        "com.google.android.keep", "com.google.android.apps.docs.editors.docs", "com.samsung.android.app.notes",
        "md.obsidian", "com.microsoft.office.onenote",
    ).map { AppRule(it, "notes") } + listOf(
        "com.termux", "com.github.android", "com.foxdebug.acode", "com.rhmsoft.code",
    ).map { AppRule(it, "code") }

    fun styleIdFor(packageName: String?, rules: List<AppRule>, fallbackStyleId: String): String {
        if (packageName == null) return fallbackStyleId
        return rules.firstOrNull { it.packageName.equals(packageName, ignoreCase = true) }?.styleId ?: fallbackStyleId
    }
}

// ── Text rules, guard, prompts ───────────────────────────────────────────────

object TextRules {
    /**
     * Deterministic cleanup applied before (and instead of) any model:
     * spoken commands ("new line", "new paragraph", "scratch that", paired quotes),
     * spoken symbols ("hashtag", "at sign", "forward slash", ...), hesitation sounds
     * (um, uh, erm), vocabulary replacement, whitespace and capitalisation fixes.
     */
    fun apply(raw: String, vocabulary: Vocabulary): String {
        var t = raw.trim()
        if (t.isEmpty()) return ""
        t = TextRulesImpl.applySpokenCommands(t)
        t = SpokenSymbolsImpl.apply(t)
        t = TextRulesImpl.removeFillers(t)
        t = vocabulary.replaceHeard(t)
        return TextRulesImpl.tidy(t, capitalize = true)
    }
}

object CleanupNeed {
    const val MAXIMUM_WORDS = 25
    /** True when a short, already-punctuated sentence in a plain style can skip the models. */
    fun canSkipModel(text: String, style: DictationStyle): Boolean =
        CleanupNeedImpl.canSkipModel(text.trim(), style, MAXIMUM_WORDS)
}

object CleanupGuard {
    /** null when [cleaned] is still the speaker's message, otherwise the reason it was refused. */
    fun rejection(raw: String, cleaned: String, allowRewrite: Boolean = false, vocabulary: List<String> = emptyList()): String? =
        CleanupGuardImpl.rejection(raw, cleaned, allowRewrite, vocabulary)
    fun words(text: String): List<String> = CleanupGuardImpl.words(text)
}

data class ChatMessage(val role: String, val content: String)

/** S1-mini takes a fixed system prompt and a control line; it ignores free instructions. */
object S1MiniPrompt {
    /** The model was trained on exactly this wording; changing it garbles output. */
    const val SYSTEM = "You are a text normalizer for speech-to-text transcripts. The input begins with a control line specifying the styling, structure, and context settings; clean the transcript to match those settings and output only the cleaned text."

    fun controlLine(style: DictationStyle): String {
        val styling = when (style.id) {
            "very-casual" -> "casual"
            "message" -> "semi-casual"
            "formal" -> "formal"
            else -> "semi-formal"
        }
        val structure = if (style.id == "notes") "lists" else "prose"
        val context = if (style.id == "email") "email" else "general"
        return "[Styling: $styling] [Structure: $structure] [Context: $context]"
    }

    /** Raw ChatML prompt; the assistant turn opens with an empty think block (thinking off). */
    fun build(transcript: String, style: DictationStyle): String =
        "<|im_start|>system\n$SYSTEM<|im_end|>\n<|im_start|>user\n${controlLine(style)}\n$transcript<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n"

    val stop: List<String> = listOf("<|im_end|>", "<|im_start|>")
}

/** Messages for the reformatter (Qwen3 / Gemma). Examples go in as earlier turns, as on the Mac. */
object ReformatPrompt {
    fun messages(text: String, style: DictationStyle, terms: List<String>): List<ChatMessage> =
        ReformatPromptImpl.messages(text, style, terms)
}

// ── Vocabulary and learning ──────────────────────────────────────────────────

@Serializable
data class HeardVariant(val text: String, val count: Int = 1, val lastSeen: Long = 0)

/** A term the user wants written one way, with every way it has been misheard. */
@Serializable
data class VocabEntry(
    val term: String,
    val heardAs: List<HeardVariant> = emptyList(),
    /** Added automatically from a correction (shown with an Undo / "learned" badge). */
    val learned: Boolean = false,
    val addedAt: Long = 0,
)

class Vocabulary(val entries: List<VocabEntry>) {
    val terms: List<String> get() = entries.map { it.term }
    /** Whole-word, case-insensitive replacement of each heard variant with its term. */
    fun replaceHeard(text: String): String = VocabularyImpl.replaceHeard(text, entries)
}

object VocabularyCsv {
    /** `term,heard_as` rows, one per variant (a term with no variants gets one row with empty heard_as). */
    fun export(entries: List<VocabEntry>): String = VocabularyCsvImpl.export(entries)
    fun import(csv: String): List<VocabEntry> = VocabularyCsvImpl.import(csv)
}

object CorrectionLearner {
    /**
     * @param confident sounds alike and looks like a name/term → add automatically;
     *   otherwise only suggest.
     */
    data class Correction(val heard: String, val corrected: String, val confident: Boolean)

    /** Word-aligns what was inserted with what the field holds after the user's edits. */
    fun learn(inserted: String, edited: String): List<Correction> = LearnerImpl.learn(inserted, edited)
}

// ── Pipeline ─────────────────────────────────────────────────────────────────

/** Speech to text for one finished recording (16 kHz mono floats in -1..1). */
interface SpeechRecognizer : AutoCloseable {
    fun transcribe(samples: FloatArray, sampleRate: Int = 16_000): String
}

/** A text model pass (S1-mini cleanup or the reformatter). Throws on failure. */
fun interface Refiner {
    suspend fun refine(text: String, style: DictationStyle, terms: List<String>): String
}

data class PipelineResult(
    /** What gets inserted. */
    val text: String,
    val raw: String,
    val rulesText: String,
    val usedCleanup: Boolean,
    val usedReformat: Boolean,
    /** Why a model pass was skipped or refused, for the failure notice. */
    val notice: String?,
    val timingsMs: Map<String, Long>,
)

// ── Persistent stores (JSON files in the app's private directory) ───────────

enum class NoiseMode { OFF, GENTLE, FULL }

@Serializable
data class Settings(
    val noise: NoiseMode = NoiseMode.GENTLE,
    val defaultStyleId: String = "natural",
    val appRules: List<AppRule> = emptyList(),
    val customStyles: List<DictationStyle> = emptyList(),
    /** Chosen model per kind; null means use Compatibility.recommendedPack. */
    val asrModelId: String? = null,
    val cleanupModelId: String? = null,
    val reformatModelId: String? = null,
    val cleanupEnabled: Boolean = true,
    val reformatEnabled: Boolean = true,
    val autoLearn: Boolean = true,
    val bubbleEnabled: Boolean = true,
    val bubbleRight: Boolean = true,
    val bubbleYFraction: Float = 0.6f,
    val bubbleSizeDp: Int = 56,
    val holdToTalk: Boolean = false,
    val maxRecordingMinutes: Int = 5,
    val haptics: Boolean = true,
    val sounds: Boolean = false,
    val keepWarmMinutes: Int = 3,
    val historyDays: Int = 3,
    val setupDone: Boolean = false,
)


@Serializable
data class HistoryEntry(
    val id: String,
    val at: Long,
    val raw: String,
    val text: String,
    val appPackage: String? = null,
    val styleId: String,
    val words: Int,
    /** WAV kept for Retry when transcription failed. */
    val failedAudioPath: String? = null,
    val notice: String? = null,
)


