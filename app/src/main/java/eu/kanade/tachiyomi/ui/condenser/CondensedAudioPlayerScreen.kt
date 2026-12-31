package eu.kanade.tachiyomi.ui.condenser

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SubtitlesOff
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import chimahon.DictionaryRepository
import chimahon.MediaInfo
import chimahon.anki.AnkiMediaRequest
import chimahon.anki.AnkiSentenceAudioFailure
import chimahon.anki.AnkiSentenceAudioPreparation
import chimahon.anki.AnkiSentenceAudioSource
import chimahon.anki.LazyAnkiSentenceAudioProvider
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.condenser.AudioCondenserEngine
import eu.kanade.tachiyomi.data.condenser.AudioCondenserPlanner
import eu.kanade.tachiyomi.data.condenser.CondensedAudioCue
import eu.kanade.tachiyomi.data.condenser.CondensedAudioPlaybackService
import eu.kanade.tachiyomi.data.condenser.CondensedAudioRepository
import eu.kanade.tachiyomi.data.condenser.formatShortDuration
import eu.kanade.tachiyomi.ui.dictionary.DictionaryNativeWarmup
import eu.kanade.tachiyomi.ui.dictionary.DictionaryPreferences
import eu.kanade.tachiyomi.ui.dictionary.getDictionaryPaths
import eu.kanade.tachiyomi.ui.player.controls.SubtitleLookupRequest
import eu.kanade.tachiyomi.ui.player.controls.showPlayerAnkiMediaWarnings
import eu.kanade.tachiyomi.ui.reader.viewer.OcrLookupPopup
import eu.kanade.tachiyomi.ui.reader.viewer.extractOcrLookupString
import eu.kanade.tachiyomi.ui.reader.viewer.isLookupStartChar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tachiyomi.presentation.core.components.material.Scaffold
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

private val SPEED_STEPS = listOf(0.75f, 1.0f, 1.25f, 1.5f)

