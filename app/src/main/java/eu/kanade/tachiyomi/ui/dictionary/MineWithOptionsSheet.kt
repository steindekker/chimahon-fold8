package eu.kanade.tachiyomi.ui.dictionary

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import chimahon.anki.BingImageSearchSource
import chimahon.anki.ExampleSentence
import chimahon.anki.ExampleSentenceSource
import chimahon.anki.ImageCandidate
import chimahon.anki.ImageSearchSource
import chimahon.anki.LocalExampleSentenceSource
import chimahon.anki.MassifExampleSentenceSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.net.HttpURLConnection
import java.net.URL

/** The Picture picked in the options sheet, matching Hoshi Reader's `MineImageChoice`. */
internal sealed interface MineImageChoice {
    /** No picture. */
    data object None : MineImageChoice

    /** The book/manga/anime cover — only offered when the surface carries one. */
    data object Cover : MineImageChoice

    /** A Bing image at [url] (with CDN [fallbackUrl] if the original host blocks hotlinking). */
    data class Web(val url: String, val fallbackUrl: String? = null) : MineImageChoice

    /** The current page/frame/photo screenshot — only offered when the surface carries one. */
    data object Screenshot : MineImageChoice

    /** An animated AVIF clip of the current video scene — default on video surfaces. */
    data object AnimatedScene : MineImageChoice
}

internal data class MineWithOptionsUiState(
    val term: String = "",
    val loading: Boolean = false,
    val candidates: List<ExampleSentence> = emptyList(),
    val imageLoading: Boolean = false,
    val imageCandidates: List<ImageCandidate> = emptyList(),
)

private enum class MineStep { Sentence, Image }

/**
 * Bold range for the looked-up word in the current sentence, matching Hoshi Reader's
 * `inBookHighlights`.
 */
internal fun currentSentenceHighlights(
    sentence: String,
    matched: String,
    offset: Int?,
): List<IntRange> {
    if (matched.isBlank() || sentence.isBlank()) return emptyList()
    if (
        offset != null &&
        offset >= 0 &&
        offset + matched.length <= sentence.length &&
        sentence.regionMatches(offset, matched, 0, matched.length)
    ) {
        return listOf(offset until offset + matched.length)
    }
    val index = sentence.indexOf(matched)
    return if (index >= 0) listOf(index until index + matched.length) else emptyList()
}

