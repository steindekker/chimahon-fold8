package eu.kanade.tachiyomi.data.condenser

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.player.PlayerViewModel.SubtitleCue
import eu.kanade.tachiyomi.ui.player.mining.SentenceAudioInputSpec
import eu.kanade.tachiyomi.ui.player.utils.SubtitleListTiming
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

internal data class CondenseJobRequest(
    val animeId: Long?,
    val sourceId: Long?,
    val sourceLang: String,
    val animeTitle: String,
    val episodeName: String,
    val episodeNumber: Float?,
    val input: SentenceAudioInputSpec,
    val cues: List<SubtitleCue>,
    val timing: SubtitleListTiming,
    val originalDurationSeconds: Double?,
    val paddingMillis: Int,
    val mergeGapMillis: Int,
    val bitrateKbps: Int,
    val coverBytes: ByteArray?,
)

sealed interface CondenserJobState {
    data object Idle : CondenserJobState
    data class Running(
        val animeTitle: String,
        val episodeName: String,
        val cueCount: Int,
        val progress: Float? = null,
        val encodedMs: Long = 0L,
        val estimatedTotalMs: Long = 0L,
    ) : CondenserJobState
    data class Completed(val track: CondensedAudioTrack) : CondenserJobState
    data class Failed(val message: String) : CondenserJobState
}

