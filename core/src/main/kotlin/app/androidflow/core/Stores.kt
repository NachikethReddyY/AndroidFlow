package app.androidflow.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal val StoreJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }

/** One JSON file, loaded once, written atomically. */
internal class JsonFile<T>(private val file: File, private val serializer: KSerializer<T>, private val default: () -> T) {
    init { file.parentFile?.mkdirs() }

    fun load(): T {
        if (!file.exists()) return default()
        return try {
            StoreJson.decodeFromString(serializer, file.readText())
        } catch (e: Exception) {
            runCatching { Files.move(file.toPath(), File(file.path + ".bad").toPath(), StandardCopyOption.REPLACE_EXISTING) }
            default()
        }
    }

    fun save(value: T) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(StoreJson.encodeToString(serializer, value))
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: Exception) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

class SettingsStore(dir: File) {
    private val io = JsonFile(File(dir.also { it.mkdirs() }, "settings.json"), Settings.serializer()) { Settings() }
    private val state = MutableStateFlow(io.load())
    val settings: StateFlow<Settings> = state.asStateFlow()

    @Synchronized
    fun update(transform: (Settings) -> Settings) {
        val next = transform(state.value)
        if (next == state.value) return
        io.save(next)
        state.value = next
    }
}

class HistoryStore(dir: File) {
    companion object {
        const val MAX_ENTRIES = 2000
        const val DAILY_KEEP_DAYS = 365L
        private const val DAY_MS = 86_400_000L
    }

    private val d = dir.also { it.mkdirs() }
    private val entriesIo = JsonFile(File(d, "history.json"), ListSerializer(HistoryEntry.serializer())) { emptyList() }
    private val dailyIo = JsonFile(File(d, "history_daily.json"), MapSerializer(String.serializer(), Int.serializer())) { emptyMap() }
    private val entriesState = MutableStateFlow(entriesIo.load())
    private val dailyState = MutableStateFlow(dailyIo.load())

    val entries: StateFlow<List<HistoryEntry>> = entriesState.asStateFlow()
    /** Words dictated per day (yyyy-MM-dd → count), kept longer than the text. */
    val dailyWords: StateFlow<Map<String, Int>> = dailyState.asStateFlow()

    private fun dayKey(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toString()

    private fun deleteAudio(list: List<HistoryEntry>) {
        list.forEach { e -> e.failedAudioPath?.let { runCatching { File(it).delete() } } }
    }

    /** Newest first. */
    @Synchronized
    fun add(entry: HistoryEntry) {
        var list = (listOf(entry) + entriesState.value.filter { it.id != entry.id }).sortedByDescending { it.at }
        if (list.size > MAX_ENTRIES) {
            deleteAudio(list.drop(MAX_ENTRIES))
            list = list.take(MAX_ENTRIES)
        }
        entriesIo.save(list)
        entriesState.value = list
        if (entry.words > 0) {
            val key = dayKey(entry.at)
            val daily = dailyState.value + (key to ((dailyState.value[key] ?: 0) + entry.words))
            dailyIo.save(daily)
            dailyState.value = daily
        }
    }

    @Synchronized
    fun update(entry: HistoryEntry) {
        val old = entriesState.value.firstOrNull { it.id == entry.id } ?: return
        val list = entriesState.value.map { if (it.id == entry.id) entry else it }
        if (old.failedAudioPath != null && old.failedAudioPath != entry.failedAudioPath) deleteAudio(listOf(old))
        entriesIo.save(list)
        entriesState.value = list
    }

    @Synchronized
    fun delete(id: String) {
        val (gone, keep) = entriesState.value.partition { it.id == id }
        if (gone.isEmpty()) return
        deleteAudio(gone)
        entriesIo.save(keep)
        entriesState.value = keep
    }

    /** Drops text older than [days] (and per-day counts older than 365 days). */
    @Synchronized
    fun prune(now: Long, days: Int) {
        val cutoff = now - days.toLong() * DAY_MS
        val (old, keep) = entriesState.value.partition { it.at < cutoff }
        if (old.isNotEmpty()) {
            deleteAudio(old)
            entriesIo.save(keep)
            entriesState.value = keep
        }
        val oldest = LocalDate.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault()).minusDays(DAILY_KEEP_DAYS).toString()
        val daily = dailyState.value.filterKeys { it >= oldest }
        if (daily.size != dailyState.value.size) {
            dailyIo.save(daily)
            dailyState.value = daily
        }
    }
}

