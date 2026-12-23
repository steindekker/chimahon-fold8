package chimahon.hoshi

import hoshi.card.setup.InstalledAudioIdentity
import hoshi.card.setup.SetupAsset
import hoshi.card.setup.SetupCatalog
import hoshi.card.setup.SetupManifest
import hoshi.card.setup.SetupSentence
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HoshiLocalAudioUpdaterTest {

    @Test
    fun refusesToCheckOrDownloadWhenUsingSharedHoshiReaderAudio() = runBlocking {
        val dir = Files.createTempDirectory("chimahon-audio-shared").toFile()
        var manifestFetched = false
        var installedCalled = false
        try {
            val updater = HoshiLocalAudioUpdater(
                audioDir = dir,
                catalogUrl = { "http://127.0.0.1:1/setup.json" },
                isCatalogAvailable = { true },
                fetchManifest = {
                    manifestFetched = true
                    manifestWith(SetupAsset("android.db", 10L, "abc", version = "v2"))
                },
                openConnection = { error("should not open connection") },
                readInstalledIdentity = { null },
                isUsingSharedAudio = { true },
                onInstalled = { _, _ -> installedCalled = true },
            )

            assertEquals(HoshiAudioUpdateState.SharedFromHoshiReader, updater.checkForUpdate())
            assertEquals(HoshiAudioUpdateState.SharedFromHoshiReader, updater.installOrUpdate())
            assertFalse(manifestFetched)
            assertFalse(installedCalled)
            assertFalse(File(dir, "android.db").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun checksStandaloneVersionShaAndLegacySizeFallback() = runBlocking {
        val dir = Files.createTempDirectory("chimahon-audio-check").toFile()
        val asset = SetupAsset(file = "android.db", size = 500L, sha256 = "deadbeef", version = "2026-12-20")
        var currentIdentity: InstalledAudioIdentity? = null
        try {
            val updater = HoshiLocalAudioUpdater(
                audioDir = dir,
                catalogUrl = { "http://127.0.0.1:1/setup.json" },
                isCatalogAvailable = { true },
                fetchManifest = { manifestWith(asset) },
                openConnection = { error("not needed") },
                readInstalledIdentity = { currentIdentity },
                isUsingSharedAudio = { false },
                onInstalled = { _, _ -> },
            )

            // Not installed yet -> first install update available
            val first = updater.checkForUpdate()
            assertEquals(
                HoshiAudioUpdateState.UpdateAvailable(asset, isFirstInstall = true, installedVersionUnknown = false),
                first,
            )

            // Matching sha256 -> up to date
            currentIdentity = InstalledAudioIdentity(version = "2026-12-20", sha256 = "DEADBEEF", sizeBytes = 500L)
            assertEquals(HoshiAudioUpdateState.UpToDate(asset), updater.checkForUpdate())

            // Legacy DB without version/sha256 and different size -> update available with unknown flag
            currentIdentity = InstalledAudioIdentity(version = null, sha256 = null, sizeBytes = 750L)
            assertEquals(
                HoshiAudioUpdateState.UpdateAvailable(asset, isFirstInstall = false, installedVersionUnknown = true),
                updater.checkForUpdate(),
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun atomicReplacementPreservesExistingDbOnFailureAndSwapsOnSuccess() = runBlocking {
        val dir = Files.createTempDirectory("chimahon-audio-swap").toFile()
        val existingBytes = "old-standalone-db".toByteArray()
        val newBytes = "trimmed-standalone-audio-db".toByteArray()
        val targetFile = File(dir, "android.db").apply { writeBytes(existingBytes) }
        val asset = SetupAsset(
            file = "android.db",
            size = newBytes.size.toLong(),
            sha256 = sha256(newBytes),
            version = "2026-12-20",
        )
        var serveCorrupt = true
        val server = LocalByteServer { path ->
            if (path == "/android.db") {
                200 to (if (serveCorrupt) ByteArray(newBytes.size) { 3 } else newBytes)
            } else {
                404 to ByteArray(0)
            }
        }
        var installedAsset: SetupAsset? = null
        try {
            val updater = HoshiLocalAudioUpdater(
                audioDir = dir,
                catalogUrl = { "${server.baseUrl}/setup.json" },
                isCatalogAvailable = { true },
                fetchManifest = { manifestWith(asset) },
                openConnection = { it.openConnection() as HttpURLConnection },
                readInstalledIdentity = {
                    InstalledAudioIdentity(version = "v1", sha256 = "old", sizeBytes = existingBytes.size.toLong())
                },
                isUsingSharedAudio = { false },
                onInstalled = { file, a ->
                    assertEquals(targetFile.absolutePath, file.absolutePath)
                    installedAsset = a
                },
            )

            // Damaged download leaves existing DB untouched
            val failed = updater.installOrUpdate(asset)
            assertTrue(failed is HoshiAudioUpdateState.Failed)
            assertArrayEquals(existingBytes, targetFile.readBytes())
            assertNull(installedAsset)
            assertFalse(File(dir, "android.db.download").exists())

            // Valid download atomically swaps and records metadata
            serveCorrupt = false
            val updated = updater.installOrUpdate(asset)
            assertEquals(HoshiAudioUpdateState.Updated, updated)
            assertArrayEquals(newBytes, targetFile.readBytes())
            assertEquals(asset, installedAsset)
            assertFalse(File(dir, "android.db.download").exists())
            assertFalse(File(dir, "android.db.download.version").exists())
        } finally {
            server.close()
            dir.deleteRecursively()
        }
    }

    private fun manifestWith(audio: SetupAsset?): SetupManifest {
        val dummy = SetupAsset("dummy", 1L, "00")
        return SetupManifest(
            format = SetupCatalog.FORMAT,
            sentence = SetupSentence(accent = dummy, dictionary = dummy),
            audio = audio,
        )
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private class LocalByteServer(
        private val handler: (path: String) -> Pair<Int, ByteArray>,
    ) : AutoCloseable {
        private val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        val baseUrl: String get() = "http://127.0.0.1:${socket.localPort}"

        init {
            thread(isDaemon = true, name = "chimahon-test-http") {
                while (!socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { client.use(::serve) }
                }
            }
        }

        private fun serve(client: Socket) {
            val input = BufferedInputStream(client.getInputStream())
            val requestLine = input.readLine() ?: return
            while (input.readLine()?.isNotEmpty() == true) { /* drain headers */ }
            val path = requestLine.split(' ').getOrElse(1) { "/" }.substringBefore('?')
            val (status, body) = handler(path)
            val head = "HTTP/1.1 $status OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
            client.getOutputStream().apply {
                write(head.toByteArray())
                write(body)
                flush()
            }
        }

        override fun close() {
            socket.close()
        }

        private fun InputStream.readLine(): String? {
            val out = ByteArrayOutputStream()
            while (true) {
                val byte = read()
                if (byte < 0) return if (out.size() == 0) null else out.toString(Charsets.UTF_8.name())
                if (byte == '\n'.code) return out.toString(Charsets.UTF_8.name()).trimEnd('\r')
                out.write(byte)
            }
        }
    }
}
