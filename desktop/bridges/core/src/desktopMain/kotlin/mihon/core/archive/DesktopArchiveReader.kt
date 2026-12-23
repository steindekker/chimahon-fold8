package mihon.core.archive

import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipFile

/**
 * Pure-JVM desktop implementation of [ArchiveReader] using [ZipFile],
 * replacing Android's `Os.mmap` + native `libarchive` JNI implementation.
 */
class ArchiveReader(pfd: ParcelFileDescriptor) : Closeable {
    val size: Long = pfd.statSize

    var encrypted: Boolean = false
        private set
    var wrongPassword: Boolean? = null
        private set
    val archiveHashCode: Int = pfd.hashCode()

    @PublishedApi
    internal val zipFile: ZipFile = ZipFile(
        requireNotNull(pfd.file) { "Desktop ArchiveReader requires a file-backed ParcelFileDescriptor" },
        StandardCharsets.UTF_8,
    )

    inline fun <T> useEntries(block: (Sequence<ArchiveEntry>) -> T): T {
        val entries = zipFile.entries().asSequence().map { entry ->
            ArchiveEntry(
                name = entry.name,
                isFile = !entry.isDirectory,
                isEncrypted = false,
            )
        }
        return block(entries)
    }

    fun getInputStream(entryName: String): InputStream? {
        val entry = zipFile.getEntry(entryName) ?: return null
        return zipFile.getInputStream(entry)
    }

    override fun close() {
        zipFile.close()
    }
}
