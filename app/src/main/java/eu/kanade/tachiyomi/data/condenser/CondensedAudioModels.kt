package eu.kanade.tachiyomi.data.condenser

import kotlinx.serialization.Serializable

@Serializable
data class CondensedAudioCue(
    val index: Int,
    val text: String,
    val startSeconds: Double,
    val endSeconds: Double,
)

@Serializable
data class CondensedAudioTrack(
    val id: String,
    val animeId: Long? = null,
    val sourceId: Long? = null,
    val sourceLang: String = "",
    val animeTitle: String,
    val episodeName: String,
    val episodeNumber: Float? = null,
    val audioFileName: String,
    val cuesFileName: String,
    val coverFileName: String? = null,
    val durationMs: Long,
    val originalDurationMs: Long,
    val cueCount: Int,
    val createdAtMillis: Long,
    val lastPositionMs: Long = 0L,
)

data class CondenseSegment(
    val sourceStartSeconds: Double,
    val sourceEndSeconds: Double,
    val condensedStartSeconds: Double,
    val condensedEndSeconds: Double,
)

data class CondensePlan(
    val segments: List<CondenseSegment>,
    val remappedCues: List<CondensedAudioCue>,
    val estimatedCondensedSeconds: Double,
)
