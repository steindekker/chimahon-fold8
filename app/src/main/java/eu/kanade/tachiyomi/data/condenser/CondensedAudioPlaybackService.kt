package eu.kanade.tachiyomi.data.condenser

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.ui.main.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

data class CondensedPlaybackState(
    val track: CondensedAudioTrack? = null,
    val cues: List<CondensedAudioCue> = emptyList(),
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
)

/**
 * Battery-efficient background audio playback service for condensed audio tracks.
 * Uses Android's native hardware-decoded MediaPlayer + MediaSessionCompat, with zero
 * background position polling when no UI is actively observing.
 */
class CondensedAudioPlaybackService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaPlayer: MediaPlayer? = null
    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var audioManager: AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private var resumeOnFocusGain = false
    private var noisyReceiverRegistered = false
    private var positionPollJob: Job? = null

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pauseInternal()
            }
        }
    }

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocusGain = false
                pauseInternal()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnFocusGain = _state.value.isPlaying
                pauseInternal()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                runCatching { mediaPlayer?.setVolume(0.25f, 0.25f) }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                runCatching { mediaPlayer?.setVolume(1.0f, 1.0f) }
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    resumeInternal()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        mediaSession = MediaSessionCompat(this, "ChimahonCondensedAudio").apply {
            setCallback(
                object : MediaSessionCompat.Callback() {
                    override fun onPlay() {
                        resumeInternal()
                    }
                    override fun onPause() {
                        pauseInternal()
                    }
                    override fun onSkipToPrevious() {
                        previousCueInternal()
                    }
                    override fun onSkipToNext() {
                        nextCueInternal()
                    }
                    override fun onSeekTo(pos: Long) {
                        seekToInternal(pos)
                    }
                    override fun onStop() {
                        stopPlaybackInternal()
                    }
                },
            )
            isActive = true
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_LOAD_AND_PLAY -> {
                val trackId = intent.getStringExtra(EXTRA_TRACK_ID) ?: return START_NOT_STICKY
                val resumeSaved = intent.getBooleanExtra(EXTRA_RESUME_SAVED, true)
                loadAndPlayInternal(trackId, resumeSaved)
            }
            ACTION_TOGGLE_PLAY_PAUSE -> {
                if (_state.value.isPlaying) pauseInternal() else resumeInternal()
            }
            ACTION_PAUSE -> pauseInternal()
            ACTION_RESUME -> resumeInternal()
            ACTION_PREV_CUE -> previousCueInternal()
            ACTION_NEXT_CUE -> nextCueInternal()
            ACTION_SEEK -> {
                val pos = intent.getLongExtra(EXTRA_POSITION_MS, 0L)
                seekToInternal(pos)
            }
            ACTION_SET_SPEED -> {
                val speed = intent.getFloatExtra(EXTRA_SPEED, 1.0f)
                setSpeedInternal(speed)
            }
            ACTION_STOP -> stopPlaybackInternal()
        }
        return START_NOT_STICKY
    }

    private fun loadAndPlayInternal(trackId: String, resumeSaved: Boolean) {
        val currentTrack = _state.value.track
        if (currentTrack?.id == trackId && mediaPlayer != null) {
            if (!_state.value.isPlaying) resumeInternal()
            return
        }

        persistCurrentPosition()
        releasePlayer()

        val track = CondensedAudioRepository.getTrack(applicationContext, trackId)
        if (track == null) {
            stopPlaybackInternal()
            return
        }
        val audioFile = CondensedAudioRepository.audioFile(applicationContext, track)
        if (!audioFile.isFile) {
            stopPlaybackInternal()
            return
        }
        val cues = CondensedAudioRepository.loadCues(applicationContext, track)
        val startPos = if (resumeSaved && track.lastPositionMs in 1L until (track.durationMs - 1500L)) {
            track.lastPositionMs
        } else {
            0L
        }

        val player = MediaPlayer().apply {
            setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build(),
            )
            setOnCompletionListener {
                val dur = runCatching { it.duration.toLong() }.getOrDefault(track.durationMs)
                CondensedAudioRepository.updateLastPosition(applicationContext, track.id, 0L)
                _state.value = _state.value.copy(isPlaying = false, positionMs = dur)
                unregisterNoisyReceiver()
                abandonAudioFocus()
                stopPositionPolling()
                updateMediaSessionState()
                updateNotification()
            }
            setOnErrorListener { _, what, extra ->
                logcat(LogPriority.ERROR) { "Condensed MediaPlayer error: what=$what extra=$extra" }
                pauseInternal()
                true
            }
        }

        try {
            player.setDataSource(audioFile.absolutePath)
            player.prepare()
            val durationMs = player.duration.toLong().takeIf { it > 0L } ?: track.durationMs
            if (startPos > 0L) {
                player.seekTo(startPos.toInt())
            }
            applySpeedToPlayer(player, _state.value.speed)
            mediaPlayer = player

            _state.value = _state.value.copy(
                track = track,
                cues = cues,
                isPlaying = false,
                positionMs = startPos,
                durationMs = durationMs,
            )
            updateMediaSessionMetadata(track, durationMs)
            startForegroundCompat(buildNotification())
            resumeInternal()
        } catch (t: Throwable) {
            logcat(LogPriority.ERROR, t) { "Failed to prepare condensed audio track ${track.id}" }
            runCatching { player.release() }
            mediaPlayer = null
            stopPlaybackInternal()
        }
    }

    private fun resumeInternal() {
        val player = mediaPlayer ?: return
        if (!requestAudioFocus()) return
        runCatching {
            applySpeedToPlayer(player, _state.value.speed)
            player.start()
        }.onSuccess {
            registerNoisyReceiver()
            val pos = runCatching { player.currentPosition.toLong() }.getOrDefault(_state.value.positionMs)
            _state.value = _state.value.copy(isPlaying = true, positionMs = pos)
            updateMediaSessionState()
            startForegroundCompat(buildNotification())
            syncPositionPolling()
        }
    }

    private fun pauseInternal() {
        val player = mediaPlayer
        val pos = runCatching { player?.currentPosition?.toLong() }.getOrNull() ?: _state.value.positionMs
        if (player != null && runCatching { player.isPlaying }.getOrDefault(false)) {
            runCatching { player.pause() }
        }
        unregisterNoisyReceiver()
        stopPositionPolling()
        _state.value = _state.value.copy(isPlaying = false, positionMs = pos)
        persistCurrentPosition()
        updateMediaSessionState()
        updateNotification()
    }

    private fun seekToInternal(positionMs: Long) {
        val player = mediaPlayer ?: return
        val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(0L))
        runCatching { player.seekTo(clamped.toInt()) }
        _state.value = _state.value.copy(positionMs = clamped)
        updateMediaSessionState()
    }

    private fun previousCueInternal() {
        val cues = _state.value.cues
        if (cues.isEmpty()) {
            seekToInternal((_state.value.positionMs - 5_000L).coerceAtLeast(0L))
            return
        }
        val currentSec = currentPositionMsInternal() / 1000.0
        val nearest = AudioCondenserPlanner.findNearestCueIndex(cues, currentSec)
        val targetIdx = if (currentSec - cues[nearest].startSeconds > 1.2) {
            nearest
        } else {
            (nearest - 1).coerceAtLeast(0)
        }
        seekToInternal((cues[targetIdx].startSeconds * 1000.0).toLong())
    }

    private fun nextCueInternal() {
        val cues = _state.value.cues
        if (cues.isEmpty()) {
            seekToInternal((_state.value.positionMs + 5_000L).coerceAtMost(_state.value.durationMs))
            return
        }
        val currentSec = currentPositionMsInternal() / 1000.0
        val nearest = AudioCondenserPlanner.findNearestCueIndex(cues, currentSec)
        val targetIdx = (nearest + 1).coerceAtMost(cues.lastIndex)
        seekToInternal((cues[targetIdx].startSeconds * 1000.0).toLong())
    }

    private fun setSpeedInternal(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        _state.value = _state.value.copy(speed = clamped)
        mediaPlayer?.let { player ->
            val wasPlaying = runCatching { player.isPlaying }.getOrDefault(false)
            applySpeedToPlayer(player, clamped)
            if (!wasPlaying && runCatching { player.isPlaying }.getOrDefault(false)) {
                runCatching { player.pause() }
            }
        }
        updateMediaSessionState()
    }

    private fun applySpeedToPlayer(player: MediaPlayer, speed: Float) {
        runCatching {
            val params = player.playbackParams ?: PlaybackParams()
            player.playbackParams = params.setSpeed(speed)
        }
    }

    private fun stopPlaybackInternal() {
        persistCurrentPosition()
        stopPositionPolling()
        unregisterNoisyReceiver()
        abandonAudioFocus()
        releasePlayer()
        _state.value = CondensedPlaybackState(speed = _state.value.speed)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun persistCurrentPosition() {
        val track = _state.value.track ?: return
        val pos = currentPositionMsInternal()
        CondensedAudioRepository.updateLastPosition(applicationContext, track.id, pos)
    }

    private fun currentPositionMsInternal(): Long {
        val player = mediaPlayer ?: return _state.value.positionMs
        return runCatching { player.currentPosition.toLong() }.getOrDefault(_state.value.positionMs)
    }

    private fun syncPositionPolling() {
        if (uiObserverCount > 0 && _state.value.isPlaying && mediaPlayer != null) {
            if (positionPollJob?.isActive == true) return
            positionPollJob = serviceScope.launch {
                while (isActive && uiObserverCount > 0 && _state.value.isPlaying) {
                    val pos = currentPositionMsInternal()
                    if (pos != _state.value.positionMs) {
                        _state.value = _state.value.copy(positionMs = pos)
                    }
                    delay(200L)
                }
            }
        } else {
            stopPositionPolling()
        }
    }

    private fun stopPositionPolling() {
        positionPollJob?.cancel()
        positionPollJob = null
    }

    private fun releasePlayer() {
        mediaPlayer?.let { player ->
            runCatching {
                if (player.isPlaying) player.stop()
                player.release()
            }
        }
        mediaPlayer = null
    }

    private fun requestAudioFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setOnAudioFocusChangeListener(audioFocusChangeListener)
                .build()
                .also { audioFocusRequest = it }
            audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                audioFocusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN,
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusChangeListener)
        }
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        ContextCompat.registerReceiver(
            this,
            becomingNoisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        noisyReceiverRegistered = true
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        runCatching { unregisterReceiver(becomingNoisyReceiver) }
        noisyReceiverRegistered = false
    }

    private fun updateMediaSessionMetadata(track: CondensedAudioTrack, durationMs: Long) {
        val coverBitmap = CondensedAudioRepository.coverFile(applicationContext, track)
            ?.let { runCatching { BitmapFactory.decodeFile(it.absolutePath) }.getOrNull() }
        val builder = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track.episodeName.ifBlank { track.animeTitle })
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, track.animeTitle)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, durationMs)
        if (coverBitmap != null) {
            builder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, coverBitmap)
        }
        mediaSession.setMetadata(builder.build())
    }

    private fun updateMediaSessionState() {
        val current = _state.value
        val stateCode = if (current.isPlaying) {
            PlaybackStateCompat.STATE_PLAYING
        } else {
            PlaybackStateCompat.STATE_PAUSED
        }
        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SEEK_TO or
            PlaybackStateCompat.ACTION_STOP
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(stateCode, currentPositionMsInternal(), if (current.isPlaying) current.speed else 0f)
                .build(),
        )
    }

    private fun startForegroundCompat(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                Notifications.ID_CONDENSED_PLAYBACK,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(Notifications.ID_CONDENSED_PLAYBACK, notification)
        }
    }

    private fun updateNotification() {
        if (_state.value.track == null) return
        runCatching {
            NotificationManagerCompat.from(this).notify(Notifications.ID_CONDENSED_PLAYBACK, buildNotification())
        }
    }

    private fun buildNotification(): android.app.Notification {
        val current = _state.value
        val track = current.track
        val contentIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val prevIntent = servicePendingIntent(11, ACTION_PREV_CUE)
        val playPauseIntent = servicePendingIntent(12, ACTION_TOGGLE_PLAY_PAUSE)
        val nextIntent = servicePendingIntent(13, ACTION_NEXT_CUE)
        val stopIntent = servicePendingIntent(14, ACTION_STOP)

        val coverBitmap = track?.let { CondensedAudioRepository.coverFile(applicationContext, it) }
            ?.let { runCatching { BitmapFactory.decodeFile(it.absolutePath) }.getOrNull() }

        return NotificationCompat.Builder(this, Notifications.CHANNEL_CONDENSED_PLAYBACK)
            .setSmallIcon(R.drawable.ic_chimahon)
            .setContentTitle(track?.animeTitle ?: "Condensed audio")
            .setContentText(track?.episodeName.orEmpty())
            .setLargeIcon(coverBitmap)
            .setContentIntent(contentIntent)
            .setDeleteIntent(stopIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(current.isPlaying)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_previous, "Previous", prevIntent)
            .addAction(
                if (current.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (current.isPlaying) "Pause" else "Play",
                playPauseIntent,
            )
            .addAction(android.R.drawable.ic_media_next, "Next", nextIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopIntent)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2),
            )
            .build()
    }

    private fun servicePendingIntent(requestCode: Int, action: String): PendingIntent {
        return PendingIntent.getService(
            this,
            requestCode,
            Intent(this, CondensedAudioPlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    override fun onDestroy() {
        persistCurrentPosition()
        stopPositionPolling()
        unregisterNoisyReceiver()
        abandonAudioFocus()
        releasePlayer()
        mediaSession.isActive = false
        mediaSession.release()
        serviceScope.cancel()
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        private const val ACTION_LOAD_AND_PLAY = "eu.kanade.tachiyomi.condensed.LOAD_AND_PLAY"
        private const val ACTION_TOGGLE_PLAY_PAUSE = "eu.kanade.tachiyomi.condensed.TOGGLE"
        private const val ACTION_PAUSE = "eu.kanade.tachiyomi.condensed.PAUSE"
        private const val ACTION_RESUME = "eu.kanade.tachiyomi.condensed.RESUME"
        private const val ACTION_PREV_CUE = "eu.kanade.tachiyomi.condensed.PREV"
        private const val ACTION_NEXT_CUE = "eu.kanade.tachiyomi.condensed.NEXT"
        private const val ACTION_SEEK = "eu.kanade.tachiyomi.condensed.SEEK"
        private const val ACTION_SET_SPEED = "eu.kanade.tachiyomi.condensed.SPEED"
        private const val ACTION_STOP = "eu.kanade.tachiyomi.condensed.STOP"

        private const val EXTRA_TRACK_ID = "track_id"
        private const val EXTRA_RESUME_SAVED = "resume_saved"
        private const val EXTRA_POSITION_MS = "position_ms"
        private const val EXTRA_SPEED = "speed"

        private val _state = MutableStateFlow(CondensedPlaybackState())
        val state: StateFlow<CondensedPlaybackState> = _state.asStateFlow()

        @Volatile
        private var instance: CondensedAudioPlaybackService? = null

        @Volatile
        private var uiObserverCount: Int = 0

        fun onUiObserverAttached() {
            uiObserverCount++
            instance?.let { svc ->
                val pos = svc.currentPositionMsInternal()
                _state.value = _state.value.copy(positionMs = pos)
                svc.syncPositionPolling()
            }
        }

        fun onUiObserverDetached() {
            uiObserverCount = (uiObserverCount - 1).coerceAtLeast(0)
            instance?.syncPositionPolling()
        }

        fun playTrack(context: Context, trackId: String, resumeSaved: Boolean = true) {
            val intent = Intent(context.applicationContext, CondensedAudioPlaybackService::class.java)
                .setAction(ACTION_LOAD_AND_PLAY)
                .putExtra(EXTRA_TRACK_ID, trackId)
                .putExtra(EXTRA_RESUME_SAVED, resumeSaved)
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun togglePlayPause(context: Context) {
            sendAction(context, ACTION_TOGGLE_PLAY_PAUSE)
        }

        fun pause(context: Context) {
            sendAction(context, ACTION_PAUSE)
        }

        fun resume(context: Context) {
            sendAction(context, ACTION_RESUME)
        }

        fun previousCue(context: Context) {
            sendAction(context, ACTION_PREV_CUE)
        }

        fun nextCue(context: Context) {
            sendAction(context, ACTION_NEXT_CUE)
        }

        fun seekTo(context: Context, positionMs: Long) {
            val intent = Intent(context.applicationContext, CondensedAudioPlaybackService::class.java)
                .setAction(ACTION_SEEK)
                .putExtra(EXTRA_POSITION_MS, positionMs)
            context.applicationContext.startService(intent)
        }

        fun setSpeed(context: Context, speed: Float) {
            val intent = Intent(context.applicationContext, CondensedAudioPlaybackService::class.java)
                .setAction(ACTION_SET_SPEED)
                .putExtra(EXTRA_SPEED, speed)
            context.applicationContext.startService(intent)
        }

        fun stop(context: Context) {
            sendAction(context, ACTION_STOP)
        }

        private fun sendAction(context: Context, action: String) {
            val intent = Intent(context.applicationContext, CondensedAudioPlaybackService::class.java)
                .setAction(action)
            context.applicationContext.startService(intent)
        }
    }
}
