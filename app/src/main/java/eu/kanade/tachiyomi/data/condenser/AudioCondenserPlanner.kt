package eu.kanade.tachiyomi.data.condenser

import eu.kanade.tachiyomi.ui.player.PlayerViewModel.SubtitleCue
import eu.kanade.tachiyomi.ui.player.utils.SubtitleListTiming
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Pure planning and cue-remapping logic for condensing video audio using subtitle cues.
 */
object AudioCondenserPlanner {

    private const val DEFAULT_FALLBACK_CUE_DURATION_SECONDS = 3.0
    private const val MIN_CUE_DURATION_SECONDS = 0.05

    private data class AdjustedCue(
        val text: String,
        val start: Double,
        val end: Double,
    )

    fun plan(
        cues: List<SubtitleCue>,
        timing: SubtitleListTiming = SubtitleListTiming(),
        paddingSeconds: Double = 0.25,
        mergeGapSeconds: Double = 0.5,
        totalDurationSeconds: Double? = null,
    ): CondensePlan {
        if (cues.isEmpty()) {
            return CondensePlan(emptyList(), emptyList(), 0.0)
        }

        val speed = timing.speed.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
        val delay = timing.delaySeconds.takeIf { it.isFinite() } ?: 0.0
        val safePadding = paddingSeconds.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        val safeMergeGap = mergeGapSeconds.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        val maxDuration = totalDurationSeconds?.takeIf { it.isFinite() && it > 0.0 }

        val sortedRaw = cues
            .filter { it.positionSeconds.isFinite() && it.text.isNotBlank() }
            .sortedBy { it.positionSeconds }

        if (sortedRaw.isEmpty()) {
            return CondensePlan(emptyList(), emptyList(), 0.0)
        }

        val adjusted = ArrayList<AdjustedCue>(sortedRaw.size)
        for (i in sortedRaw.indices) {
            val cue = sortedRaw[i]
            val rawStart = cue.positionSeconds * speed + delay
            val nextRawStart = sortedRaw.getOrNull(i + 1)?.let { it.positionSeconds * speed + delay }
            val rawEnd = cue.endPositionSeconds
                ?.takeIf { it.isFinite() && it > cue.positionSeconds }
                ?.let { it * speed + delay }
                ?: run {
                    val fallback = rawStart + DEFAULT_FALLBACK_CUE_DURATION_SECONDS
                    if (nextRawStart != null && nextRawStart > rawStart + MIN_CUE_DURATION_SECONDS) {
                        min(fallback, nextRawStart)
                    } else {
                        fallback
                    }
                }

            val start = rawStart.coerceAtLeast(0.0).let { s ->
                if (maxDuration != null) min(s, maxDuration) else s
            }
            val end = rawEnd.coerceAtLeast(start + MIN_CUE_DURATION_SECONDS).let { e ->
                if (maxDuration != null) min(e, maxDuration) else e
            }
            if (end > start) {
                adjusted.add(AdjustedCue(text = cue.text.trim(), start = start, end = end))
            }
        }

        if (adjusted.isEmpty()) {
            return CondensePlan(emptyList(), emptyList(), 0.0)
        }

        // Build padded intervals and merge overlapping / close ones.
        data class RawSpan(val start: Double, val end: Double)
        val mergedSpans = mutableListOf<RawSpan>()
        for (cue in adjusted) {
            val paddedStart = (cue.start - safePadding).coerceAtLeast(0.0)
            val paddedEnd = (cue.end + safePadding).let { e ->
                if (maxDuration != null) min(e, maxDuration) else e
            }
            if (paddedEnd <= paddedStart) continue

            val last = mergedSpans.lastOrNull()
            if (last != null && paddedStart <= last.end + safeMergeGap) {
                mergedSpans[mergedSpans.lastIndex] = RawSpan(last.start, max(last.end, paddedEnd))
            } else {
                mergedSpans.add(RawSpan(paddedStart, paddedEnd))
            }
        }

        var cursor = 0.0
        val segments = ArrayList<CondenseSegment>(mergedSpans.size)
        for (span in mergedSpans) {
            val duration = span.end - span.start
            if (duration <= 0.0) continue
            segments.add(
                CondenseSegment(
                    sourceStartSeconds = span.start,
                    sourceEndSeconds = span.end,
                    condensedStartSeconds = cursor,
                    condensedEndSeconds = cursor + duration,
                ),
            )
            cursor += duration
        }

        // Remap each subtitle cue into the condensed timeline.
        val remappedCues = ArrayList<CondensedAudioCue>(adjusted.size)
        var segIdx = 0
        for (cue in adjusted) {
            while (segIdx < segments.lastIndex && segments[segIdx].sourceEndSeconds < cue.start) {
                segIdx++
            }
            val segment = segments.getOrNull(segIdx) ?: continue
            val clampedStart = cue.start.coerceIn(segment.sourceStartSeconds, segment.sourceEndSeconds)
            val clampedEnd = cue.end.coerceIn(clampedStart, segment.sourceEndSeconds)
            val condensedStart = segment.condensedStartSeconds + (clampedStart - segment.sourceStartSeconds)
            val condensedEnd = segment.condensedStartSeconds + (clampedEnd - segment.sourceStartSeconds)
            remappedCues.add(
                CondensedAudioCue(
                    index = remappedCues.size,
                    text = cue.text,
                    startSeconds = condensedStart,
                    endSeconds = max(condensedEnd, condensedStart + MIN_CUE_DURATION_SECONDS),
                ),
            )
        }

        return CondensePlan(
            segments = segments,
            remappedCues = remappedCues,
            estimatedCondensedSeconds = cursor,
        )
    }

