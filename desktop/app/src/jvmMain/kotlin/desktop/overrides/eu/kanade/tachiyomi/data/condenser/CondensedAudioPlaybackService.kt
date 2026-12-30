package eu.kanade.tachiyomi.data.condenser

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CondensedPlaybackState(
    val track: CondensedAudioTrack? = null,
    val cues: List<CondensedAudioCue> = emptyList(),
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
)

class CondensedAudioPlaybackService {
    companion object {
        private val _state = MutableStateFlow(CondensedPlaybackState())
        val state: StateFlow<CondensedPlaybackState> = _state.asStateFlow()

        fun onUiObserverAttached() = Unit
        fun onUiObserverDetached() = Unit
        fun playTrack(context: Context, trackId: String, resumeSaved: Boolean = true) = Unit
        fun togglePlayPause(context: Context) = Unit
        fun pause(context: Context) = Unit
        fun resume(context: Context) = Unit
        fun previousCue(context: Context) = Unit
        fun nextCue(context: Context) = Unit
        fun seekTo(context: Context, positionMs: Long) = Unit
        fun setSpeed(context: Context, speed: Float) = Unit
        fun stop(context: Context) = Unit
    }
}
