package eu.kanade.tachiyomi.data.condenser

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.File

/**
 * File-backed store for condensed audio tracks and their remapped subtitle cues.
 */
class CondensedAudioStore(
    val rootDir: File,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val indexFile = File(rootDir, "index.json")
    private val lock = Any()

    fun ensureDir(): File {
        if (!rootDir.exists()) rootDir.mkdirs()
        return rootDir
    }

    fun loadTracks(): List<CondensedAudioTrack> = synchronized(lock) {
        if (!indexFile.isFile) return emptyList()
        runCatching {
            val parsed = json.decodeFromString<List<CondensedAudioTrack>>(indexFile.readText())
            parsed.filter { audioFile(it).isFile }.sortedByDescending { it.createdAtMillis }
        }.onFailure {
            logcat(LogPriority.WARN, it) { "Failed to read condensed audio index" }
        }.getOrDefault(emptyList())
    }

    fun saveTrack(track: CondensedAudioTrack, cues: List<CondensedAudioCue>): List<CondensedAudioTrack> =
        synchronized(lock) {
            ensureDir()
            val cuesFile = File(rootDir, track.cuesFileName)
            val tmpCues = File(rootDir, "${track.cuesFileName}.tmp")
            tmpCues.writeText(json.encodeToString(cues))
            tmpCues.renameTo(cuesFile)

            val existing = loadTracks().filterNot { it.id == track.id }
            val updated = (listOf(track) + existing).sortedByDescending { it.createdAtMillis }
            writeIndexLocked(updated)
            updated
        }

    fun updateLastPosition(trackId: String, positionMs: Long): List<CondensedAudioTrack> =
        synchronized(lock) {
            val current = loadTracks()
            val updated = current.map { track ->
                if (track.id == trackId) {
                    track.copy(lastPositionMs = positionMs.coerceIn(0L, track.durationMs.coerceAtLeast(0L)))
                } else {
                    track
                }
            }
            if (updated != current) {
                writeIndexLocked(updated)
            }
            updated
        }

    fun deleteTrack(trackId: String): List<CondensedAudioTrack> = synchronized(lock) {
        val current = loadTracks()
        val target = current.firstOrNull { it.id == trackId }
        if (target != null) {
            audioFile(target).delete()
            cuesFile(target).delete()
            coverFile(target)?.delete()
        }
        val updated = current.filterNot { it.id == trackId }
        writeIndexLocked(updated)
        updated
    }

    fun loadCues(track: CondensedAudioTrack): List<CondensedAudioCue> {
        val file = cuesFile(track)
        if (!file.isFile) return emptyList()
        return runCatching {
            json.decodeFromString<List<CondensedAudioCue>>(file.readText())
        }.onFailure {
            logcat(LogPriority.WARN, it) { "Failed to read condensed cues for ${track.id}" }
        }.getOrDefault(emptyList())
    }

    fun audioFile(track: CondensedAudioTrack): File = File(rootDir, track.audioFileName)

    fun cuesFile(track: CondensedAudioTrack): File = File(rootDir, track.cuesFileName)

    fun coverFile(track: CondensedAudioTrack): File? =
        track.coverFileName?.let { File(rootDir, it) }?.takeIf { it.isFile }

    private fun writeIndexLocked(tracks: List<CondensedAudioTrack>) {
        ensureDir()
        val tmp = File(rootDir, "index.json.tmp")
        tmp.writeText(json.encodeToString(tracks))
        tmp.renameTo(indexFile)
    }
}

object CondensedAudioRepository {
    private val _tracks = MutableStateFlow<List<CondensedAudioTrack>>(emptyList())
    val tracks: StateFlow<List<CondensedAudioTrack>> = _tracks.asStateFlow()

    @Volatile
    private var store: CondensedAudioStore? = null

    fun store(context: Context): CondensedAudioStore {
        return store ?: synchronized(this) {
            store ?: CondensedAudioStore(File(context.applicationContext.filesDir, "condensed_audio")).also {
                store = it
                _tracks.value = it.loadTracks()
            }
        }
    }

    fun refresh(context: Context) {
        _tracks.value = store(context).loadTracks()
    }

    fun saveTrack(context: Context, track: CondensedAudioTrack, cues: List<CondensedAudioCue>) {
        _tracks.value = store(context).saveTrack(track, cues)
    }

    fun updateLastPosition(context: Context, trackId: String, positionMs: Long) {
        _tracks.value = store(context).updateLastPosition(trackId, positionMs)
    }

    fun deleteTrack(context: Context, trackId: String) {
        _tracks.value = store(context).deleteTrack(trackId)
    }

    fun loadCues(context: Context, track: CondensedAudioTrack): List<CondensedAudioCue> {
        return store(context).loadCues(track)
    }

    fun audioFile(context: Context, track: CondensedAudioTrack): File {
        return store(context).audioFile(track)
    }

    fun coverFile(context: Context, track: CondensedAudioTrack): File? {
        return store(context).coverFile(track)
    }

    fun getTrack(context: Context, trackId: String): CondensedAudioTrack? {
        store(context)
        return _tracks.value.firstOrNull { it.id == trackId }
    }
}