class VocabularyStore(dir: File) {
    private val io = JsonFile(File(dir.also { it.mkdirs() }, "vocabulary.json"), ListSerializer(VocabEntry.serializer())) { emptyList() }
    private val state = MutableStateFlow(io.load())
    val entries: StateFlow<List<VocabEntry>> = state.asStateFlow()

    fun vocabulary(): Vocabulary = Vocabulary(state.value)

    private fun commit(list: List<VocabEntry>) {
        val capped = list.map { it.copy(heardAs = VocabularyImpl.capVariants(it.heardAs)) }
        io.save(capped)
        state.value = capped
    }

    private fun withVariant(e: VocabEntry, heard: String, now: Long): VocabEntry {
        val i = e.heardAs.indexOfFirst { it.text.equals(heard, ignoreCase = true) }
        val variants = if (i >= 0) e.heardAs.mapIndexed { n, v -> if (n == i) v.copy(count = v.count + 1, lastSeen = now) else v }
        else e.heardAs + HeardVariant(heard, 1, now)
        return e.copy(heardAs = variants)
    }

    @Synchronized
    fun add(term: String, heardAs: String? = null) {
        val t = term.trim()
        if (t.isEmpty()) return
        val h = heardAs?.trim()?.takeIf { it.isNotEmpty() && it != t }
        val now = System.currentTimeMillis()
        val list = state.value
        val i = list.indexOfFirst { it.term.equals(t, ignoreCase = true) }
        val next = if (i < 0) {
            list + VocabEntry(t, listOfNotNull(h?.let { HeardVariant(it, 1, now) }), learned = false, addedAt = now)
        } else {
            var e = list[i]
            if (h != null && e.heardAs.none { it.text.equals(h, ignoreCase = true) }) e = withVariant(e, h, now)
            list.mapIndexed { n, old -> if (n == i) e else old }
        }
        commit(next)
    }

    @Synchronized
    fun remove(term: String) {
        val next = state.value.filterNot { it.term.equals(term, ignoreCase = true) }
        if (next.size != state.value.size) commit(next)
    }

    @Synchronized
    fun removeVariant(term: String, heard: String) {
        commit(state.value.map { e ->
            if (e.term.equals(term, ignoreCase = true)) e.copy(heardAs = e.heardAs.filterNot { it.text.equals(heard, ignoreCase = true) }) else e
        })
    }

    @Synchronized
    fun replaceAll(entries: List<VocabEntry>) = commit(entries)

    @Synchronized
    fun learn(corrections: List<CorrectionLearner.Correction>, now: Long): List<VocabEntry> {
        var list = state.value
        val changed = LinkedHashMap<String, VocabEntry>()
        for (c in corrections) {
            if (!c.confident) continue
            val term = c.corrected.trim()
            val heard = c.heard.trim()
            if (term.isEmpty() || heard.isEmpty() || heard == term) continue
            val i = list.indexOfFirst { it.term.equals(term, ignoreCase = true) }
            val updated = if (i < 0) {
                VocabEntry(term, listOf(HeardVariant(heard, 1, now)), learned = true, addedAt = now)
            } else withVariant(list[i], heard, now)
            list = if (i < 0) list + updated else list.mapIndexed { n, old -> if (n == i) updated else old }
            changed[term.lowercase()] = updated
        }
        if (changed.isEmpty()) return emptyList()
        commit(list)
        return changed.keys.mapNotNull { k -> state.value.firstOrNull { it.term.lowercase() == k } }
    }
}