    /**
     * Builds a balanced binary tree of FFmpeg `between(t,s,e)` expressions so FFmpeg's
     * expression parser stays well under its recursion limit even for 500+ segments.
     */
    fun buildAselectExpression(segments: List<CondenseSegment>): String {
        if (segments.isEmpty()) return "0"
        val terms = segments.map { seg ->
            "between(t,${seg.sourceStartSeconds.fmt()},${seg.sourceEndSeconds.fmt()})"
        }
        return combineBalanced(terms, 0, terms.size)
    }

    private fun combineBalanced(terms: List<String>, from: Int, to: Int): String {
        val count = to - from
        if (count == 1) return terms[from]
        val mid = from + count / 2
        val left = combineBalanced(terms, from, mid)
        val right = combineBalanced(terms, mid, to)
        return "($left+$right)"
    }

    /**
     * Finds the active cue index at [positionSeconds], or null if between cues.
     */
    fun findActiveCueIndex(cues: List<CondensedAudioCue>, positionSeconds: Double): Int? {
        if (cues.isEmpty() || !positionSeconds.isFinite()) return null
        var low = 0
        var high = cues.lastIndex
        var candidate = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (cues[mid].startSeconds <= positionSeconds + 0.05) {
                candidate = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        if (candidate < 0) return null
        // Check candidate and a few preceding cues in case of overlapping dialogue lines.
        for (i in candidate downTo max(0, candidate - 4)) {
            val cue = cues[i]
            if (positionSeconds >= cue.startSeconds - 0.05 && positionSeconds <= cue.endSeconds + 0.05) {
                return i
            }
        }
        return null
    }

    /**
     * Finds the nearest cue index at or before [positionSeconds] (for previous/next navigation).
     */
    fun findNearestCueIndex(cues: List<CondensedAudioCue>, positionSeconds: Double): Int {
        if (cues.isEmpty() || !positionSeconds.isFinite()) return 0
        var low = 0
        var high = cues.lastIndex
        var candidate = 0
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (cues[mid].startSeconds <= positionSeconds + 0.05) {
                candidate = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return candidate
    }

    private fun Double.fmt(): String =
        String.format(Locale.ROOT, "%.3f", this).trimEnd('0').trimEnd('.')
}