class CondensedAudioPlayerScreen(
    private val trackId: String,
) : Screen() {

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow

        DisposableEffect(Unit) {
            CondensedAudioPlaybackService.onUiObserverAttached()
            var ctx = context
            while (ctx is android.content.ContextWrapper && ctx !is android.app.Activity) {
                ctx = ctx.baseContext
            }
            val activity = ctx as? android.app.Activity
            val previousStream = activity?.volumeControlStream
            if (activity != null) {
                activity.volumeControlStream = android.media.AudioManager.STREAM_MUSIC
            }
            onDispose {
                if (activity != null && previousStream != null) {
                    activity.volumeControlStream = previousStream
                }
                CondensedAudioPlaybackService.onUiObserverDetached()
            }
        }

        val playbackState by CondensedAudioPlaybackService.state.collectAsState()
        val track = playbackState.track?.takeIf { it.id == trackId }
            ?: remember(trackId) { CondensedAudioRepository.getTrack(context, trackId) }

        LaunchedEffect(trackId) {
            if (playbackState.track?.id != trackId) {
                CondensedAudioPlaybackService.playTrack(context, trackId)
            }
        }

        val cues = if (playbackState.track?.id == trackId && playbackState.cues.isNotEmpty()) {
            playbackState.cues
        } else {
            remember(track?.id) {
                track?.let { CondensedAudioRepository.loadCues(context, it) }.orEmpty()
            }
        }

        val durationMs = playbackState.durationMs.takeIf { playbackState.track?.id == trackId && it > 0L }
            ?: track?.durationMs
            ?: 0L
        val positionMs = if (playbackState.track?.id == trackId) playbackState.positionMs else (track?.lastPositionMs ?: 0L)
        val isPlaying = playbackState.track?.id == trackId && playbackState.isPlaying

        var showSubtitles by remember { mutableStateOf(true) }
        var lookupRequest by remember { mutableStateOf<SubtitleLookupRequest?>(null) }
        var wasPlayingBeforeLookup by remember { mutableStateOf(false) }

        val activeCueIndex = remember(cues, positionMs) {
            AudioCondenserPlanner.findActiveCueIndex(cues, positionMs / 1000.0)
        }
        val listState = rememberLazyListState()

        LaunchedEffect(activeCueIndex, showSubtitles) {
            if (showSubtitles && activeCueIndex != null && lookupRequest == null) {
                val visible = listState.layoutInfo.visibleItemsInfo
                val isVisible = visible.any { it.index == activeCueIndex }
                if (!isVisible) {
                    listState.animateScrollToItem((activeCueIndex - 2).coerceAtLeast(0))
                }
            }
        }

        val openLookup: (SubtitleLookupRequest) -> Unit = { req ->
            if (lookupRequest == null) {
                wasPlayingBeforeLookup = isPlaying
            }
            if (isPlaying) {
                CondensedAudioPlaybackService.pause(context)
            }
            lookupRequest = req
        }
        val dismissLookup = {
            lookupRequest = null
            if (wasPlayingBeforeLookup) {
                wasPlayingBeforeLookup = false
                CondensedAudioPlaybackService.resume(context)
            }
        }

        BackHandler(enabled = lookupRequest != null, onBack = dismissLookup)

        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                topBar = { scrollBehavior ->
                    AppBar(
                        title = track?.animeTitle ?: "Condensed audio",
                        subtitle = track?.episodeName?.takeIf { it.isNotBlank() },
                        navigateUp = navigator::pop,
                        scrollBehavior = scrollBehavior,
                        actions = {
                            IconButton(onClick = { showSubtitles = !showSubtitles }) {
                                Icon(
                                    imageVector = if (showSubtitles) Icons.Default.Subtitles else Icons.Default.SubtitlesOff,
                                    contentDescription = if (showSubtitles) "Hide subtitles" else "Show subtitles",
                                )
                            }
                        },
                    )
                },
                bottomBar = {
                    val currentSpeed = playbackState.speed
                    TransportControlsBar(
                        positionMs = positionMs,
                        durationMs = durationMs,
                        isPlaying = isPlaying,
                        speed = currentSpeed,
                        onCycleSpeed = {
                            val idx = SPEED_STEPS.indexOfFirst { kotlin.math.abs(it - currentSpeed) < 0.05f }
                            val next = SPEED_STEPS[(idx + 1) % SPEED_STEPS.size]
                            CondensedAudioPlaybackService.setSpeed(context, next)
                        },
                        onSeek = { CondensedAudioPlaybackService.seekTo(context, it) },
                        onPreviousCue = { CondensedAudioPlaybackService.previousCue(context) },
                        onNextCue = { CondensedAudioPlaybackService.nextCue(context) },
                        onReplayCue = {
                            val idx = activeCueIndex ?: AudioCondenserPlanner.findNearestCueIndex(cues, positionMs / 1000.0)
                            cues.getOrNull(idx)?.let { cue ->
                                CondensedAudioPlaybackService.seekTo(context, (cue.startSeconds * 1000.0).toLong())
                            }
                        },
                        onTogglePlayPause = {
                            if (playbackState.track?.id != trackId) {
                                CondensedAudioPlaybackService.playTrack(context, trackId)
                            } else {
                                CondensedAudioPlaybackService.togglePlayPause(context)
                            }
                        },
                    )
                },
            ) { contentPadding ->
                if (!showSubtitles) {
                    HiddenSubtitlesView(
                        animeTitle = track?.animeTitle.orEmpty(),
                        episodeName = track?.episodeName.orEmpty(),
                        coverFile = track?.let { CondensedAudioRepository.coverFile(context, it) },
                        onShowSubtitles = { showSubtitles = true },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(contentPadding),
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(contentPadding),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(cues, key = { _, cue -> cue.index }) { index, cue ->
                            val isActive = index == activeCueIndex
                            val cueKey = condensedCueKey(cue)
                            val highlightRange = lookupRequest
                                ?.takeIf { it.nativeCueKey == cueKey }
                                ?.let { req ->
                                    val start = (req.charOffset + req.matchOffset).coerceIn(0, cue.text.length)
                                    val length = if (req.matchedCharCount > 0) req.matchedCharCount else 1
                                    val end = (start + length).coerceIn(start, cue.text.length)
                                    if (start < end) start until end else null
                                }
                            CondensedCueRow(
                                cue = cue,
                                isActive = isActive,
                                highlightRange = highlightRange,
                                onSeekToCue = {
                                    CondensedAudioPlaybackService.seekTo(
                                        context,
                                        (cue.startSeconds * 1000.0).toLong(),
                                    )
                                },
                                onLookupWord = openLookup,
                            )
                        }
                    }
                }
            }

            if (track != null) {
                CondensedLookupPopupHost(
                    track = track,
                    request = lookupRequest,
                    onDismiss = dismissLookup,
                    onTermMatched = { count, offset ->
                        lookupRequest = lookupRequest?.copy(
                            matchedCharCount = count,
                            matchOffset = offset,
                        )
                    },
                )
            }
        }
    }
}

private fun condensedCueKey(cue: CondensedAudioCue): String =
    "condensed:${cue.index}:${cue.startSeconds}"

