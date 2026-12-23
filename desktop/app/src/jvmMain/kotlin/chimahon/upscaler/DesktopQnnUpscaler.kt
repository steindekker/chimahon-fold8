package chimahon.upscaler

import android.content.Context
import android.graphics.Bitmap

/**
 * Desktop no-op stub for Android's Qualcomm Hexagon NPU (QNN/ONNX Runtime) upscaler backend.
 * On desktop, [MangaUpscaler] routes upscaling via [HostAcceleratorClient] when enabled.
 */
internal object QnnUpscaler {
    @Volatile
    var isUiBusy: Boolean = false

    fun hasAnyQnnArtifact(appContext: Context, model: UpscalerModel): Boolean = false

    fun ensureLoadedLocked(appContext: Context, model: UpscalerModel): Boolean = false

    fun upscaleBitmapLocked(
        appContext: Context,
        model: UpscalerModel,
        srcBitmap: Bitmap,
        dstBitmap: Bitmap,
        preserveTint: Boolean,
        isCancelled: () -> Boolean,
    ): Boolean = false

    fun releaseLocked() {}
}
