package eu.kanade.tachiyomi.data.condenser

import android.content.Context
import android.media.MediaMetadataRetriever
import eu.kanade.tachiyomi.ui.player.mining.AndroidSentenceAudioInputAcquirer
import eu.kanade.tachiyomi.ui.player.mining.FfmpegCommandResult
import eu.kanade.tachiyomi.ui.player.mining.FfmpegRunner
import eu.kanade.tachiyomi.ui.player.mining.SentenceAudioInputKind
import eu.kanade.tachiyomi.ui.player.mining.SentenceAudioInputSpec
import eu.kanade.tachiyomi.ui.player.mining.isHlsLikeInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.File
import java.util.Locale

internal sealed interface CondenseEngineResult {
    data class Success(val durationMs: Long) : CondenseEngineResult
    data class Failure(val reason: String) : CondenseEngineResult
}

internal object AudioCondenserEngine {

    suspend fun condense(
        context: Context,
        input: SentenceAudioInputSpec,
        plan: CondensePlan,
        outputFile: File,
        bitrateKbps: Int,
        onProgress: ((progress: Float, encodedMs: Long, estimatedTotalMs: Long) -> Unit)? = null,
    ): CondenseEngineResult = withContext(Dispatchers.IO) {
        if (plan.segments.isEmpty()) {
            return@withContext CondenseEngineResult.Failure("No subtitle segments to condense")
        }

        val acquirer = AndroidSentenceAudioInputAcquirer(context)
        val lease = acquirer.acquire(input)
            ?: return@withContext CondenseEngineResult.Failure("Could not open source audio")

        val filterScriptFile = File(context.cacheDir, "condense_filter_${System.nanoTime()}.txt")
        val tempOutput = File(outputFile.parentFile, "${outputFile.name}.tmp.m4a")
        try {
            val aselectExpr = AudioCondenserPlanner.buildAselectExpression(plan.segments)
            // Single linear pass: select only dialogue frames, reset timestamps contiguously.
            filterScriptFile.writeText("aselect='$aselectExpr',asetpts=N/SR/TB")

            tempOutput.delete()
            val safeBitrate = bitrateKbps.coerceIn(32, 256)
            val args = buildList {
                if (input.kind == SentenceAudioInputKind.REMOTE_HTTP) {
                    add("-rw_timeout"); add("20000000")
                }
                if (isHlsLikeInput(input.value) || input.forceMpegTs) {
                    add("-allowed_extensions"); add("ALL")
                    add("-allowed_segment_extensions"); add("ALL")
                    add("-extension_picky"); add("0")
                }
                if (input.forceMpegTs) {
                    add("-force_mpegts"); add("1")
                }
                if (input.headers.isNotEmpty()) {
                    add("-headers")
                    add(input.headers.joinToString("") { "${it.first}: ${it.second}\r\n" })
                }
                add("-i"); add(lease.ffmpegValue)
                add("-map"); add(input.audioStreamIndex?.let { "0:$it" } ?: "0:a:0")
                add("-vn"); add("-sn"); add("-dn")
                add("-filter_script:a"); add(filterScriptFile.absolutePath)
                add("-c:a"); add("aac")
                add("-b:a"); add("${safeBitrate}k")
                add("-movflags"); add("+faststart")
                add("-f"); add("ipod")
                add("-y"); add(tempOutput.absolutePath)
            }.toTypedArray()

            val estimatedTotalMs = (plan.estimatedCondensedSeconds * 1000.0).toLong().coerceAtLeast(1L)
            val result = FfmpegRunner.ffmpeg(
                arguments = args,
                onProgressTimeMs = onProgress?.let { callback ->
                    { timeMs ->
                        val encodedMs = timeMs.toLong().coerceIn(0L, estimatedTotalMs)
                        val fraction = (timeMs / estimatedTotalMs.toDouble()).toFloat().coerceIn(0f, 0.99f)
                        callback(fraction, encodedMs, estimatedTotalMs)
                    }
                },
            )
            if (result !is FfmpegCommandResult.Success || !tempOutput.isFile || tempOutput.length() <= 0L) {
                val diag = (result as? FfmpegCommandResult.FfmpegFailed)?.nativeDiagnostics
                logcat(LogPriority.ERROR) {
                    "Audio condense failed: code=${diag?.returnCode} logs=${diag?.logs?.takeLast(1500)}"
                }
                tempOutput.delete()
                return@withContext CondenseEngineResult.Failure("FFmpeg failed to condense audio")
            }

            outputFile.parentFile?.mkdirs()
            if (outputFile.exists()) outputFile.delete()
            if (!tempOutput.renameTo(outputFile)) {
                tempOutput.copyTo(outputFile, overwrite = true)
                tempOutput.delete()
            }

            val measuredDurationMs = readAudioDurationMs(outputFile)
                ?: (plan.estimatedCondensedSeconds * 1000.0).toLong().coerceAtLeast(1L)
            CondenseEngineResult.Success(measuredDurationMs)
        } catch (t: Throwable) {
            tempOutput.delete()
            logcat(LogPriority.ERROR, t) { "Audio condense threw exception" }
            CondenseEngineResult.Failure(t.message ?: "Unexpected error")
        } finally {
            filterScriptFile.delete()
            runCatching { lease.close() }
        }
    }

    /**
     * Slices a single sentence clip from an already-condensed local `.m4a` file for Anki mining.
     */
    suspend fun extractCueAudioBytes(
        audioFile: File,
        startSeconds: Double,
        endSeconds: Double,
        cacheDir: File,
    ): ByteArray? = withContext(Dispatchers.IO) {
        if (!audioFile.isFile || !startSeconds.isFinite() || !endSeconds.isFinite() || endSeconds <= startSeconds) {
            return@withContext null
        }
        val paddedStart = (startSeconds - 0.15).coerceAtLeast(0.0)
        val duration = ((endSeconds + 0.15) - paddedStart).coerceIn(0.2, 30.0)
        val outFile = File(cacheDir, "condensed_mine_${System.nanoTime()}.m4a")
        try {
            val args = arrayOf(
                "-ss", formatSeconds(paddedStart),
                "-i", audioFile.absolutePath,
                "-t", formatSeconds(duration),
                "-vn", "-sn", "-dn",
                "-c:a", "aac",
                "-b:a", "128k",
                "-f", "ipod",
                "-y", outFile.absolutePath,
            )
            val estimatedTotalMs = (plan.estimatedCondensedSeconds * 1000.0).toLong().coerceAtLeast(1L)
            val result = FfmpegRunner.ffmpeg(
                arguments = args,
                onProgressTimeMs = onProgress?.let { callback ->
                    { timeMs ->
                        val encodedMs = timeMs.toLong().coerceIn(0L, estimatedTotalMs)
                        val fraction = (timeMs / estimatedTotalMs.toDouble()).toFloat().coerceIn(0f, 0.99f)
                        callback(fraction, encodedMs, estimatedTotalMs)
                    }
                },
            )
            if (result is FfmpegCommandResult.Success && outFile.isFile && outFile.length() > 0L) {
                outFile.readBytes()
            } else {
                null
            }
        } catch (t: Throwable) {
            logcat(LogPriority.WARN, t) { "Failed to slice condensed audio for Anki" }
            null
        } finally {
            outFile.delete()
        }
    }

    private fun readAudioDurationMs(file: File): Long? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?.takeIf { it > 0L }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun formatSeconds(seconds: Double): String =
        String.format(Locale.ROOT, "%.3f", seconds).trimEnd('0').trimEnd('.')
}