/**
 * Two-step mining sheet identical to Hoshi Reader's `MineWithOptionsSheet`:
 * pick a sentence (bare term, current sentence if any, pack & Massif examples),
 * then pick an Image (None, optional Screenshot/Cover, and Bing image search results).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MineWithOptionsSheet(
    term: String,
    onConfirm: (selectedSentence: String?, images: List<MineImageChoice>) -> Unit,
    onDismiss: () -> Unit,
    currentSentence: ExampleSentence? = null,
    screenshotLoader: (suspend () -> Bitmap?)? = null,
    offersAnimatedScene: Boolean = false,
    coverLoader: (suspend () -> ByteArray?)? = null,
    exampleSentenceSource: ExampleSentenceSource = remember { MassifExampleSentenceSource() },
    localSentenceSource: LocalExampleSentenceSource = remember { LocalExampleSentenceSource.fromCurrentPack() },
    imageSearchSource: ImageSearchSource? = null,
) {
    val context = LocalContext.current
    val resolvedImageSource = imageSearchSource ?: remember(context) {
        BingImageSearchSource(context.applicationContext)
    }

    var state by remember(term) {
        mutableStateOf(MineWithOptionsUiState(term = term, loading = true, imageLoading = true))
    }

    LaunchedEffect(term) {
        state = MineWithOptionsUiState(term = term, loading = true, imageLoading = true)
        coroutineScope {
            launch {
                val local = loadOrEmpty {
                    withContext(Dispatchers.IO) { localSentenceSource.candidates(term) }
                }
                if (local.isNotEmpty()) {
                    state = state.copy(candidates = local)
                }
                val remote = loadOrEmpty { exampleSentenceSource.candidates(term) }
                val merged = local + remote.filter { sentence -> local.none { it.text == sentence.text } }
                state = state.copy(loading = false, candidates = merged)
            }
            launch {
                val images = loadOrEmpty { resolvedImageSource.candidates(term) }
                state = state.copy(imageLoading = false, imageCandidates = images)
            }
        }
    }

    // Prefetch thumbnails so the image step is instant.
    LaunchedEffect(state.imageCandidates) {
        val gate = Semaphore(THUMB_PREFETCH_CONCURRENCY)
        coroutineScope {
            state.imageCandidates.forEach { candidate ->
                launch { gate.withPermit { WebThumbBitmapCache.load(candidate.thumbUrl) } }
            }
        }
    }

    val termOption = term
        .takeIf { it.isNotBlank() }
        ?.let { ExampleSentence(it, listOf(0 until it.length)) }

    // One list = [term, in-book sentence?, ...pack & Massif examples].
    val options: List<MineOption> = buildList {
        if (termOption != null) add(MineOption.Term(termOption, term))
        if (currentSentence != null) add(MineOption.InBook(currentSentence))
        state.candidates.forEach { add(MineOption.Example(it)) }
    }
    // Default to the current sentence when present, else the term.
    val defaultIndex = if (currentSentence != null && termOption != null) 1 else 0
    var selectedOption by remember(term, currentSentence) { mutableStateOf(defaultIndex) }

    var step by remember(term) { mutableStateOf(MineStep.Sentence) }
    val offersScreenshot = screenshotLoader != null
    val offersCover = coverLoader != null
    // Default to animated scene on video, else screenshot, else cover, else empty (None).
    var selectedImages by remember(term, offersAnimatedScene, offersScreenshot, offersCover) {
        mutableStateOf<List<MineImageChoice>>(
            when {
                offersAnimatedScene -> listOf(MineImageChoice.AnimatedScene)
                offersScreenshot -> listOf(MineImageChoice.Screenshot)
                offersCover -> listOf(MineImageChoice.Cover)
                else -> emptyList()
            },
        )
    }

    val selectSingleImage: (MineImageChoice) -> Unit = { choice ->
        selectedImages = if (choice == MineImageChoice.None) emptyList() else listOf(choice)
    }
    val toggleImageMultiSelect: (MineImageChoice) -> Unit = { choice ->
        if (choice == MineImageChoice.None) {
            selectedImages = emptyList()
        } else {
            selectedImages = if (choice in selectedImages) {
                selectedImages.filterNot { it == choice }
            } else {
                selectedImages + choice
            }
        }
    }

    val isDesktopLayout = LocalConfiguration.current.screenWidthDp >= DESKTOP_MIN_WIDTH_DP

    val confirmSelection: () -> Unit = {
        onConfirm(options.getOrNull(selectedOption)?.picked(), selectedImages)
    }

    if (isDesktopLayout) {
        val desktopContent: @Composable () -> Unit = {
            DesktopMineWithOptionsContent(
                term = term,
                options = options,
                selectedOption = selectedOption,
                onSelectOption = { selectedOption = it },
                state = state,
                screenshotLoader = screenshotLoader,
                offersAnimatedScene = offersAnimatedScene,
                coverLoader = coverLoader,
                selectedImages = selectedImages,
                onSelectImage = selectSingleImage,
                onToggleImageMultiSelect = toggleImageMultiSelect,
                onConfirm = confirmSelection,
                onDismiss = onDismiss,
            )
        }
        if (context.findActivity() != null) {
            Dialog(
                onDismissRequest = onDismiss,
                properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth(0.86f)
                        .widthIn(max = 1040.dp)
                        .heightIn(max = 680.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 6.dp,
                    shadowElevation = 12.dp,
                ) {
                    desktopContent()
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.5f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth(0.86f)
                        .widthIn(max = 1040.dp)
                        .heightIn(max = 680.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 6.dp,
                    shadowElevation = 12.dp,
                ) {
                    desktopContent()
                }
            }
        }
        return
    }

    val sheetContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .testTag("mine-with-options-sheet")
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(MR.strings.anki_add_to),
                style = MaterialTheme.typography.titleLarge,
            )

            // Title and the buttons row stay pinned; only this middle section scrolls, so the
            // buttons are always reachable however short the screen.
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (step == MineStep.Sentence) {
                    Text(
                        text = stringResource(MR.strings.mine_with_options_sentence_section),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Column(modifier = Modifier.selectableGroup()) {
                        options.forEachIndexed { index, option ->
                            SentenceOption(
                                testTag = "mine-with-options-candidate-$index",
                                selected = selectedOption == index,
                                onSelect = { selectedOption = index },
                            ) {
                                Text(
                                    text = option.display.annotated(),
                                    style = MaterialTheme.typography.bodyMedium
                                        .copy(localeList = JapaneseLocale),
                                )
                            }
                        }
                        if (state.loading) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator()
                                Text(stringResource(MR.strings.mine_with_options_loading))
                            }
                        }
                    }
                } else {
                    val imageHeader = stringResource(MR.strings.mine_with_options_image_section)
                    Text(
                        text = if (selectedImages.size > 1) "$imageHeader (${selectedImages.size})" else imageHeader,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    ImageStep(
                        state = state,
                        screenshotLoader = screenshotLoader,
                        offersAnimatedScene = offersAnimatedScene,
                        coverLoader = coverLoader,
                        selectedImages = selectedImages,
                        onSelect = selectSingleImage,
                        onToggleMultiSelect = toggleImageMultiSelect,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (step == MineStep.Sentence) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("mine-with-options-cancel"),
                    ) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                    Button(
                        onClick = { step = MineStep.Image },
                        modifier = Modifier.testTag("mine-with-options-next"),
                    ) {
                        Text(stringResource(MR.strings.mine_with_options_next))
                    }
                } else {
                    TextButton(
                        onClick = { step = MineStep.Sentence },
                        modifier = Modifier.testTag("mine-with-options-back"),
                    ) {
                        Text(stringResource(MR.strings.mine_with_options_back))
                    }
                    Button(
                        onClick = confirmSelection,
                        modifier = Modifier.testTag("mine-with-options-add"),
                    ) {
                        Text(stringResource(MR.strings.mine_with_options_add))
                    }
                }
            }
        }
    }

    if (context.findActivity() != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
            sheetContent()
        }
    } else {
        // Fallback for non-Activity WindowManager overlays (e.g. ScreenLookupOverlayController)
        // where opening a ModalBottomSheet Dialog would fail without an Activity window token.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                shape = BottomSheetDefaults.ExpandedShape,
                color = BottomSheetDefaults.ContainerColor,
                tonalElevation = BottomSheetDefaults.Elevation,
            ) {
                Column(
                    modifier = Modifier.navigationBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BottomSheetDefaults.DragHandle()
                    sheetContent()
                }
            }
        }
    }
}

private const val DESKTOP_MIN_WIDTH_DP = 840
private const val IMAGE_GRID_COLUMNS = 3
private const val DESKTOP_IMAGE_GRID_COLUMNS = 4
private const val IMAGE_GRID_ROWS = 4
private const val THUMB_PREFETCH_CONCURRENCY = 4
private const val THUMB_CACHE_MAX_BYTES = 8 * 1024 * 1024
private val IMAGE_GRID_SPACING = 8.dp

@Composable
private fun DesktopMineWithOptionsContent(
    term: String,
    options: List<MineOption>,
    selectedOption: Int,
    onSelectOption: (Int) -> Unit,
    state: MineWithOptionsUiState,
    screenshotLoader: (suspend () -> Bitmap?)?,
    offersAnimatedScene: Boolean,
    coverLoader: (suspend () -> ByteArray?)?,
    selectedImages: List<MineImageChoice>,
    onSelectImage: (MineImageChoice) -> Unit,
    onToggleImageMultiSelect: (MineImageChoice) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .testTag("mine-with-options-sheet")
            .fillMaxWidth(),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 12.dp, top = 16.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(MR.strings.anki_add_to),
                style = MaterialTheme.typography.titleLarge,
            )
            if (term.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = term,
                        style = MaterialTheme.typography.titleMedium.copy(localeList = JapaneseLocale),
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(MR.strings.action_cancel),
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        // Side-by-side Sentence + Image panes
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
        ) {
            // Left pane: Sentence picker
            Column(
                modifier = Modifier
                    .weight(0.44f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(MR.strings.mine_with_options_sentence_section),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Column(
                    modifier = Modifier.selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    options.forEachIndexed { index, option ->
                        val isSelected = selectedOption == index
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            } else {
                                Color.Transparent
                            },
                        ) {
                            SentenceOption(
                                testTag = "mine-with-options-candidate-$index",
                                selected = isSelected,
                                onSelect = { onSelectOption(index) },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = option.display.annotated(),
                                    style = MaterialTheme.typography.bodyMedium
                                        .copy(localeList = JapaneseLocale),
                                )
                            }
                        }
                    }
                    if (state.loading) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                text = stringResource(MR.strings.mine_with_options_loading),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            )

            // Right pane: Image picker
            Column(
                modifier = Modifier
                    .weight(0.56f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val desktopImageHeader = stringResource(MR.strings.mine_with_options_image_section)
                Text(
                    text = if (selectedImages.size > 1) "$desktopImageHeader (${selectedImages.size})" else desktopImageHeader,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                ImageStep(
                    state = state,
                    screenshotLoader = screenshotLoader,
                    offersAnimatedScene = offersAnimatedScene,
                    coverLoader = coverLoader,
                    selectedImages = selectedImages,
                    onSelect = onSelectImage,
                    onToggleMultiSelect = onToggleImageMultiSelect,
                    columns = DESKTOP_IMAGE_GRID_COLUMNS,
                    showSourceBadges = true,
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        // Footer actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("mine-with-options-cancel"),
            ) {
                Text(stringResource(MR.strings.action_cancel))
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("mine-with-options-add"),
            ) {
                Text(stringResource(MR.strings.mine_with_options_add))
            }
        }
    }
}

@Composable
private fun ImageStep(
    state: MineWithOptionsUiState,
    screenshotLoader: (suspend () -> Bitmap?)?,
    offersAnimatedScene: Boolean = false,
    coverLoader: (suspend () -> ByteArray?)?,
    selectedImages: List<MineImageChoice>,
    onSelect: (MineImageChoice) -> Unit,
    onToggleMultiSelect: (MineImageChoice) -> Unit,
    columns: Int = IMAGE_GRID_COLUMNS,
    showSourceBadges: Boolean = false,
) {
    ImageOptionRow(
        testTag = "mine-with-options-image-none",
        label = stringResource(MR.strings.mine_with_options_image_none),
        selected = selectedImages.isEmpty(),
        onSelect = { onSelect(MineImageChoice.None) },
    )
    val showSelectionOrder = selectedImages.size > 1
    val coverDescription = stringResource(MR.strings.mine_with_options_image_cover)
    val screenshotDescription = stringResource(MR.strings.mine_with_options_image_screenshot)
    val animatedDescription = stringResource(MR.strings.pref_anki_screenshot_animated_scene)
    val leadingTiles = (if (offersAnimatedScene) 1 else 0) +
        (if (screenshotLoader != null) 1 else 0) +
        (if (coverLoader != null) 1 else 0)
    val maxTiles = columns * IMAGE_GRID_ROWS
    val webImages = state.imageCandidates.take((maxTiles - leadingTiles).coerceAtLeast(0))

    val tiles: List<@Composable () -> Unit> = buildList {
        if (offersAnimatedScene) {
            val order = selectedImages.indexOf(MineImageChoice.AnimatedScene).takeIf { it >= 0 }?.plus(1)
            add {
                Thumb(
                    cacheKey = Pair("animated_scene", screenshotLoader),
                    loadBitmap = {
                        runCatching { screenshotLoader?.invoke()?.asImageBitmap() }.getOrNull()
                    },
                    contentDescription = animatedDescription,
                    selected = order != null,
                    selectionOrder = if (showSelectionOrder) order else null,
                    onSelect = { onSelect(MineImageChoice.AnimatedScene) },
                    onToggleMultiSelect = { onToggleMultiSelect(MineImageChoice.AnimatedScene) },
                    badge = "AVIF",
                    modifier = Modifier.testTag("mine-with-options-image-animated"),
                )
            }
        }
        if (screenshotLoader != null) {
            val order = selectedImages.indexOf(MineImageChoice.Screenshot).takeIf { it >= 0 }?.plus(1)
            add {
                Thumb(
                    cacheKey = screenshotLoader,
                    loadBitmap = {
                        runCatching { screenshotLoader()?.asImageBitmap() }.getOrNull()
                    },
                    contentDescription = screenshotDescription,
                    selected = order != null,
                    selectionOrder = if (showSelectionOrder) order else null,
                    onSelect = { onSelect(MineImageChoice.Screenshot) },
                    onToggleMultiSelect = { onToggleMultiSelect(MineImageChoice.Screenshot) },
                    badge = if (showSourceBadges) screenshotDescription else null,
                    modifier = Modifier.testTag("mine-with-options-image-screenshot"),
                )
            }
        }
        if (coverLoader != null) {
            val order = selectedImages.indexOf(MineImageChoice.Cover).takeIf { it >= 0 }?.plus(1)
            add {
                Thumb(
                    cacheKey = coverLoader,
                    loadBitmap = {
                        runCatching {
                            coverLoader()?.let { bytes ->
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                            }
                        }.getOrNull()
                    },
                    contentDescription = coverDescription,
                    selected = order != null,
                    selectionOrder = if (showSelectionOrder) order else null,
                    onSelect = { onSelect(MineImageChoice.Cover) },
                    onToggleMultiSelect = { onToggleMultiSelect(MineImageChoice.Cover) },
                    badge = if (showSourceBadges) coverDescription else null,
                    modifier = Modifier.testTag("mine-with-options-image-cover"),
                )
            }
        }
        webImages.forEach { candidate ->
            val webChoice = MineImageChoice.Web(candidate.fullUrl, candidate.thumbUrl)
            val order = selectedImages.indexOfFirst {
                it is MineImageChoice.Web && it.url == candidate.fullUrl
            }.takeIf { it >= 0 }?.plus(1)
            add {
                Thumb(
                    cacheKey = candidate.thumbUrl,
                    cached = WebThumbBitmapCache.get(candidate.thumbUrl),
                    loadBitmap = { WebThumbBitmapCache.load(candidate.thumbUrl) },
                    contentDescription = candidate.title.ifBlank { candidate.fullUrl },
                    selected = order != null,
                    selectionOrder = if (showSelectionOrder) order else null,
                    onSelect = { onSelect(webChoice) },
                    onToggleMultiSelect = { onToggleMultiSelect(webChoice) },
                )
            }
        }
    }
    if (tiles.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(IMAGE_GRID_SPACING)) {
            tiles.chunked(columns).forEach { rowTiles ->
                Row(horizontalArrangement = Arrangement.spacedBy(IMAGE_GRID_SPACING)) {
                    rowTiles.forEach { tile ->
                        Box(modifier = Modifier.weight(1f)) { tile() }
                    }
                    repeat(columns - rowTiles.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    if (state.imageLoading) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator()
            Text(stringResource(MR.strings.mine_with_options_image_loading))
        }
    } else if (state.imageCandidates.isEmpty() && screenshotLoader == null && coverLoader == null) {
        Text(
            text = stringResource(MR.strings.mine_with_options_no_images),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun ImageOptionRow(
    testTag: String,
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        modifier = Modifier
            .testTag(testTag)
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label)
    }
}

private sealed interface ThumbState {
    data object Loading : ThumbState
    data class Loaded(val bitmap: ImageBitmap) : ThumbState
    data object Failed : ThumbState
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Thumb(
    cacheKey: Any?,
    loadBitmap: suspend () -> ImageBitmap?,
    contentDescription: String,
    selected: Boolean,
    onSelect: () -> Unit,
    onToggleMultiSelect: () -> Unit,
    modifier: Modifier = Modifier,
    selectionOrder: Int? = null,
    cached: ImageBitmap? = null,
    loading: Boolean = false,
    badge: String? = null,
) {
    val haptic = LocalHapticFeedback.current
    var lastPressHadCtrl by remember { mutableStateOf(false) }
    val thumb by produceState<ThumbState>(
        cached?.let { ThumbState.Loaded(it) } ?: ThumbState.Loading,
        cacheKey,
    ) {
        if (cached == null && !loading) {
            value = withContext(Dispatchers.IO) {
                loadBitmap()?.let { ThumbState.Loaded(it) } ?: ThumbState.Failed
            }
        }
    }
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .then(
                if (selected) {
                    Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                } else {
                    Modifier
                },
            )
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        if (ev.type == PointerEventType.Press) {
                            lastPressHadCtrl = ev.keyboardModifiers.isCtrlPressed
                        }
                    }
                }
            }
            .combinedClickable(
                onClick = {
                    if (lastPressHadCtrl) {
                        onToggleMultiSelect()
                    } else {
                        onSelect()
                    }
                },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggleMultiSelect()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        when (val s = thumb) {
            is ThumbState.Loaded -> Image(
                bitmap = s.bitmap,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            ThumbState.Loading -> CircularProgressIndicator(modifier = Modifier.size(20.dp))
            ThumbState.Failed -> Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
        }
        if (selectionOrder != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(22.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = selectionOrder.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        if (!badge.isNullOrBlank()) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

private object WebThumbBitmapCache {
    private val cache = object : LruCache<String, ImageBitmap>(THUMB_CACHE_MAX_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width.toLong() * value.height.toLong() * 4L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun get(url: String): ImageBitmap? = synchronized(cache) { cache.get(url) }

    suspend fun load(url: String): ImageBitmap? = withContext(Dispatchers.IO) {
        get(url)?.let { return@withContext it }
        val bitmap = decodeUrlBitmap(url) ?: return@withContext null
        synchronized(cache) { cache.put(url, bitmap) }
        bitmap
    }
}

private fun decodeUrlBitmap(url: String): ImageBitmap? =
    runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 10_000
            instanceFollowRedirects = true
        }
        try {
            conn.inputStream.use { BitmapFactory.decodeStream(it) }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()?.asImageBitmap()

@Composable
private fun SentenceOption(
    testTag: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Row(
        modifier = modifier
            .testTag(testTag)
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        content()
    }
}

private val JapaneseLocale = LocaleList("ja")

/** One row of the combined list; [display] is rendered, [picked] is handed to onConfirm. */
private sealed interface MineOption {
    val display: ExampleSentence

    /** null keeps the current sentence (mine as-is); a string overrides the sentence. */
    fun picked(): String?

    /** The bare term — mines the word itself as the sentence. */
    data class Term(override val display: ExampleSentence, val term: String) : MineOption {
        override fun picked() = term
    }

    /** The current/in-book sentence — keeps the base context (real offset intact). */
    data class InBook(override val display: ExampleSentence) : MineOption {
        override fun picked(): String? = null
    }

    /** A pack or Massif example — overrides the sentence with the example text. */
    data class Example(override val display: ExampleSentence) : MineOption {
        override fun picked() = display.text
    }
}

/** Bolds the highlighted ranges (the matched word — conjugations included for Massif examples). */
private fun ExampleSentence.annotated(): AnnotatedString =
    buildAnnotatedString {
        append(text)
        val bold = SpanStyle(fontWeight = FontWeight.Bold)
        highlights.forEach { range ->
            val start = range.first.coerceIn(0, text.length)
            val end = (range.last + 1).coerceIn(start, text.length)
            if (start < end) addStyle(bold, start, end)
        }
    }

private suspend fun <T> loadOrEmpty(block: suspend () -> List<T>): List<T> =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
