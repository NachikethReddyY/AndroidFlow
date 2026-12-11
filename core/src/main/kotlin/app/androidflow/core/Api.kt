package app.androidflow.core

import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.io.File

// ─────────────────────────────────────────────────────────────────────────────
// Shared contracts. Every module codes against these signatures; keep them
// stable. Bodies marked TODO are filled in by the core text work.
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
    val NATURAL: DictationStyle get() = TODO()
    val MESSAGE: DictationStyle get() = TODO()
    val VERY_CASUAL: DictationStyle get() = TODO()
    val FORMAL: DictationStyle get() = TODO()
    val EMAIL: DictationStyle get() = TODO()
    val NOTES: DictationStyle get() = TODO()
    val CODE: DictationStyle get() = TODO()
    val builtIns: List<DictationStyle> get() = TODO()
    fun byId(id: String, custom: List<DictationStyle> = emptyList()): DictationStyle = TODO()
    /** Styles that only need tidying (no reformatter pass) unless the text has list/format cues. */
    fun isPlain(style: DictationStyle): Boolean = TODO()
}

@Serializable
data class AppRule(val packageName: String, val styleId: String)

object AppRules {
    /** e.g. WhatsApp/Messages/Telegram → message, Gmail/Outlook → email, Keep/Docs → notes. */
    val defaults: List<AppRule> get() = TODO()
    fun styleIdFor(packageName: String?, rules: List<AppRule>, fallbackStyleId: String): String = TODO()
}

// ── Text rules, guard, prompts ───────────────────────────────────────────────

object TextRules {
    /**
     * Deterministic cleanup applied before (and instead of) any model:
     * spoken commands ("new line", "new paragraph", "scratch that", paired quotes),
     * spoken symbols ("hashtag", "at sign", "forward slash", ...), hesitation sounds
     * (um, uh, erm), vocabulary replacement, whitespace and capitalisation fixes.
     */
    fun apply(raw: String, vocabulary: Vocabulary): String = TODO()
}

object CleanupNeed {
    const val MAXIMUM_WORDS = 25
    /** True when a short, already-punctuated sentence in a plain style can skip the models. */
    fun canSkipModel(text: String, style: DictationStyle): Boolean = TODO()
}

object CleanupGuard {
    /** null when [cleaned] is still the speaker's message, otherwise the reason it was refused. */
    fun rejection(raw: String, cleaned: String, allowRewrite: Boolean = false, vocabulary: List<String> = emptyList()): String? = TODO()
    fun words(text: String): List<String> = TODO()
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
    fun messages(text: String, style: DictationStyle, terms: List<String>): List<ChatMessage> = TODO()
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
    fun replaceHeard(text: String): String = TODO()
}

object VocabularyCsv {
    /** `term,heard_as` rows, one per variant (a term with no variants gets one row with empty heard_as). */
    fun export(entries: List<VocabEntry>): String = TODO()
    fun import(csv: String): List<VocabEntry> = TODO()
}

object CorrectionLearner {
    /**
     * @param confident sounds alike and looks like a name/term → add automatically;
     *   otherwise only suggest.
     */
    data class Correction(val heard: String, val corrected: String, val confident: Boolean)

    /** Word-aligns what was inserted with what the field holds after the user's edits. */
    fun learn(inserted: String, edited: String): List<Correction> = TODO()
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

/**
 * raw → TextRules → (skip if CleanupNeed) → cleanup → guard → reformat (non-plain styles
 * or list/format cues) → guard. Any failure, timeout or rejection keeps the previous stage's
 * text, so text is never lost.
 */
class DictationPipeline(
    private val cleanup: Refiner?,
    private val reformatter: Refiner?,
    private val timeoutMs: Long = 8_000,
) {
    suspend fun process(raw: String, style: DictationStyle, vocabulary: Vocabulary): PipelineResult = TODO()
}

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

class SettingsStore(dir: File) {
    val settings: StateFlow<Settings> get() = TODO()
    fun update(transform: (Settings) -> Settings): Unit = TODO()
}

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

class HistoryStore(dir: File) {
    val entries: StateFlow<List<HistoryEntry>> get() = TODO()
    fun add(entry: HistoryEntry): Unit = TODO()
    fun update(entry: HistoryEntry): Unit = TODO()
    fun delete(id: String): Unit = TODO()
    /** Drops text older than [days]; keeps per-day word counts for stats. */
    fun prune(now: Long, days: Int): Unit = TODO()
    /** Words dictated per day (yyyy-MM-dd → count), kept longer than the text. */
    val dailyWords: StateFlow<Map<String, Int>> get() = TODO()
}

class VocabularyStore(dir: File) {
    val entries: StateFlow<List<VocabEntry>> get() = TODO()
    fun vocabulary(): Vocabulary = TODO()
    fun add(term: String, heardAs: String? = null): Unit = TODO()
    fun remove(term: String): Unit = TODO()
    fun removeVariant(term: String, heard: String): Unit = TODO()
    fun replaceAll(entries: List<VocabEntry>): Unit = TODO()
    /** Applies confident corrections (adds term or a new heard-as variant, bumps counts); returns what changed. */
    fun learn(corrections: List<CorrectionLearner.Correction>, now: Long): List<VocabEntry> = TODO()
}
