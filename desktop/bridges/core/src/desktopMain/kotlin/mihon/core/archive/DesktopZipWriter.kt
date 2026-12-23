package mihon.core.archive

import android.content.Context
import com.hippo.unifile.UniFile
import java.io.BufferedOutputStream
import java.io.Closeable
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure-JVM desktop implementation of [ZipWriter] using [ZipOutputStream] (STORED mode),
 * replacing Android's native `libarchive` JNI implementation.
 */
class ZipWriter(
    val context: Context,
    file: UniFile,
    @Suppress("UNUSED_PARAMETER") encrypt: Boolean = false,
) : Closeable {
    private val zipOut = ZipOutputStream(BufferedOutputStream(file.openOutputStream()))

    fun write(file: UniFile) {
        val name = file.name ?: return
        val data = file.openInputStream().use { it.readBytes() }
        write(data, name)
    }

    fun write(fileData: ByteArray, fileName: String) {
        val crc = CRC32().apply { update(fileData) }
        val entry = ZipEntry(fileName).apply {
            method = ZipEntry.STORED
            size = fileData.size.toLong()
            compressedSize = fileData.size.toLong()
            this.crc = crc.value
        }
        zipOut.putNextEntry(entry)
        zipOut.write(fileData)
        zipOut.closeEntry()
    }

    override fun close() {
        zipOut.close()
    }
}
