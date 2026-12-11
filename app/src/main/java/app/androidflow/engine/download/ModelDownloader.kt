package app.androidflow.engine.download

import app.androidflow.core.ModelFile
import java.io.File

/** Downloads every file of one model, one after another, reporting progress across all of them. */
class ModelDownloader(
    private val fetcher: FileFetcher = FileFetcher(),
    private val freeSpace: () -> Long,
    private val reserveBytes: Long = 200L * 1024 * 1024,
) {
    interface Listener {
        fun onProgress(bytesDone: Long, bytesTotal: Long)
        fun onVerifying()
    }

    fun download(files: List<ModelFile>, dir: File, listener: Listener, cancelled: () -> Boolean = { false }) {
        dir.mkdirs()
        val total = files.sumOf { it.bytes }
        val remaining = files.sumOf { f ->
            val dest = File(dir, f.name)
            if (dest.exists() && dest.length() == f.bytes) 0L
            else f.bytes - File(dir, f.name + ".part").let { if (it.exists()) minOf(it.length(), f.bytes) else 0L }
        }
        if (remaining > 0 && freeSpace() < remaining + reserveBytes) {
            val needMb = (remaining + reserveBytes) / (1024 * 1024)
            throw DownloadException("Not enough storage. Free up about $needMb MB and try again.", false)
        }
        var completed = 0L
        for (f in files) {
            fetcher.fetch(
                url = f.url, dest = File(dir, f.name), expectedBytes = f.bytes, sha256 = f.sha256,
                progress = { listener.onProgress(completed + it, total) },
                verifying = { listener.onVerifying() },
                cancelled = cancelled,
            )
            completed += f.bytes
            listener.onProgress(completed, total)
        }
    }
}