@Composable
private fun CondensedCueRow(
    cue: CondensedAudioCue,
    isActive: Boolean,
    highlightRange: IntRange?,
    onSeekToCue: () -> Unit,
    onLookupWord: (SubtitleLookupRequest) -> Unit,
) {
    var textLayoutResult by remember(cue.index, cue.text) { mutableStateOf<TextLayoutResult?>(null) }
    var textOrigin by remember { mutableStateOf(Offset.Zero) }

    val bgColor = if (isActive) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val highlightColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
    val displayText = remember(cue.text, highlightRange, highlightColor) {
        buildAnnotatedString {
            append(cue.text)
            if (highlightRange != null) {
                val start = highlightRange.first.coerceIn(0, cue.text.length)
                val end = (highlightRange.last + 1).coerceIn(start, cue.text.length)
                if (start < end) {
                    addStyle(
                        style = SpanStyle(background = highlightColor),
                        start = start,
                        end = end,
                    )
                }
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = formatShortDuration((cue.startSeconds * 1000.0).toLong()),
            style = MaterialTheme.typography.labelSmall,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onSeekToCue)
                .padding(horizontal = 6.dp, vertical = 3.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = displayText,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            onTextLayout = { textLayoutResult = it },
            modifier = Modifier
                .weight(1f)
                .onGloballyPositioned { coords ->
                    textOrigin = coords.positionInRoot()
                }
                .pointerInput(cue.index, cue.text) {
                    detectTapGestures(
                        onTap = { tapOffset ->
                            val req = buildCondensedCueLookupRequest(
                                cue = cue,
                                textLayoutResult = textLayoutResult,
                                textOrigin = textOrigin,
                                localOffset = tapOffset,
                            )
                            if (req != null) {
                                onLookupWord(req)
                            } else {
                                onSeekToCue()
                            }
                        },
                    )
                },
        )
    }
}

private fun buildCondensedCueLookupRequest(
    cue: CondensedAudioCue,
    textLayoutResult: TextLayoutResult?,
    textOrigin: Offset,
    localOffset: Offset,
): SubtitleLookupRequest? {
    val layout = textLayoutResult ?: return null
    if (cue.text.isEmpty()) return null
    val lineIndex = layout.getLineForVerticalPosition(localOffset.y)
    if (lineIndex !in 0 until layout.lineCount) return null
    if (localOffset.y < layout.getLineTop(lineIndex) || localOffset.y > layout.getLineBottom(lineIndex)) return null
    if (localOffset.x < layout.getLineLeft(lineIndex) || localOffset.x > layout.getLineRight(lineIndex)) return null
    val rawOffset = layout.getOffsetForPosition(localOffset).coerceIn(0, cue.text.lastIndex)
    val startOffset = when {
        isLookupStartChar(cue.text[rawOffset]) -> rawOffset
        rawOffset > 0 && isLookupStartChar(cue.text[rawOffset - 1]) -> rawOffset - 1
        else -> return null
    }
    val lookup = extractOcrLookupString(cue.text, startOffset).take(80).trim()
    if (lookup.isBlank()) return null

    val box = layout.getBoundingBox(startOffset)
    val anchorLeft = textOrigin.x + box.left
    val anchorTop = textOrigin.y + box.top
    val anchorWidth = box.width.coerceAtLeast(1f)
    val anchorHeight = box.height.coerceAtLeast(1f)

    return SubtitleLookupRequest(
        lookupString = lookup,
        fullText = cue.text,
        charOffset = startOffset,
        tapCharOffset = startOffset,
        lineText = cue.text,
        lineIndex = 0,
        lineStartOffset = 0,
        anchorX = anchorLeft,
        anchorY = anchorTop,
        anchorWidth = anchorWidth,
        anchorHeight = anchorHeight,
        lineLeft = anchorLeft,
        lineTop = anchorTop,
        lineWidth = anchorWidth,
        lineHeight = anchorHeight,
        cueStartSeconds = cue.startSeconds,
        cueEndSeconds = cue.endSeconds,
        nativeCueKey = condensedCueKey(cue),
    )
}

@Composable
private fun HiddenSubtitlesView(
    animeTitle: String,
    episodeName: String,
    coverFile: java.io.File?,
    onShowSubtitles: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val coverBitmap = remember(coverFile?.absolutePath) {
        coverFile?.let { runCatching { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }.getOrNull() }
    }
    Box(
        modifier = modifier.padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(160.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Headphones,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = animeTitle,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (episodeName.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = episodeName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            TextButton(onClick = onShowSubtitles) {
                Icon(imageVector = Icons.Default.Subtitles, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Show subtitles to peek or mine")
            }
        }
    }
}

@Composable
private fun TransportControlsBar(
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    speed: Float,
    onCycleSpeed: () -> Unit,
    onSeek: (Long) -> Unit,
    onPreviousCue: () -> Unit,
    onNextCue: () -> Unit,
    onReplayCue: () -> Unit,
    onTogglePlayPause: () -> Unit,
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val safeDuration = durationMs.coerceAtLeast(1L)
    val sliderValue = if (isDragging) {
        dragFraction
    } else {
        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    }
    val displayPosMs = if (isDragging) (dragFraction * safeDuration).toLong() else positionMs

    Surface(
        tonalElevation = 4.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Slider(
                    value = sliderValue,
                    onValueChange = {
                        isDragging = true
                        dragFraction = it
                    },
                    onValueChangeFinished = {
                        isDragging = false
                        onSeek((dragFraction * safeDuration).toLong())
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatShortDuration(displayPosMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = formatShortDuration(durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Box(modifier = Modifier.fillMaxWidth()) {
                    TextButton(
                        onClick = onCycleSpeed,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.align(Alignment.CenterStart),
                    ) {
                        Text(
                            text = "${if (speed == 1.0f) "1" else speed}x",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onPreviousCue) {
                            Icon(
                                imageVector = Icons.Default.SkipPrevious,
                                contentDescription = "Previous line",
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        FilledIconButton(
                            onClick = onTogglePlayPause,
                            modifier = Modifier.size(56.dp),
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                modifier = Modifier.size(32.dp),
                            )
                        }
                        IconButton(onClick = onNextCue) {
                            Icon(
                                imageVector = Icons.Default.SkipNext,
                                contentDescription = "Next line",
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = onReplayCue,
                        modifier = Modifier.align(Alignment.CenterEnd),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Replay,
                            contentDescription = "Replay line",
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CondensedLookupPopupHost(
    track: eu.kanade.tachiyomi.data.condenser.CondensedAudioTrack,
    request: SubtitleLookupRequest?,
    onDismiss: () -> Unit,
    onTermMatched: (Int, Int) -> Unit,
) {
    val context = LocalContext.current
    val dictionaryPreferences = remember { Injekt.get<DictionaryPreferences>() }
    val repository = remember { Injekt.get<DictionaryRepository>() }
    val activeProfile = remember(track.animeId, track.sourceId, track.sourceLang) {
        dictionaryPreferences.profileResolver.resolve(
            animeId = track.animeId ?: 0L,
            sourceId = track.sourceId ?: 0L,
            sourceLang = track.sourceLang,
        )
    }

    LaunchedEffect(activeProfile) {
        DictionaryNativeWarmup.warm(context)
        withContext(Dispatchers.IO) {
            repository.warmUp(getDictionaryPaths(context, activeProfile), activeProfile.id)
        }
    }

    val audioFile = remember(track.id) { CondensedAudioRepository.audioFile(context, track) }
    val mediaRequest: AnkiMediaRequest? = remember(request, audioFile) {
        request?.let { req ->
            val start = req.cueStartSeconds
            val end = req.cueEndSeconds
            AnkiMediaRequest(
                LazyAnkiSentenceAudioProvider {
                    if (start == null || end == null) {
                        AnkiSentenceAudioPreparation.Unavailable(AnkiSentenceAudioFailure.TIMING_UNAVAILABLE)
                    } else {
                        val bytes = AudioCondenserEngine.extractCueAudioBytes(
                            audioFile = audioFile,
                            startSeconds = start,
                            endSeconds = end,
                            cacheDir = context.cacheDir,
                        )
                        if (bytes != null) {
                            AnkiSentenceAudioPreparation.Ready(
                                AnkiSentenceAudioSource.fromBytes(bytes, "m4a"),
                            )
                        } else {
                            AnkiSentenceAudioPreparation.Unavailable(AnkiSentenceAudioFailure.EXTRACTION_FAILED)
                        }
                    }
                },
            )
        }
    }

    OcrLookupPopup(
        visible = request != null,
        lookupString = request?.lookupString.orEmpty(),
        fullText = request?.fullText.orEmpty(),
        charOffset = request?.charOffset ?: 0,
        onDismiss = onDismiss,
        repository = repository,
        anchorX = request?.anchorX ?: 0f,
        anchorY = request?.anchorY ?: 0f,
        anchorWidth = request?.anchorWidth ?: 0f,
        anchorHeight = request?.anchorHeight ?: 0f,
        isVertical = false,
        activeProfile = activeProfile,
        type = "anime",
        mediaInfo = MediaInfo(
            mangaTitle = track.animeTitle,
            chapterName = track.episodeName,
        ),
        onRequestScreenshot = { null },
        onRequestCover = {
            withContext(Dispatchers.IO) {
                CondensedAudioRepository.coverFile(context, track)?.let { file ->
                    runCatching { file.readBytes() }.getOrNull()
                }
            }
        },
        mediaRequest = mediaRequest,
        onAnkiMediaWarnings = context::showPlayerAnkiMediaWarnings,
        usePopup = false,
        dismissOnOutsideTap = true,
        onTermMatched = onTermMatched,
        modifier = Modifier.pointerInput(Unit) { detectTapGestures {} },
        titleId = track.animeId?.toString(),
    )
}