class AudioCondenserService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var currentJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            currentJob?.cancel()
            _state.value = CondenserJobState.Idle
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val request = pendingRequest.getAndSet(null)
        if (request == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundCompat(buildProgressNotification(request.animeTitle, request.episodeName))
        currentJob?.cancel()
        currentJob = serviceScope.launch {
            runCondense(request)
        }
        return START_NOT_STICKY
    }

    private suspend fun runCondense(request: CondenseJobRequest) {
        val plan = AudioCondenserPlanner.plan(
            cues = request.cues,
            timing = request.timing,
            paddingSeconds = request.paddingMillis / 1000.0,
            mergeGapSeconds = request.mergeGapMillis / 1000.0,
            totalDurationSeconds = request.originalDurationSeconds,
        )
        if (plan.segments.isEmpty()) {
            _state.value = CondenserJobState.Failed("No valid subtitle lines found")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        val estimatedTotalMs = (plan.estimatedCondensedSeconds * 1000.0).toLong().coerceAtLeast(0L)
        _state.value = CondenserJobState.Running(
            animeTitle = request.animeTitle,
            episodeName = request.episodeName,
            cueCount = plan.remappedCues.size,
            progress = null,
            encodedMs = 0L,
            estimatedTotalMs = estimatedTotalMs,
        )

        val trackId = UUID.randomUUID().toString()
        val store = CondensedAudioRepository.store(applicationContext)
        store.ensureDir()
        val audioFileName = "$trackId.m4a"
        val cuesFileName = "$trackId.cues.json"
        val audioFile = File(store.rootDir, audioFileName)

        var lastNotifyMs = 0L
        var lastNotifiedPct = -1

        try {
            when (val result = AudioCondenserEngine.condense(
                context = applicationContext,
                input = request.input,
                plan = plan,
                outputFile = audioFile,
                bitrateKbps = request.bitrateKbps,
                onProgress = { progress, encodedMs, totalMs ->
                    val pct = (progress * 100f).toInt().coerceIn(0, 99)
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (pct != lastNotifiedPct || now - lastNotifyMs >= 400L) {
                        lastNotifiedPct = pct
                        lastNotifyMs = now
                        _state.value = CondenserJobState.Running(
                            animeTitle = request.animeTitle,
                            episodeName = request.episodeName,
                            cueCount = plan.remappedCues.size,
                            progress = progress,
                            encodedMs = encodedMs,
                            estimatedTotalMs = totalMs,
                        )
                        runCatching {
                            NotificationManagerCompat.from(this@AudioCondenserService).notify(
                                Notifications.ID_AUDIO_CONDENSER_PROGRESS,
                                buildProgressNotification(
                                    animeTitle = request.animeTitle,
                                    episodeName = request.episodeName,
                                    progress = progress,
                                    encodedMs = encodedMs,
                                    estimatedTotalMs = totalMs,
                                ),
                            )
                        }
                    }
                },
            )) {
                is CondenseEngineResult.Success -> {
                    val coverFileName = request.coverBytes?.takeIf { it.isNotEmpty() }?.let { bytes ->
                        val name = "$trackId.cover.jpg"
                        runCatching { File(store.rootDir, name).writeBytes(bytes) }.getOrNull()?.let { name }
                    }
                    val originalMs = ((request.originalDurationSeconds ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
                    val track = CondensedAudioTrack(
                        id = trackId,
                        animeId = request.animeId,
                        sourceId = request.sourceId,
                        sourceLang = request.sourceLang,
                        animeTitle = request.animeTitle,
                        episodeName = request.episodeName,
                        episodeNumber = request.episodeNumber,
                        audioFileName = audioFileName,
                        cuesFileName = cuesFileName,
                        coverFileName = coverFileName,
                        durationMs = result.durationMs,
                        originalDurationMs = originalMs,
                        cueCount = plan.remappedCues.size,
                        createdAtMillis = System.currentTimeMillis(),
                    )
                    CondensedAudioRepository.saveTrack(applicationContext, track, plan.remappedCues)
                    _state.value = CondenserJobState.Completed(track)
                    postCompletionNotification(track)
                }
                is CondenseEngineResult.Failure -> {
                    audioFile.delete()
                    _state.value = CondenserJobState.Failed(result.reason)
                }
            }
        } catch (e: CancellationException) {
            audioFile.delete()
            _state.value = CondenserJobState.Idle
            throw e
        } catch (t: Throwable) {
            audioFile.delete()
            logcat(LogPriority.ERROR, t) { "AudioCondenserService failed" }
            _state.value = CondenserJobState.Failed(t.message ?: "Condensing failed")
        } finally {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun startForegroundCompat(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                Notifications.ID_AUDIO_CONDENSER_PROGRESS,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(Notifications.ID_AUDIO_CONDENSER_PROGRESS, notification)
        }
    }

    private fun buildProgressNotification(
        animeTitle: String,
        episodeName: String,
        progress: Float? = null,
        encodedMs: Long = 0L,
        estimatedTotalMs: Long = 0L,
    ): android.app.Notification {
        val cancelIntent = PendingIntent.getService(
            this,
            0,
            Intent(this, AudioCondenserService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openListIntent = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java).apply {
                action = ACTION_OPEN_CONDENSED_AUDIO
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pct = progress?.let { (it * 100f).toInt().coerceIn(0, 99) }
        val title = if (pct != null) "Condensing audio… $pct%" else "Condensing audio…"
        val contentText = if (episodeName.isNotBlank()) "$animeTitle • $episodeName" else animeTitle
        val builder = NotificationCompat.Builder(this, Notifications.CHANNEL_AUDIO_CONDENSER)
            .setSmallIcon(R.drawable.ic_chimahon)
            .setContentTitle(title)
            .setContentText(contentText)
            .setContentIntent(openListIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Cancel", cancelIntent)
        if (pct != null) {
            builder.setProgress(100, pct, false)
            if (estimatedTotalMs > 0L) {
                builder.setSubText("${formatShortDuration(encodedMs)} / ${formatShortDuration(estimatedTotalMs)}")
            }
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun postCompletionNotification(track: CondensedAudioTrack) {
        val openIntent = PendingIntent.getActivity(
            this,
            track.id.hashCode(),
            Intent(this, MainActivity::class.java).apply {
                action = ACTION_OPEN_CONDENSED_AUDIO
                putExtra(EXTRA_TRACK_ID, track.id)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val durationText = formatShortDuration(track.durationMs)
        val subtitle = buildString {
            if (track.episodeName.isNotBlank()) append(track.episodeName).append(" • ")
            append(durationText)
            if (track.originalDurationMs > 0L) {
                append(" (from ").append(formatShortDuration(track.originalDurationMs)).append(")")
            }
        }
        val notification = NotificationCompat.Builder(this, Notifications.CHANNEL_AUDIO_CONDENSER)
            .setSmallIcon(R.drawable.ic_chimahon)
            .setContentTitle("Condensed audio ready: ${track.animeTitle}")
            .setContentText(subtitle)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        runCatching {
            NotificationManagerCompat.from(this).notify(Notifications.ID_AUDIO_CONDENSER_COMPLETE, notification)
        }
    }

    override fun onDestroy() {
        currentJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_START = "eu.kanade.tachiyomi.condenser.START"
        private const val ACTION_CANCEL = "eu.kanade.tachiyomi.condenser.CANCEL"
        const val ACTION_OPEN_CONDENSED_AUDIO = "eu.kanade.tachiyomi.condenser.OPEN_TRACK"
        const val EXTRA_TRACK_ID = "eu.kanade.tachiyomi.condenser.TRACK_ID"

        private val pendingRequest = AtomicReference<CondenseJobRequest?>(null)
        private val _state = MutableStateFlow<CondenserJobState>(CondenserJobState.Idle)
        val state: StateFlow<CondenserJobState> = _state.asStateFlow()

        internal fun start(context: Context, request: CondenseJobRequest) {
            pendingRequest.set(request)
            val intent = Intent(context.applicationContext, AudioCondenserService::class.java)
                .setAction(ACTION_START)
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun cancel(context: Context) {
            val intent = Intent(context.applicationContext, AudioCondenserService::class.java)
                .setAction(ACTION_CANCEL)
            context.applicationContext.startService(intent)
        }

        fun clearTerminalState() {
            if (_state.value !is CondenserJobState.Running) {
                _state.value = CondenserJobState.Idle
            }
        }
    }
}

internal fun formatShortDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format("%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format("%d:%02d", minutes, seconds)
    }
}
