package eu.kanade.tachiyomi.data.condenser

import eu.kanade.tachiyomi.ui.player.PlayerViewModel.SubtitleCue
import eu.kanade.tachiyomi.ui.player.utils.SubtitleListTiming
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class AudioCondenserPlannerTest {

    @Test
    fun mergesCloseCuesAndRemapsTimestampsIntoCondensedTimeline() {
        val cues = listOf(
            SubtitleCue(index = 0, text = "おはよう", positionSeconds = 10.0, endPositionSeconds = 12.0),
            SubtitleCue(index = 1, text = "いい天気だね", positionSeconds = 12.6, endPositionSeconds = 15.0),
            SubtitleCue(index = 2, text = "また明日", positionSeconds = 30.0, endPositionSeconds = 32.0),
        )

        val plan = AudioCondenserPlanner.plan(
            cues = cues,
            timing = SubtitleListTiming(speed = 1.0, delaySeconds = 0.0),
            paddingSeconds = 0.25,
            mergeGapSeconds = 0.5,
            totalDurationSeconds = 60.0,
        )

        // First two cues: [9.75, 12.25] and [12.35, 15.25] -> gap is 0.1s <= 0.5s -> merged to [9.75, 15.25] (len 5.5s)
        // Third cue: [29.75, 32.25] (len 2.5s) -> condensed [5.5, 8.0]
        assertEquals(2, plan.segments.size)
        assertEquals(9.75, plan.segments[0].sourceStartSeconds, 1e-6)
        assertEquals(15.25, plan.segments[0].sourceEndSeconds, 1e-6)
        assertEquals(0.0, plan.segments[0].condensedStartSeconds, 1e-6)
        assertEquals(5.5, plan.segments[0].condensedEndSeconds, 1e-6)

        assertEquals(29.75, plan.segments[1].sourceStartSeconds, 1e-6)
        assertEquals(32.25, plan.segments[1].sourceEndSeconds, 1e-6)
        assertEquals(5.5, plan.segments[1].condensedStartSeconds, 1e-6)
        assertEquals(8.0, plan.segments[1].condensedEndSeconds, 1e-6)
        assertEquals(8.0, plan.estimatedCondensedSeconds, 1e-6)

        assertEquals(3, plan.remappedCues.size)
        assertEquals(0.25, plan.remappedCues[0].startSeconds, 1e-6)
        assertEquals(2.25, plan.remappedCues[0].endSeconds, 1e-6)
        assertEquals(2.85, plan.remappedCues[1].startSeconds, 1e-6)
        assertEquals(5.25, plan.remappedCues[1].endSeconds, 1e-6)
        assertEquals(5.75, plan.remappedCues[2].startSeconds, 1e-6)
        assertEquals(7.75, plan.remappedCues[2].endSeconds, 1e-6)
    }

    @Test
    fun appliesSubtitleDelayAndBalancedAselectExpression() {
        val cues = (0 until 200).map { i ->
            val start = i * 5.0
            SubtitleCue(index = i, text = "行$i", positionSeconds = start, endPositionSeconds = start + 1.0)
        }
        val plan = AudioCondenserPlanner.plan(
            cues = cues,
            timing = SubtitleListTiming(speed = 1.0, delaySeconds = 1.0),
            paddingSeconds = 0.2,
            mergeGapSeconds = 0.0,
        )

        assertEquals(200, plan.segments.size)
        assertEquals(0.8, plan.segments.first().sourceStartSeconds, 1e-6)

        val expr = AudioCondenserPlanner.buildAselectExpression(plan.segments)
        assertTrue(expr.contains("between(t,0.8,2.2)"))
        // Balanced binary tree for 200 elements should have max nesting depth <= 9
        var depth = 0
        var maxDepth = 0
        for (c in expr) {
            if (c == '(') {
                depth++
                if (depth > maxDepth) maxDepth = depth
            } else if (c == ')') {
                depth--
            }
        }
        assertTrue(maxDepth <= 10, "Expected balanced tree depth <= 10, got $maxDepth")
    }

    @Test
    fun findActiveCueIndexMatchesWithinCueAndReturnsNullOutside() {
        val cues = listOf(
            CondensedAudioCue(index = 0, text = "一", startSeconds = 1.0, endSeconds = 2.0),
            CondensedAudioCue(index = 1, text = "二", startSeconds = 5.0, endSeconds = 6.5),
        )
        assertNull(AudioCondenserPlanner.findActiveCueIndex(cues, 0.2))
        assertEquals(0, AudioCondenserPlanner.findActiveCueIndex(cues, 1.5))
        assertNull(AudioCondenserPlanner.findActiveCueIndex(cues, 3.5))
        assertEquals(1, AudioCondenserPlanner.findActiveCueIndex(cues, 6.0))
        assertEquals(0, AudioCondenserPlanner.findNearestCueIndex(cues, 3.5))
    }

    @Test
    fun storeSavesLoadsUpdatesAndDeletesTrack(@TempDir tempDir: File) {
        val store = CondensedAudioStore(tempDir)
        val audio = File(tempDir, "t1.m4a").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        assertTrue(audio.isFile)

        val track = CondensedAudioTrack(
            id = "t1",
            animeTitle = "Test Anime",
            episodeName = "Episode 1",
            audioFileName = "t1.m4a",
            cuesFileName = "t1.cues.json",
            durationMs = 10_000L,
            originalDurationMs = 24_000L,
            cueCount = 1,
            createdAtMillis = 1234L,
        )
        val cues = listOf(CondensedAudioCue(0, "テスト", 0.5, 2.0))

        store.saveTrack(track, cues)
        assertEquals(1, store.loadTracks().size)
        assertEquals(cues, store.loadCues(track))

        store.updateLastPosition("t1", 4_200L)
        assertEquals(4_200L, store.loadTracks().first().lastPositionMs)

        store.deleteTrack("t1")
        assertTrue(store.loadTracks().isEmpty())
        assertTrue(!audio.exists())
    }
}
