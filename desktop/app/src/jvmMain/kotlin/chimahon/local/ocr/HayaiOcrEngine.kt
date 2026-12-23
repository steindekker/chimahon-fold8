package chimahon.local.ocr

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import chimahon.upscaler.HostAcceleratorClient
import java.io.ByteArrayOutputStream

/**
 * Desktop Hayai OCR v2.7 leaf backed by the host GPU accelerator daemon (`chimahon-gpu-accel`).
 * Matches the reflection contract expected by `eu.kanade.tachiyomi.data.ocr.HayaiOcrBridge`.
 */
class HayaiOcrEngine(private val context: Context) {

    @Volatile
    private var initialized = false

    fun init(): Boolean {
        HostAcceleratorClient.init(context)
        val ok = HostAcceleratorClient.isAvailableForHayaiOcr()
        initialized = ok
        if (ok) {
            Log.i(TAG, "Desktop HayaiOcrEngine initialized via HostAcceleratorClient")
        } else {
            Log.d(TAG, "Desktop HayaiOcrEngine unavailable: host GPU accelerator not reachable")
        }
        return ok
    }

    fun recognizeCrop(bitmap: Bitmap, maxPatches: Int? = null, maxNewTokens: Int = 128): String {
        return recognizeCrops(listOf(bitmap), maxPatches, maxNewTokens, 1).firstOrNull().orEmpty()
    }

    fun recognizeCrops(
        bitmaps: List<Bitmap>,
        maxPatches: Int? = null,
        maxNewTokens: Int = 128,
        batchSize: Int = 1,
    ): List<String> {
        if (bitmaps.isEmpty()) return emptyList()
        if (!initialized && !init()) return List(bitmaps.size) { "" }
        val encoded = bitmaps.map { bmp ->
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
        return HostAcceleratorClient.recognizeHayaiCrops(
            encodedCrops = encoded,
            maxPatches = maxPatches,
            maxNewTokens = maxNewTokens,
        ) ?: List(bitmaps.size) { "" }
    }

    fun destroy() {
        initialized = false
    }

    companion object {
        private const val TAG = "DesktopHayaiOcrEngine"
    }
}
