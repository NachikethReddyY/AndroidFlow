package app.androidflow.engine

import app.androidflow.core.ModelFile
import app.androidflow.engine.download.DownloadCancelled
import app.androidflow.engine.download.DownloadException
import app.androidflow.engine.download.FileFetcher
import app.androidflow.engine.download.ModelDownloader
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class FileFetcherTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: TinyServer
    private val payload = ByteArray(1_000_000) { (it * 31 + it / 7).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }
    private val rangeHeaders = mutableListOf<String?>()
    private val fetcher = FileFetcher(sleeper = {}, backoffMs = { 0 })
    private var failFirst = 0

    private val base get() = "http://127.0.0.1:${server.port}"

    @Before fun start() {
        server = TinyServer { path, headers ->
            when (path) {
                "/file" -> {
                    val range = headers["range"]
                    rangeHeaders += range
                    if (failFirst > 0) { failFirst--; Reply(503) }
                    else if (range != null) {
                        val from = range.removePrefix("bytes=").removeSuffix("-").toInt()
                        Reply(206, mapOf("Content-Range" to "bytes $from-${payload.size - 1}/${payload.size}"), payload.copyOfRange(from, payload.size))
                    } else Reply(200, body = payload)
                }
                "/redirect" -> Reply(302, mapOf("Location" to "/file"))
                "/redirect2" -> Reply(307, mapOf("Location" to "$base/redirect"))
                else -> Reply(404)
            }
        }
    }

    @After fun stop() = server.close()

    @Test fun fullDownload() {
        val dest = File(tmp.root, "m/a.bin")
        val seen = mutableListOf<Long>()
        fetcher.fetch("$base/file", dest, payload.size.toLong(), sha, progress = { seen += it })
        assertArrayEquals(payload, dest.readBytes())
        assertFalse(File(dest.path + ".part").exists())
        assertTrue(FileFetcher.sidecarFor(dest).exists())
        assertEquals(payload.size.toLong(), seen.last())
    }

    @Test fun resumesPartialWithRange() {
        val dest = File(tmp.root, "a.bin")
        File(dest.path + ".part").writeBytes(payload.copyOf(300_000))
        fetcher.fetch("$base/file", dest, payload.size.toLong(), sha)
        assertEquals(listOf<String?>("bytes=300000-"), rangeHeaders)
        assertArrayEquals(payload, dest.readBytes())
    }

    @Test fun checksumMismatchDeletesAndSaysDamaged() {
        val dest = File(tmp.root, "a.bin")
        val e = assertThrows(DownloadException::class.java) {
            fetcher.fetch("$base/file", dest, payload.size.toLong(), "0".repeat(64))
        }
        assertTrue(e.userMessage.contains("damaged, try again"))
        assertFalse(dest.exists())
        assertFalse(File(dest.path + ".part").exists())
    }

    @Test fun followsRedirects() {
        val dest = File(tmp.root, "a.bin")
        fetcher.fetch("$base/redirect2", dest, payload.size.toLong(), sha)
        assertArrayEquals(payload, dest.readBytes())
    }

    @Test fun retriesTransientErrors() {
        failFirst = 2
        val dest = File(tmp.root, "a.bin")
        fetcher.fetch("$base/file", dest, payload.size.toLong(), null)
        assertEquals(3, rangeHeaders.size)
        assertTrue(dest.exists())
    }

    @Test fun givesUpAfterThreeRetries() {
        failFirst = 10
        assertThrows(DownloadException::class.java) {
            fetcher.fetch("$base/file", File(tmp.root, "a.bin"), payload.size.toLong(), null)
        }
        assertEquals(4, rangeHeaders.size)
    }

    @Test fun cancelKeepsPartFile() {
        val dest = File(tmp.root, "a.bin")
        var calls = 0
        assertThrows(DownloadCancelled::class.java) {
            fetcher.fetch("$base/file", dest, payload.size.toLong(), sha, cancelled = { ++calls > 3 })
        }
        assertFalse(dest.exists())
        assertTrue(File(dest.path + ".part").exists())
    }

    @Test fun skipsVerifiedFileWithoutNetwork() {
        val dest = File(tmp.root, "a.bin")
        fetcher.fetch("$base/file", dest, payload.size.toLong(), sha)
        rangeHeaders.clear()
        fetcher.fetch("$base/file", dest, payload.size.toLong(), sha)
        assertTrue(rangeHeaders.isEmpty())
    }

    @Test fun modelDownloaderReportsTotalsAndChecksStorage() {
        val files = listOf(
            ModelFile("a.bin", "$base/file", payload.size.toLong(), sha),
            ModelFile("b.txt", "$base/redirect", payload.size.toLong(), null),
        )
        val last = LongArray(2)
        val listener = object : ModelDownloader.Listener {
            override fun onProgress(bytesDone: Long, bytesTotal: Long) { last[0] = bytesDone; last[1] = bytesTotal }
            override fun onVerifying() {}
        }
        val e = assertThrows(DownloadException::class.java) {
            ModelDownloader(fetcher, freeSpace = { 1000L }).download(files, File(tmp.root, "x"), listener)
        }
        assertTrue(e.userMessage.startsWith("Not enough storage"))
        ModelDownloader(fetcher, freeSpace = { Long.MAX_VALUE }).download(files, File(tmp.root, "x"), listener)
        assertEquals(2_000_000L, last[0]); assertEquals(2_000_000L, last[1])
    }
}

/** Minimal HTTP/1.1 server (the JDK's HttpServer is not on the Android unit-test classpath). */
private class Reply(val status: Int, val headers: Map<String, String> = emptyMap(), val body: ByteArray = ByteArray(0))

private class TinyServer(private val handler: (String, Map<String, String>) -> Reply) : AutoCloseable {
    private val socket = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
    val port get() = socket.localPort

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val c = try { socket.accept() } catch (e: Exception) { break }
                thread(isDaemon = true) { c.use { serve(it) } }
            }
        }
    }

    private fun serve(c: java.net.Socket) {
        val reader = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val path = reader.readLine()?.split(" ")?.getOrNull(1) ?: return
        val headers = HashMap<String, String>()
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            val i = line.indexOf(':')
            headers[line.substring(0, i).lowercase()] = line.substring(i + 1).trim()
        }
        val r = handler(path, headers)
        val head = StringBuilder("HTTP/1.1 ${r.status} X\r\nContent-Length: ${r.body.size}\r\nConnection: close\r\n")
        r.headers.forEach { (k, v) -> head.append("$k: $v\r\n") }
        head.append("\r\n")
        val out = c.getOutputStream()
        try { out.write(head.toString().toByteArray(Charsets.ISO_8859_1)); out.write(r.body); out.flush() } catch (_: java.io.IOException) {}
    }

    override fun close() = socket.close()
}
