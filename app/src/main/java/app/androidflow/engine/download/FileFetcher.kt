package app.androidflow.engine.download

import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import javax.net.ssl.SSLException

/** A download failure with a message fit to show the user. [transient] failures are retried. */
class DownloadException(val userMessage: String, val transient: Boolean, cause: Throwable? = null) :
    IOException(userMessage, cause)

class DownloadCancelled : IOException("Download cancelled")

/**
 * Downloads one file over HttpURLConnection: follows redirects (Hugging Face to its CDN, GitHub to
 * objects.githubusercontent), resumes `<dest>.part` with a Range request, hashes while writing,
 * checks size and SHA-256, then renames atomically. A `<name>.verified` sidecar records that a
 * file passed, so later runs skip hashing. No Android imports, so it runs in JVM tests.
 */
class FileFetcher(
    private val sleeper: (Long) -> Unit = { Thread.sleep(it) },
    private val retries: Int = 3,
    private val backoffMs: (attempt: Int) -> Long = { 1_000L shl it },
    private val connectTimeoutMs: Int = 20_000,
    private val readTimeoutMs: Int = 30_000,
) {
    /**
     * @param progress called with the bytes of this file now on disk (also once at the start, for resumed files)
     * @param verifying called before a slow hash of a file that is already on disk
     */
    fun fetch(
        url: String,
        dest: File,
        expectedBytes: Long,
        sha256: String?,
        progress: (Long) -> Unit = {},
        verifying: () -> Unit = {},
        cancelled: () -> Boolean = { false },
    ) {
        dest.parentFile?.mkdirs()
        var attempt = 0
        while (true) {
            if (cancelled()) throw DownloadCancelled()
            try {
                attemptOnce(url, dest, expectedBytes, sha256, progress, verifying, cancelled)
                return
            } catch (e: DownloadCancelled) {
                throw e
            } catch (e: Throwable) {
                if (cancelled()) throw DownloadCancelled()
                val failure = translate(e)
                if (!failure.transient || attempt >= retries) throw failure
                sleeper(backoffMs(attempt))
                attempt++
            }
        }
    }

    private fun attemptOnce(
        url: String, dest: File, expected: Long, sha: String?,
        progress: (Long) -> Unit, verifying: () -> Unit, cancelled: () -> Boolean,
    ) {
        val sidecar = sidecarFor(dest)
        if (dest.exists() && dest.length() == expected) {
            if (sidecar.exists() && sidecar.readText().trim() == expected.toString()) { progress(expected); return }
            if (sha == null) { sidecar.writeText(expected.toString()); progress(expected); return }
            verifying()
            if (sha256Of(dest, cancelled).equals(sha, ignoreCase = true)) {
                sidecar.writeText(expected.toString()); progress(expected); return
            }
            dest.delete()
        } else if (dest.exists()) dest.delete()
        sidecar.delete()

        val part = File(dest.path + ".part")
        var existing = if (part.exists()) part.length() else 0L
        if (existing > expected) { part.delete(); existing = 0 }

        val digest = MessageDigest.getInstance("SHA-256")
        if (existing < expected) {
            val conn = open(url, existing)
            try {
                val code = conn.responseCode
                when {
                    code == 206 -> Unit
                    code == 200 -> { if (existing > 0) { part.delete(); existing = 0 } }
                    code == 416 -> { part.delete(); throw DownloadException("The download was interrupted.", true) }
                    code == 404 -> throw DownloadException("The model file was not found on the server.", false)
                    code in 400..499 -> throw DownloadException("The download server refused the request (HTTP $code).", false)
                    else -> throw DownloadException("The download server had a problem (HTTP $code). Try again later.", true)
                }
                if (existing > 0 && sha != null) { verifying(); hashInto(digest, part, cancelled) }
                progress(existing)
                var written = existing
                var reported = existing
                val buf = ByteArray(64 * 1024)
                java.io.FileOutputStream(part, existing > 0).use { out ->
                    conn.inputStream.use { input ->
                        while (true) {
                            if (cancelled()) throw DownloadCancelled()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            written += n
                            if (written - reported >= PROGRESS_STEP) { progress(written); reported = written }
                        }
                    }
                }
                progress(written)
            } finally {
                conn.disconnect()
            }
        } else if (sha != null) {
            verifying(); hashInto(digest, part, cancelled)
        }

        val size = part.length()
        if (size < expected) throw DownloadException("The download was interrupted.", true)
        if (size > expected) { part.delete(); throw DownloadException("The download was damaged, try again.", false) }
        if (sha != null && !hex(digest.digest()).equals(sha, ignoreCase = true)) {
            part.delete()
            throw DownloadException("The download was damaged, try again.", false)
        }
        Files.move(part.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE)
        sidecar.writeText(expected.toString())
    }

    private fun open(url: String, from: Long): HttpURLConnection {
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.setRequestProperty("User-Agent", "AndroidFlow")
            conn.setRequestProperty("Accept-Encoding", "identity")
            if (from > 0) conn.setRequestProperty("Range", "bytes=$from-")
            val code = conn.responseCode
            if (code in intArrayOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location == null) throw DownloadException("The download server sent a bad redirect.", false)
                current = URL(URL(current), location).toString()
            } else return conn
        }
        throw DownloadException("The download server redirected too many times.", false)
    }

    private fun translate(e: Throwable): DownloadException = when {
        e is DownloadException -> e
        e is UnknownHostException || e is ConnectException ->
            DownloadException("No internet connection. Check your connection and try again.", true, e)
        e is SocketTimeoutException -> DownloadException("The connection timed out. Check your connection and try again.", true, e)
        e is SSLException -> DownloadException("A secure connection could not be made. Try again.", true, e)
        e is InterruptedIOException -> DownloadException("The download was interrupted.", true, e)
        e is IOException && e.message?.contains("No space left", ignoreCase = true) == true ->
            DownloadException("Not enough storage space on this phone.", false, e)
        e is IOException -> DownloadException("The download was interrupted.", true, e)
        else -> DownloadException(e.message ?: "The download failed.", false, e)
    }

    companion object {
        private const val MAX_REDIRECTS = 8
        private const val PROGRESS_STEP = 256 * 1024

        fun sidecarFor(dest: File) = File(dest.parentFile, dest.name + ".verified")

        private fun hashInto(digest: MessageDigest, file: File, cancelled: () -> Boolean) {
            file.inputStream().use { input ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    if (cancelled()) throw DownloadCancelled()
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                }
            }
        }

        fun sha256Of(file: File, cancelled: () -> Boolean = { false }): String {
            val d = MessageDigest.getInstance("SHA-256")
            hashInto(d, file, cancelled)
            return hex(d.digest())
        }

        private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    }
}
