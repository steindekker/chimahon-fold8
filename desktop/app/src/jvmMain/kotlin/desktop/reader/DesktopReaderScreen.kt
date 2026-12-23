package desktop.reader

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import chimahon.ocr.CropPresets
import desktop.DesktopWindowTitle
import desktop.input.DesktopReaderInput
import desktop.view.DesktopViewHost
import desktop.view.desktopTouchInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import eu.kanade.presentation.reader.ChapterListDialog
import eu.kanade.presentation.reader.OcrRegionSelector
import eu.kanade.presentation.reader.OcrSearchDialog
import eu.kanade.presentation.reader.OrientationSelectDialog
import eu.kanade.presentation.reader.ReaderPageActionsDialog
import eu.kanade.presentation.reader.ReaderPageIndicator
import eu.kanade.presentation.reader.ReadingModeSelectDialog
import eu.kanade.presentation.reader.appbars.NavBarType
import eu.kanade.presentation.reader.appbars.ReaderAppBars
import eu.kanade.presentation.reader.settings.ReaderSettingsDialog
import eu.kanade.presentation.reader.stats.MangaStatsSheet
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.databinding.ReaderActivityBinding
import eu.kanade.tachiyomi.ui.dictionary.DictionaryNativeWarmup
import eu.kanade.tachiyomi.ui.dictionary.DictionaryPreferences
import eu.kanade.tachiyomi.ui.dictionary.OcrSelectionPanel
import eu.kanade.tachiyomi.ui.dictionary.OcrSelectionPanelState
import eu.kanade.tachiyomi.ui.dictionary.cropAroundAnchor
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.reader.ReaderViewModel
import eu.kanade.tachiyomi.ui.reader.ReaderNavigationOverlayView
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.setting.ReaderOcrSource
import eu.kanade.tachiyomi.ui.reader.setting.ReaderOrientation
import eu.kanade.tachiyomi.ui.reader.setting.ReaderSettingsScreenModel
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.loader.HttpPageLoader
import eu.kanade.tachiyomi.ui.reader.viewer.OcrLookupPopup
import eu.kanade.tachiyomi.ui.reader.viewer.Viewer
import eu.kanade.tachiyomi.ui.reader.viewer.pager.PagerPageHolder
import eu.kanade.tachiyomi.ui.reader.viewer.pager.PagerViewer
import eu.kanade.tachiyomi.ui.reader.viewer.webtoon.WebtoonPageHolder
import eu.kanade.tachiyomi.ui.reader.viewer.webtoon.WebtoonViewer
import android.net.Uri
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import eu.kanade.presentation.reader.ReaderContentOverlay
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.i18n.MR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JFileChooser

/**
 * Desktop reader host: the real [ReaderViewModel] drives all reading logic
 * (chapter loading, auto webtoon/pager detection, page progress, bookmarks,
 * dialogs, adjacent chapters) and the real Chimahon pager/webtoon viewers
 * (created by the real `ReadingMode.toViewer` factory) render pages through
 * SSIV into a Skia surface. The real Compose app bars/dialogs render VM state
 * on top. No Chimahon code is modified; this host only supplies the desktop
 * `ReaderActivity` leaf and the Android-view embedding surface.
 */
@Composable
fun DesktopReaderScreen(
    mangaId: Long,
    chapterId: Long,
    onBack: () -> Unit = {},
    onToggleFullscreen: () -> Unit = {},
) {
    val vm = remember { ReaderViewModel(androidx.lifecycle.SavedStateHandle()) }
    val state by vm.state.collectAsState()
    val scope = rememberCoroutineScope()
    val prefs = vm.readerPreferences
    val context = LocalContext.current
    val dictionaryRepository = remember { Injekt.get<chimahon.DictionaryRepository>() }
    val sourceManager = remember { Injekt.get<SourceManager>() }

    var currentViewer by remember { mutableStateOf<Viewer?>(null) }
    var initError by remember { mutableStateOf<String?>(null) }
    var assistUrl by remember { mutableStateOf<String?>(null) }
    var frameTick by remember { mutableIntStateOf(0) }
    val invalidateChannel = remember { kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED) }
    val requestFrame: () -> Unit = remember(invalidateChannel) {
        { invalidateChannel.trySend(Unit) }
    }
    LaunchedEffect(invalidateChannel) {
        for (ignored in invalidateChannel) {
            withFrameNanos { frameTimeNanos ->
                android.view.Choreographer.dispatchPendingFrames(frameTimeNanos)
                frameTick++
            }
        }
    }

    var ocrPopupState by remember { mutableStateOf<DesktopOcrPopupState?>(null) }
    var ocrPopupVisible by remember { mutableStateOf(false) }
    val ocrPopupDesktopController = remember { eu.kanade.tachiyomi.ui.reader.viewer.OcrPopupDesktopController() }
    var ocrSelectionPanelState by remember { mutableStateOf<OcrSelectionPanelState?>(null) }
    var ocrRegionSelecting by remember { mutableStateOf(false) }
    var ocrRegionScanning by remember { mutableStateOf(false) }
    var ocrRegionJob by remember { mutableStateOf<Job?>(null) }
    var ocrNativeNavigate by remember { mutableStateOf<((Int) -> Unit)?>(null) }
    var cachedActiveProfile by remember { mutableStateOf<chimahon.anki.AnkiProfile?>(null) }
    var cachedTermPaths by remember { mutableStateOf<chimahon.DictionaryPaths?>(null) }
    var cachedTermPathsRevision by remember { mutableStateOf(0L) }

    val viewerContainer = remember { FrameLayout(context) }
    val navigationOverlay = remember {
        // Empty AttributeSet (all defaults) for the overlay's (context, attrs) ctor.
        val emptyAttrs = java.lang.reflect.Proxy.newProxyInstance(
            context.javaClass.classLoader,
            arrayOf(android.util.AttributeSet::class.java),
        ) { _, method, _ ->
            when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                java.lang.Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                java.lang.Float.TYPE -> 0f
                java.lang.Double.TYPE -> 0.0
                else -> null
            }
        } as android.util.AttributeSet
        ReaderNavigationOverlayView(context, emptyAttrs)
    }
    val rootFrame = remember {
        FrameLayout(context).apply {
            addView(viewerContainer)
            addView(navigationOverlay)
        }
    }

    val activity = remember {
        ReaderActivity().apply {
            viewModel = vm
            binding = ReaderActivityBinding().apply {
                this.navigationOverlay = navigationOverlay
                this.viewerContainer = viewerContainer
            }
        }
    }

    val host = remember {
        ReaderHost(
            root = rootFrame,
            getViewer = { currentViewer },
            activity = activity,
            getVm = { vm },
        )
    }

    fun getOrRefreshLookupPaths(): Pair<chimahon.anki.AnkiProfile, chimahon.DictionaryPaths> {
        val dictPrefs = Injekt.get<DictionaryPreferences>()
        val profile = cachedActiveProfile ?: run {
            val manga = vm.manga
            val sourceId = manga?.source ?: 0L
            val sourceLang = if (sourceId != 0L) sourceManager.getOrStub(sourceId).lang else ""
            dictPrefs.profileResolver.resolve(
                mangaId = manga?.id ?: 0L,
                sourceId = sourceId,
                sourceLang = sourceLang,
            ).also { cachedActiveProfile = it }
        }
        val dirRevision = File(context.getExternalFilesDir(null), "dictionaries").lastModified()
        val paths = cachedTermPaths?.takeIf { cachedTermPathsRevision == dirRevision }
            ?: eu.kanade.tachiyomi.ui.dictionary.getDictionaryPaths(context, profile)
                .also {
                    cachedTermPaths = it
                    cachedTermPathsRevision = dirRevision
                }
        return profile to paths
    }

    fun warmOcrResourcesAsync() {
        DictionaryNativeWarmup.warm(context)
        scope.launch(Dispatchers.IO) {
            val (profile, dictPaths) = getOrRefreshLookupPaths()
            dictionaryRepository.warmUp(dictPaths, profile.id)
        }
    }

    /**
     * ReaderActivity's Mokuro export: OCR the active chapter and write the
     * `.mokuro` JSON payload to a user-chosen file. Android uses
     * CreateDocument; desktop uses a Swing save dialog.
     */
    fun exportCurrentChapterMokuro() {
        scope.launch {
            val exported = try {
                vm.exportCurrentChapterMokuro()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                System.err.println("[desktop-reader] mokuro export failed: $e")
                context.toast(MR.strings.unknown_error)
                return@launch
            }
            if (exported == null) {
                context.toast(MR.strings.export_mokuro_empty)
                return@launch
            }
            val (fileName, content) = exported
            val target = withContext(Dispatchers.IO) {
                desktop.util.NativeFileDialogs.pickSaveFile(
                    title = context.stringResource(MR.strings.action_export_mokuro),
                    suggestedName = fileName,
                    extensions = listOf("mokuro", "json"),
                )
            } ?: return@launch
            val ok = runCatching {
                target.absoluteFile.parentFile?.mkdirs()
                target.writeText(content, Charsets.UTF_8)
            }.isSuccess
            if (ok) {
                context.toast(context.stringResource(MR.strings.export_mokuro_success, fileName))
            } else {
                context.toast(MR.strings.unknown_error)
            }
        }
    }

    fun clearActiveOcrBlock() {
        when (val viewer = vm.state.value.viewer) {
            is PagerViewer -> {
                for (i in 0 until viewer.pager.childCount) {
                    val holder = viewer.pager.getChildAt(i) as? PagerPageHolder
                    if (holder?.hasActiveOcrBlock == true) {
                        holder.dismissActiveOcrBlock()
                        break
                    }
                }
            }
            is WebtoonViewer -> {
                for (i in 0 until viewer.recycler.childCount) {
                    val holder = viewer.recycler.getChildViewHolder(
                        viewer.recycler.getChildAt(i),
                    ) as? WebtoonPageHolder
                    if (holder?.hasActiveOcrBlock == true) {
                        holder.dismissActiveOcrBlock()
                        break
                    }
                }
            }
        }
    }

    fun dismissOcrSelectionPanel() {
        ocrSelectionPanelState = null
        clearActiveOcrBlock()
    }

    fun cancelOcrRegion() {
        ocrRegionJob?.cancel()
        ocrRegionJob = null
        ocrRegionSelecting = false
        ocrRegionScanning = false
    }

    fun startOcrRegionSelection() {
        if (!vm.isOcrAllowedForCurrentManga()) return
        ocrPopupVisible = false
        dismissOcrSelectionPanel()
        vm.showMenus(false)
        ocrRegionSelecting = true
    }

    fun rescanOcrRegion(selection: android.graphics.RectF) {
        if (ocrRegionScanning) return
        val viewer = vm.state.value.viewer
        val regions = when (viewer) {
            is PagerViewer -> viewer.ocrRegions(selection)
            is WebtoonViewer -> viewer.ocrRegions(selection)
            else -> emptyList()
        }
        if (regions.isEmpty()) {
            context.toast(MR.strings.ocr_region_unavailable)
            return
        }
        ocrRegionScanning = true
        ocrRegionJob = scope.launch {
            try {
                vm.rescanOcrRegions(regions)
                if (vm.state.value.viewer === viewer) {
                    when (viewer) {
                        is PagerViewer -> viewer.refreshOcr()
                        is WebtoonViewer -> viewer.refreshOcr()
                    }
                }
                ocrRegionSelecting = false
                requestFrame()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                context.toast(MR.strings.ocr_region_failed)
            } finally {
                ocrRegionScanning = false
            }
        }
    }

    fun toggleOcrFromReader() {
        val enabled = vm.toggleOcrEnabled()
        if (enabled) warmOcrResourcesAsync()
        when (val viewer = vm.state.value.viewer) {
            is PagerViewer -> viewer.setOcrEnabled(enabled)
            is WebtoonViewer -> viewer.setOcrEnabled(enabled)
        }
        requestFrame()
        context.toast(if (enabled) MR.strings.action_enable_ocr else MR.strings.action_disable_ocr)
    }

    fun selectOcrSourceFromReader(source: ReaderOcrSource) {
        if (!vm.setOcrSource(source) || !vm.isOcrEnabled()) return
        when (val viewer = vm.state.value.viewer) {
            is PagerViewer -> {
                viewer.setOcrEnabled(false)
                viewer.setOcrEnabled(true)
            }
            is WebtoonViewer -> {
                viewer.setOcrEnabled(false)
                viewer.setOcrEnabled(true)
            }
        }
        requestFrame()
    }

    fun bindViewerOcrCallbacks(viewer: Viewer) {
        val showPopup: (
            String, String, Int, Float, Float, Float, Float, Boolean, chimahon.MediaInfo?, ReaderPage?,
        ) -> Unit = { lookupString, fullText, charOffset, anchorX, anchorY, anchorWidth, anchorHeight, isVertical, mediaHint, sourcePage ->
            eu.kanade.tachiyomi.ui.dictionary.LookupProfilingAndroid.install(context)
            val profilingId = chimahon.diagnostics.LookupProfiler.start(lookupString)
            val (profile, termPaths) = getOrRefreshLookupPaths()
            val deferred = scope.async(Dispatchers.Default) {
                dictionaryRepository.lookupWithSearchResolution(
                    lookupString,
                    termPaths,
                    profile,
                    profilingId = profilingId,
                )
            }
            val curState = vm.state.value
            val mediaInfo = mediaHint ?: if (curState.manga != null && curState.currentChapter != null) {
                chimahon.MediaInfo(
                    mangaTitle = curState.manga!!.title,
                    chapterName = curState.currentChapter!!.chapter.name,
                )
            } else {
                null
            }
            scope.launch(Dispatchers.Main) {
                ocrPopupState = DesktopOcrPopupState(
                    lookupString, fullText, charOffset, dictionaryRepository,
                    anchorX, anchorY, anchorWidth, anchorHeight,
                    isVertical, profile, mediaInfo, sourcePage, deferred,
                )
                ocrSelectionPanelState = null
                ocrPopupVisible = true
            }
            scope.launch(Dispatchers.Default) {
                val result = try { deferred.await() } catch (_: Exception) { null }
                val firstMatched = result?.results?.firstOrNull()?.matched
                val charCount = firstMatched?.codePointCount(0, firstMatched.length) ?: return@launch
                val rect = withContext(Dispatchers.Main) {
                    val matched = when (viewer) {
                        is PagerViewer -> {
                            var matchedRect: android.graphics.RectF? = null
                            for (i in 0 until viewer.pager.childCount) {
                                val h = viewer.pager.getChildAt(i) as? PagerPageHolder
                                if (h?.hasActiveOcrBlock == true) {
                                    matchedRect = h.refineActiveOcrBlock(charCount)
                                    break
                                }
                            }
                            matchedRect
                        }
                        is WebtoonViewer -> viewer.refineActiveOcrBlock(charCount)
                        else -> null
                    }
                    requestFrame()
                    matched
                }
                if (rect != null) {
                    withContext(Dispatchers.Main) {
                        ocrPopupState = ocrPopupState?.copy(
                            anchorX = rect.left,
                            anchorY = rect.top,
                            anchorWidth = rect.width(),
                            anchorHeight = rect.height(),
                        )
                    }
                }
            }
        }
        val showSelection: (String, Float, Float, Float, Float) -> Unit = { text, ax, ay, aw, ah ->
            scope.launch(Dispatchers.Main) {
                ocrPopupVisible = false
                ocrSelectionPanelState = OcrSelectionPanelState(
                    text = text,
                    anchorX = ax,
                    anchorY = ay,
                    anchorWidth = aw,
                    anchorHeight = ah,
                )
            }
        }
        val dismissPopupCb: () -> Unit = {
            scope.launch(Dispatchers.Main) { ocrPopupVisible = false }
        }
        when (viewer) {
            is PagerViewer -> {
                viewer.onShowOcrPopup = showPopup
                viewer.onShowOcrSelectionPanel = showSelection
                viewer.onDismissOcrPopup = dismissPopupCb
            }
            is WebtoonViewer -> {
                viewer.onShowOcrPopup = showPopup
                viewer.onShowOcrSelectionPanel = showSelection
                viewer.onDismissOcrPopup = dismissPopupCb
            }
        }
    }

    var showShortcutsHelp by remember { mutableStateOf(false) }
    var showGoToPageDialog by remember { mutableStateOf(false) }
    var lastPointerMoveMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var cursorHidden by remember { mutableStateOf(false) }
    val atmospherePrefs = remember { context.getSharedPreferences("desktop_reader_atmosphere", 0) }
    var atmosphereMode by remember {
        mutableStateOf(
            DesktopAtmosphereMode.fromKey(atmospherePrefs.getString("mode", DesktopAtmosphereMode.STARRY_SPHERE.key)),
        )
    }
    var viewportW by remember { mutableIntStateOf(1) }
    var viewportH by remember { mutableIntStateOf(1) }
    var parallaxX by remember { mutableFloatStateOf(0f) }
    var parallaxY by remember { mutableFloatStateOf(0f) }

    val blankPointerIcon = remember {
        val img = java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        PointerIcon(
            Toolkit.getDefaultToolkit().createCustomCursor(img, java.awt.Point(0, 0), "blank_reader_cursor"),
        )
    }

    // Live desktop window title showing current manga, chapter, and page.
    LaunchedEffect(state.manga?.title, state.currentChapter?.chapter?.name, state.currentPage, state.currentChapter?.pages?.size) {
        val mangaTitle = state.manga?.title?.takeIf { it.isNotBlank() }
        val chapterName = state.currentChapter?.chapter?.name?.takeIf { it.isNotBlank() }
        val total = state.currentChapter?.pages?.size ?: 0
        val page = state.currentPage
        DesktopWindowTitle.title = when {
            mangaTitle != null && chapterName != null && total > 0 && page > 0 ->
                "$mangaTitle — $chapterName ($page/$total) · Chimahon"
            mangaTitle != null && chapterName != null ->
                "$mangaTitle — $chapterName · Chimahon"
            mangaTitle != null -> "$mangaTitle · Chimahon"
            else -> "Chimahon"
        }
    }
    DisposableEffect(Unit) {
        onDispose { DesktopWindowTitle.reset() }
    }

    // Auto-hide idle mouse cursor in the reader after 2.5s when unobstructed.
    val cursorShouldStayVisible = state.menuVisible ||
        state.dialog != null ||
        ocrPopupVisible ||
        ocrRegionSelecting ||
        ocrSelectionPanelState != null ||
        showShortcutsHelp ||
        showGoToPageDialog
    LaunchedEffect(lastPointerMoveMs, cursorShouldStayVisible) {
        if (cursorShouldStayVisible) {
            cursorHidden = false
            return@LaunchedEffect
        }
        cursorHidden = false
        delay(2_500)
        cursorHidden = true
    }

    DisposableEffect(host) {
        DesktopReaderInput.keyHandler = { key ->
            val modalBlockingKeys = state.dialog != null ||
                showGoToPageDialog ||
                ocrSelectionPanelState != null ||
                ocrPopupDesktopController.isModalSheetOpen()
            when {
                showShortcutsHelp && (key == Key.Escape || key == Key.H) -> {
                    showShortcutsHelp = false
                    true
                }
                showGoToPageDialog && key == Key.Escape -> {
                    showGoToPageDialog = false
                    true
                }
                ocrRegionSelecting && key == Key.Escape -> {
                    cancelOcrRegion()
                    true
                }
                ocrSelectionPanelState != null && key == Key.Escape -> {
                    dismissOcrSelectionPanel()
                    true
                }
                ocrPopupVisible && key == Key.Escape -> {
                    if (ocrPopupDesktopController.dismissTopmost?.invoke() != true) {
                        ocrPopupVisible = false
                        clearActiveOcrBlock()
                        requestFrame()
                    }
                    true
                }
                // While a modal text-input dialog (Search / GoToPage / MineWithOptions / AI Explain)
                // is open, do not intercept single-letter or navigation shortcuts.
                modalBlockingKeys -> false
                ocrPopupVisible && (key == Key.A || key == Key.Enter) -> {
                    ocrPopupDesktopController.mineCurrentEntry?.invoke()
                    true
                }
                ocrPopupVisible && key == Key.W -> {
                    ocrPopupDesktopController.playCurrentAudio?.invoke()
                    true
                }
                ocrPopupVisible && key == Key.E -> {
                    ocrPopupDesktopController.openCurrentInAnki?.invoke()
                    true
                }
                ocrPopupVisible && (key == Key.DirectionUp || key == Key.PageUp) -> {
                    ocrNativeNavigate?.invoke(-1)
                    true
                }
                ocrPopupVisible && (key == Key.DirectionDown || key == Key.PageDown) -> {
                    ocrNativeNavigate?.invoke(1)
                    true
                }
                key == Key.H -> {
                    showShortcutsHelp = !showShortcutsHelp
                    true
                }
                key == Key.F || key == Key.F11 -> {
                    onToggleFullscreen()
                    true
                }
                key == Key.M -> {
                    activity.toggleMenu()
                    true
                }
                key == Key.O -> {
                    toggleOcrFromReader()
                    true
                }
                key == Key.D -> {
                    val nextDouble = !vm.state.value.doublePages
                    vm.setDoublePages(nextDouble)
                    context.toast(if (nextDouble) "Page layout: Double Page (D)" else "Page layout: Single Page (D)")
                    true
                }
                key == Key.S -> {
                    if (vm.state.value.doublePages) {
                        activity.shiftDoublePages()
                        context.toast("Shifted double-page spread (S)")
                    } else {
                        context.toast("Shift spread applies in Double Page mode (D)")
                    }
                    true
                }
                key == Key.C -> {
                    vm.toggleCropBorders()
                    val nowCropped = when {
                        ReadingMode.fromPreference(vm.getMangaReadingMode(resolveDefault = true)).type is ReadingMode.ViewerType.Pager ->
                            prefs.cropBorders().get()
                        ReadingMode.fromPreference(vm.getMangaReadingMode(resolveDefault = true)) == ReadingMode.WEBTOON ->
                            prefs.cropBordersWebtoon().get()
                        else -> prefs.cropBordersContinuousVertical().get()
                    }
                    context.toast(if (nowCropped) "Crop borders: On (C)" else "Crop borders: Off (C)")
                    true
                }
                key == Key.B -> {
                    val willBookmark = !vm.state.value.bookmarked
                    vm.toggleChapterBookmark()
                    context.toast(if (willBookmark) "Chapter bookmarked (B)" else "Bookmark removed (B)")
                    true
                }
                key == Key.R -> {
                    if (vm.isOcrAllowedForCurrentManga()) {
                        startOcrRegionSelection()
                        true
                    } else {
                        false
                    }
                }
                key == Key.T -> {
                    val nextOutline = !prefs.ocrOutlineVisible().get()
                    prefs.ocrOutlineVisible().set(nextOutline)
                    context.toast(if (nextOutline) "OCR box outlines: Shown (T)" else "OCR box outlines: Hidden (T)")
                    true
                }
                key == Key.G -> {
                    if ((vm.state.value.currentChapter?.pages?.size ?: 0) > 1) {
                        showGoToPageDialog = true
                        true
                    } else {
                        false
                    }
                }
                key == Key.Slash || key == Key.Search -> {
                    if (vm.isOcrAllowedForCurrentManga()) {
                        vm.openOcrSearchDialog()
                        true
                    } else {
                        false
                    }
                }
                key == Key.Plus -> {
                    if (host.zoomByStep(1.5f)) {
                        requestFrame()
                        true
                    } else {
                        false
                    }
                }
                key == Key.Minus -> {
                    if (host.zoomByStep(-1.5f)) {
                        requestFrame()
                        true
                    } else {
                        false
                    }
                }
                key == Key.Zero -> {
                    if (host.resetZoom()) {
                        requestFrame()
                        context.toast("Zoom reset (0)")
                        true
                    } else {
                        false
                    }
                }
                key == Key.Z -> {
                    val next = !prefs.desktopCursorPanMode().get()
                    prefs.desktopCursorPanMode().set(next)
                    eu.kanade.tachiyomi.ui.reader.viewer.DesktopInputState.cursorPanMode = next
                    if (!next) host.stopCursorPan()
                    context.toast(if (next) "Hover-pan zoom: On (Z)" else "Hover-pan zoom: Off (Z)")
                    true
                }
                key == Key.U -> {
                    val currentModel = prefs.imageUpscalerModel().get()
                    val nextModel = if (currentModel == chimahon.upscaler.UpscalerModel.OFF) {
                        chimahon.upscaler.UpscalerModel.HOSHI_RESUNET_2X
                    } else {
                        chimahon.upscaler.UpscalerModel.OFF
                    }
                    prefs.imageUpscalerModel().set(nextModel)
                    context.toast("Upscaler: ${if (nextModel == chimahon.upscaler.UpscalerModel.OFF) "Off" else "Hoshi Kanji 2x"}")
                    true
                }
                key == Key.V -> {
                    val nextMode = atmosphereMode.next()
                    atmosphereMode = nextMode
                    atmospherePrefs.edit().putString("mode", nextMode.key).apply()
                    context.toast("Atmosphere: ${nextMode.label} (V)")
                    true
                }
                key == Key.MoveHome -> {
                    if (vm.state.value.currentChapter?.pages?.isNotEmpty() == true) {
                        activity.moveToPageIndex(0)
                        context.toast("First page")
                        true
                    } else {
                        false
                    }
                }
                key == Key.MoveEnd -> {
                    val lastIdx = (vm.state.value.currentChapter?.pages?.size ?: 0) - 1
                    if (lastIdx >= 0) {
                        activity.moveToPageIndex(lastIdx)
                        context.toast("Last page")
                        true
                    } else {
                        false
                    }
                }
                !ocrPopupVisible && key == Key.Copy -> {
                    scope.launch(Dispatchers.IO) {
                        val bmp = vm.getCurrentPageBitmap(null)
                        val copied = bmp != null && runCatching {
                            Toolkit.getDefaultToolkit().systemClipboard.setContents(
                                ImageTransferable(bmp.image()),
                                null,
                            )
                            true
                        }.getOrDefault(false)
                        withContext(Dispatchers.Main) {
                            context.toast(if (copied) "Page copied to clipboard" else "Could not copy page")
                        }
                    }
                    true
                }
                key == Key.N -> {
                    scope.launch {
                        vm.loadNextChapter()
                        activity.moveToPageIndex(0)
                    }
                    true
                }
                key == Key.P -> {
                    scope.launch {
                        vm.loadPreviousChapter()
                        activity.moveToPageIndex(0)
                    }
                    true
                }
                else -> host.key(key)
            }
        }
        desktopand.ViewHooks.setInvalidateHook { requestFrame() }
        desktopand.ViewHooks.setLayoutHook {
            host.markLayout()
            requestFrame()
        }
        android.view.Choreographer.setFramePump { requestFrame() }
        onDispose {
            android.view.Choreographer.setFramePump(null)
            desktopand.ViewHooks.setInvalidateHook(null)
            desktopand.ViewHooks.setLayoutHook(null)
            DesktopReaderInput.keyHandler = null
            currentViewer?.destroy()
            // ReaderActivity.onPause(): persist the reading session before
            // tearing down. Blocking IO flush makes the write survive a
            // window-close exitApplication() that would otherwise kill a
            // launched coroutine first.
            runCatching {
                runBlocking(Dispatchers.IO) {
                    withContext(NonCancellable) { vm.updateHistory() }
                }
            }
            runCatching { vm.onActivityFinish() }
        }
    }

    LaunchedEffect(mangaId, chapterId) {
        val result = vm.init(mangaId, chapterId, null)
        if (result.isSuccess) {
            // ReaderActivity.onResume(): start the read timer so the session
            // duration is non-zero when updateHistory() runs on exit.
            vm.restartReadTimer()
        } else {
            initError = result.exceptionOrNull()?.message ?: "Failed to load chapter"
        }
    }

    val resolvedMode = if (state.manga != null) vm.getMangaReadingMode() else -1
    var activeMode by remember { mutableIntStateOf(-1) }
    DisposableEffect(state.manga?.id, resolvedMode) {
        if (state.manga != null && resolvedMode >= 0) {
            activeMode = resolvedMode
            val newViewer = ReadingMode.toViewer(resolvedMode, activity, null)
            bindViewerOcrCallbacks(newViewer)
            currentViewer?.destroy()
            viewerContainer.removeAllViews()
            currentViewer = newViewer
            vm.onViewerLoaded(newViewer)
            if (vm.isOcrEnabled()) {
                warmOcrResourcesAsync()
                when (newViewer) {
                    is PagerViewer -> newViewer.setOcrEnabled(true)
                    is WebtoonViewer -> newViewer.setOcrEnabled(true)
                }
            }
            viewerContainer.addView(newViewer.getView())
            host.relayout()
            requestFrame()
        }
        onDispose { }
    }

    // Collect ViewModel events continuously so rendezvous `eventChannel.send(...)`
    // calls inside ReaderViewModel (e.g. setMangaReadingMode / setMangaOrientationType)
    // never deadlock the UI thread, and preloaded/reloaded chapters update live.
    LaunchedEffect(vm, activity) {
        vm.eventFlow.collect { event ->
            when (event) {
                is ReaderViewModel.Event.ReloadViewerChapters -> {
                    val latestMode = if (vm.state.value.manga != null) vm.getMangaReadingMode() else -1
                    if (latestMode == activeMode) {
                        vm.state.value.viewerChapters?.let { chapters ->
                            currentViewer?.setChapters(chapters)
                            host.relayout()
                            requestFrame()
                        }
                    }
                }
                is ReaderViewModel.Event.PageChanged -> requestFrame()
                is ReaderViewModel.Event.SavedImage -> when (val result = event.result) {
                    is ReaderViewModel.SaveImageResult.Success -> context.toast(MR.strings.picture_saved)
                    is ReaderViewModel.SaveImageResult.Error -> {
                        System.err.println("[desktop-reader] save image failed: ${result.error}")
                        context.toast(MR.strings.error_saving_picture)
                    }
                }
                is ReaderViewModel.Event.ShareImage -> {
                    event.uri.toFileOrNull()?.takeIf { it.isFile }?.let { openSharedImage(context, it) }
                }
                is ReaderViewModel.Event.CopyImage -> {
                    event.uri.toFileOrNull()?.takeIf { it.isFile }?.let { copyImageToClipboard(context, it) }
                }
                is ReaderViewModel.Event.SetCoverResult -> {
                    context.toast(
                        when (event.result) {
                            ReaderViewModel.SetAsCoverResult.Success -> MR.strings.cover_updated
                            ReaderViewModel.SetAsCoverResult.AddToLibraryFirst -> MR.strings.notification_first_add_to_library
                            ReaderViewModel.SetAsCoverResult.Error -> MR.strings.notification_cover_update_failed
                        },
                    )
                }
                else -> Unit
            }
        }
    }

    LaunchedEffect(state.viewerChapters, currentViewer) {
        val chapters = state.viewerChapters ?: return@LaunchedEffect
        currentViewer?.setChapters(chapters)
        host.relayout()
        requestFrame()
        assistUrl = withContext(Dispatchers.IO) {
            runCatching { vm.getChapterUrl() }.getOrNull()
        }
    }

    val openAssistUrl: () -> Unit = {
        assistUrl?.let { url ->
            runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
        }
    }
    val copyAssistUrl: () -> Unit = {
        assistUrl?.let { url ->
            runCatching {
                java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(
                    java.awt.datatransfer.StringSelection(url),
                    null,
                )
            }
        }
    }

    val pages = state.currentChapter?.pages.orEmpty()
    val readingMode = ReadingMode.fromPreference(
        if (state.manga != null) vm.getMangaReadingMode(resolveDefault = true) else ReadingMode.DEFAULT.flagValue
    )
    val rawReadingMode = ReadingMode.fromPreference(
        if (state.manga != null) vm.getMangaReadingMode(resolveDefault = false) else ReadingMode.DEFAULT.flagValue
    )
    val orientation = ReaderOrientation.fromPreference(
        if (state.manga != null) vm.getMangaOrientation(resolveDefault = false) else ReaderOrientation.DEFAULT.flagValue
    )
    val enabledButtonsFlow = remember(prefs) {
        prefs.readerBottomButtons().changes().map { it.toImmutableSet() }
    }
    val enabledButtons by enabledButtonsFlow.collectAsState(
        initial = remember(prefs) { prefs.readerBottomButtons().get().toImmutableSet() },
    )
    val showPageNumber by prefs.showPageNumber().collectAsState()
    val cropPaged by prefs.cropBorders().collectAsState()
    val cropWebtoon by prefs.cropBordersWebtoon().collectAsState()
    val cropContinuous by prefs.cropBordersContinuousVertical().collectAsState()
    val dualPageSplit by prefs.dualPageSplitPaged().collectAsState()
    val ocrOverlayEnabled by prefs.ocrOverlayEnabled().collectAsState()
    val ocrEnabled = (ocrOverlayEnabled || state.regionOcrEnabled) && vm.isOcrAllowedForCurrentManga()

    val dictionaryPreferences = remember { Injekt.get<DictionaryPreferences>() }
    val ocrOutlineVisible by prefs.ocrOutlineVisible().collectAsState()
    val ocrBoxScaleX by dictionaryPreferences.ocrBoxScaleX().collectAsState()
    val ocrBoxScaleY by dictionaryPreferences.ocrBoxScaleY().collectAsState()
    val ocrBoxOpacity by dictionaryPreferences.ocrBoxOpacity().collectAsState()
    val activeOcrTextOpacity by dictionaryPreferences.activeOcrTextOpacity().collectAsState()
    val activeOcrBgOpacity by dictionaryPreferences.activeOcrBgOpacity().collectAsState()

    LaunchedEffect(
        currentViewer,
        ocrOutlineVisible,
        ocrBoxScaleX,
        ocrBoxScaleY,
        ocrBoxOpacity,
        activeOcrTextOpacity,
        activeOcrBgOpacity,
    ) {
        when (val viewer = currentViewer) {
            is PagerViewer -> {
                viewer.setOcrOutlineVisible(ocrOutlineVisible)
                viewer.setOcrBoxScale(ocrBoxScaleX, ocrBoxScaleY)
                viewer.setOcrBoxOpacity(ocrBoxOpacity)
                viewer.setActiveOcrTextOpacity(activeOcrTextOpacity)
                viewer.setActiveOcrBgOpacity(activeOcrBgOpacity)
                requestFrame()
            }
            is WebtoonViewer -> {
                viewer.setOcrOutlineVisible(ocrOutlineVisible)
                viewer.setOcrBoxScale(ocrBoxScaleX, ocrBoxScaleY)
                viewer.setOcrBoxOpacity(ocrBoxOpacity)
                viewer.setActiveOcrTextOpacity(activeOcrTextOpacity)
                viewer.setActiveOcrBgOpacity(activeOcrBgOpacity)
                requestFrame()
            }
        }
    }

    val isPager = readingMode.type is ReadingMode.ViewerType.Pager
    val cropEnabled = when {
        isPager -> cropPaged
        readingMode == ReadingMode.WEBTOON -> cropWebtoon
        else -> cropContinuous
    }
    val settingsScreenModel = remember {
        ReaderSettingsScreenModel(
            readerState = vm.state,
            onChangeReadingMode = vm::setMangaReadingMode,
            onChangeOrientation = vm::setMangaOrientationType,
        )
    }

    val colorOverlayEnabled by prefs.colorFilter().collectAsState()
    val colorOverlay by prefs.colorFilterValue().collectAsState()
    val colorOverlayMode by prefs.colorFilterMode().collectAsState()
    val colorOverlayBlendMode = remember(colorOverlayMode) {
        ReaderPreferences.ColorFilterMode.getOrNull(colorOverlayMode)?.second
    }
    LaunchedEffect(vm) {
        // ReaderActivity mirrors the custom brightness preference into the
        // overlay state; the overlay itself dims negative values on desktop.
        combine(
            prefs.customBrightness().changes(),
            prefs.customBrightnessValue().changes(),
        ) { enabled, value -> if (enabled) value else 0 }
            .collect { vm.setBrightnessOverlayValue(it) }
    }

    val cursorPanMode by prefs.desktopCursorPanMode().collectAsState()
    LaunchedEffect(cursorPanMode) {
        eu.kanade.tachiyomi.ui.reader.viewer.DesktopInputState.cursorPanMode = cursorPanMode
    }
    LaunchedEffect(ocrPopupVisible) {
        eu.kanade.tachiyomi.ui.reader.viewer.DesktopInputState.isOcrPopupOpen = ocrPopupVisible
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        DesktopReaderAtmosphere(
            mode = atmosphereMode,
            parallaxX = parallaxX,
            parallaxY = parallaxY,
            modifier = Modifier.fillMaxSize(),
        )
        if (initError != null) {
            Text(
                text = initError.orEmpty(),
                color = Color.White,
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        } else if (state.viewerChapters == null || currentViewer == null) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
        } else {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerHoverIcon(if (cursorHidden) blankPointerIcon else PointerIcon.Default)
                    .onSizeChanged {
                        viewportW = it.width.coerceAtLeast(1)
                        viewportH = it.height.coerceAtLeast(1)
                        host.layout(it.width, it.height)
                    }
                    .desktopTouchInput(
                        host.viewHost,
                        onEvent = requestFrame,
                        onPointerActivity = {
                            lastPointerMoveMs = System.currentTimeMillis()
                            if (cursorHidden) cursorHidden = false
                        },
                        onSecondaryClick = {
                            if (ocrPopupVisible) {
                                if (ocrPopupDesktopController.dismissTopmost?.invoke() != true) {
                                    ocrPopupVisible = false
                                    clearActiveOcrBlock()
                                }
                            } else {
                                activity.toggleMenu()
                            }
                            true
                        },
                        onTertiaryClick = {
                            val activeView = host.findActiveOcrImageView()
                            if (activeView != null && activeView.isZoomedIn()) {
                                host.resetZoom()
                            } else {
                                val nextDouble = !vm.state.value.doublePages
                                vm.setDoublePages(nextDouble)
                                context.toast(if (nextDouble) "Page layout: Double Page" else "Page layout: Single Page")
                            }
                            true
                        },
                        onMouseBack = {
                            host.key(Key.VolumeDown)
                            true
                        },
                        onMouseForward = {
                            host.key(Key.VolumeUp)
                            true
                        },
                        onScrollAt = { deltaY, x, y, isCtrlPressed, eventTime ->
                            if (ocrPopupVisible && ocrPopupDesktopController.containsScreenPoint(x, y)) {
                                false
                            } else {
                                host.wheelAt(deltaY, x, y, isCtrlPressed, eventTime)
                                true
                            }
                        },
                        onHover = { x, y, isShiftPressed, eventTime ->
                            parallaxX = ((x / viewportW.toFloat()) - 0.5f) * 2f
                            parallaxY = ((y / viewportH.toFloat()) - 0.5f) * 2f
                            if (ocrPopupVisible && ocrPopupDesktopController.containsScreenPoint(x, y)) {
                                false
                            } else {
                                host.hoverAt(x, y, isShiftPressed, cursorPanMode, eventTime)
                            }
                        },
                    ),
            ) {
                // Reading frameTick in the draw phase makes viewer invalidates
                // redraw without recomposing the Compose tree.
                frameTick
                val w = size.width.toInt().coerceAtLeast(1)
                val h = size.height.toInt().coerceAtLeast(1)
                drawIntoCanvas { canvas ->
                    host.render(canvas.nativeCanvas, w, h)
                }
            }
            ReaderContentOverlay(
                brightness = state.brightnessOverlayValue,
                color = colorOverlay.takeIf { colorOverlayEnabled },
                colorBlendMode = colorOverlayBlendMode,
            )
        }

        if (state.menuVisible) {
            DesktopReaderAppBars(
                visible = true,
                mangaTitle = state.manga?.title,
                chapterTitle = state.currentChapter?.chapter?.name,
                navigateUp = onBack,
                onClickTopAppBar = {},
                bookmarked = state.bookmarked,
                onToggleBookmarked = vm::toggleChapterBookmark,
                onOpenInWebView = if (assistUrl != null) openAssistUrl else null,
                onOpenInBrowser = if (assistUrl != null) openAssistUrl else null,
                onShare = if (assistUrl != null) copyAssistUrl else null,
                viewer = state.viewer,
                onNextChapter = {
                    scope.launch {
                        vm.loadNextChapter()
                        activity.moveToPageIndex(0)
                    }
                },
                enabledNext = state.viewerChapters?.nextChapter != null,
                onPreviousChapter = {
                    scope.launch {
                        vm.loadPreviousChapter()
                        activity.moveToPageIndex(0)
                    }
                },
                enabledPrevious = state.viewerChapters?.prevChapter != null,
                currentPage = state.currentPage,
                totalPages = pages.size,
                onPageIndexChange = { index ->
                    activity.isScrollingThroughPages = true
                    activity.moveToPageIndex(index)
                },
                readingMode = rawReadingMode,
                onClickReadingMode = vm::openReadingModeSelectDialog,
                orientation = orientation,
                onClickOrientation = vm::openOrientationModeSelectDialog,
                cropEnabled = cropEnabled,
                onClickCropBorder = { vm.toggleCropBorders() },
                onClickSettings = vm::openSettingsDialog,
                onClickMangaStats = vm::openMangaStatsSheet,
                isExhToolsVisible = state.ehUtilsVisible,
                onSetExhUtilsVisibility = vm::showEhUtils,
                isAutoScroll = state.autoScroll,
                isAutoScrollEnabled = state.isAutoScrollEnabled,
                onToggleAutoscroll = vm::toggleAutoScroll,
                autoScrollFrequency = state.ehAutoscrollFreq,
                onSetAutoScrollFrequency = vm::setAutoScrollFrequency,
                onClickAutoScrollHelp = vm::openAutoScrollHelpDialog,
                onClickRetryAll = {
                    val currentIndex = (state.currentPage - 1).coerceAtLeast(0)
                    pages.filter { it.status is Page.State.Error }.forEach { page ->
                        page.status = Page.State.Queue
                        val loader = page.chapter.pageLoader
                        if (page.index == currentIndex && loader is HttpPageLoader) {
                            loader.boostPage(page)
                        } else {
                            loader?.retryPage(page)
                        }
                    }
                    host.relayout()
                    requestFrame()
                },
                onClickRetryAllHelp = vm::openRetryAllHelp,
                onClickBoostPage = {
                    val currentPage = pages.getOrNull((state.currentPage - 1).coerceAtLeast(0))
                    val loader = currentPage?.chapter?.pageLoader as? HttpPageLoader
                    if (currentPage != null && loader != null && currentPage.status !is Page.State.Error) {
                        loader.boostPage(currentPage)
                    }
                },
                onClickBoostPageHelp = vm::openBoostPageHelp,
                navBarType = NavBarType.Bottom,
                currentPageText = state.currentPageText,
                enabledButtons = enabledButtons,
                currentReadingMode = readingMode,
                dualPageSplitEnabled = dualPageSplit,
                doublePages = state.doublePages,
                onClickChapterList = vm::openChapterListDialog,
                onClickPageLayout = { vm.setDoublePages(!state.doublePages) },
                onClickShiftPage = activity::shiftDoublePages,
                onCropReOcr = { startOcrRegionSelection() }.takeIf { vm.isOcrAllowedForCurrentManga() },
                ocrEnabled = ocrEnabled,
                ocrLoading = state.ocrScanProgress != null,
                ocrSource = state.ocrSource,
                mokuroAvailable = vm.isMokuroAvailable(),
                onExportMokuro = if (state.currentChapter != null) ::exportCurrentChapterMokuro else null,
                onToggleOcr = { toggleOcrFromReader() },
                onSelectOcrSource = { selectOcrSourceFromReader(it) },
                onSearchOcr = vm::openOcrSearchDialog,
            )
        }

        AnimatedVisibility(
            visible = state.menuVisible && state.ocrScanProgress != null,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 96.dp, end = 12.dp),
        ) {
            val safeProgress = state.ocrScanProgress
            if (safeProgress != null) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "OCR ${safeProgress.completedPages}/${safeProgress.totalPages}",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }

        ocrSelectionPanelState?.let { selectionState ->
            OcrSelectionPanel(
                state = selectionState,
                onDismiss = { dismissOcrSelectionPanel() },
                isScreenCoordinates = true,
            )
        }
        if (ocrRegionSelecting) {
            OcrRegionSelector(
                scanning = ocrRegionScanning,
                onCancel = { cancelOcrRegion() },
                onSelected = { rescanOcrRegion(it) },
            )
        }

        if (!state.menuVisible && showPageNumber && pages.isNotEmpty()) {
            ReaderPageIndicator(
                currentPage = state.currentPageText.ifEmpty { "${state.currentPage.coerceAtLeast(1)}" },
                totalPages = pages.size,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
                    .clickable(enabled = pages.size > 1) { showGoToPageDialog = true },
            )
        }

        when (val dialog = state.dialog) {
            is ReaderViewModel.Dialog.Loading -> {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = {},
                    confirmButton = {},
                    text = {
                        androidx.compose.foundation.layout.Row(
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator()
                            Text(tachiyomi.presentation.core.i18n.stringResource(tachiyomi.i18n.MR.strings.loading))
                        }
                    },
                )
            }
            is ReaderViewModel.Dialog.Settings -> {
                ReaderSettingsDialog(
                    onDismissRequest = vm::closeDialog,
                    onShowMenus = { vm.showMenus(true) },
                    onHideMenus = { vm.showMenus(false) },
                    screenModel = settingsScreenModel,
                )
            }
            is ReaderViewModel.Dialog.ReadingModeSelect -> {
                ReadingModeSelectDialog(
                    onDismissRequest = vm::closeDialog,
                    screenModel = settingsScreenModel,
                    onChange = {},
                )
            }
            is ReaderViewModel.Dialog.OrientationModeSelect -> {
                OrientationSelectDialog(
                    onDismissRequest = vm::closeDialog,
                    screenModel = settingsScreenModel,
                    onChange = {},
                )
            }
            is ReaderViewModel.Dialog.PageActions -> {
                ReaderPageActionsDialog(
                    onDismissRequest = vm::closeDialog,
                    onSetAsCover = vm::setAsCover,
                    onShare = vm::shareImage,
                    onSave = vm::saveImage,
                    onShareCombined = vm::shareImages,
                    onSaveCombined = { vm.saveImages() },
                    hasExtraPage = dialog.extraPage != null,
                    onCropReOcr = { startOcrRegionSelection() }.takeIf { vm.isOcrAllowedForCurrentManga() },
                )
            }
            is ReaderViewModel.Dialog.OcrSearch -> {
                OcrSearchDialog(
                    onDismissRequest = vm::closeDialog,
                    totalPages = pages.size,
                    loadPages = vm::loadCurrentChapterOcrSearchPages,
                    onSelectPage = { pageIndex ->
                        vm.closeDialog()
                        vm.showMenus(false)
                        activity.moveToPageIndex(pageIndex)
                    },
                )
            }
            is ReaderViewModel.Dialog.ChapterList -> {
                var chapters by remember {
                    mutableStateOf(vm.getChapters().toImmutableList())
                }
                ChapterListDialog(
                    onDismissRequest = vm::closeDialog,
                    screenModel = settingsScreenModel,
                    chapters = chapters,
                    onClickChapter = {
                        vm.loadNewChapterFromDialog(it)
                        vm.closeDialog()
                    },
                    onBookmark = { chapter ->
                        vm.toggleBookmark(chapter.id, !chapter.bookmark)
                        chapters = chapters.map {
                            if (it.chapter.id == chapter.id) {
                                it.copy(chapter = chapter.copy(bookmark = !chapter.bookmark))
                            } else {
                                it
                            }
                        }.toImmutableList()
                    },
                    dateRelativeTime = state.dateRelativeTime,
                    onDownloadAction = { chapter, action -> vm.handleDownloadAction(chapter, action) },
                )
            }
            else -> Unit
        }

        if (vm.showMangaStats && state.manga != null) {
            MangaStatsSheet(
                context = context,
                mangaId = state.manga!!.id,
                sessionCharacters = vm.mangaStatsSessionCharacters,
                sessionTimeMs = vm.mangaStatsSessionTimeMs,
                estimate = vm.mangaStatsEstimate,
                isTracking = vm.mangaStatsTracking,
                onToggleTracking = vm::toggleMangaStatsTracking,
                onDismiss = vm::closeMangaStatsSheet,
            )
        }

        BackHandler(enabled = ocrRegionSelecting) { cancelOcrRegion() }
        BackHandler(enabled = ocrSelectionPanelState != null) { dismissOcrSelectionPanel() }
        BackHandler(enabled = ocrPopupVisible) {
            ocrPopupVisible = false
            clearActiveOcrBlock()
            requestFrame()
        }

        val popupState = ocrPopupState
        if (popupState != null || ocrPopupVisible) {
            val defaultProfile = chimahon.anki.AnkiProfile.EMPTY
            OcrLookupPopup(
                visible = ocrPopupVisible,
                lookupString = if (ocrPopupVisible && popupState != null) popupState.lookupString else "",
                fullText = popupState?.fullText ?: "",
                charOffset = popupState?.charOffset ?: 0,
                onDismiss = {
                    ocrPopupVisible = false
                    clearActiveOcrBlock()
                    requestFrame()
                },
                repository = popupState?.repository ?: dictionaryRepository,
                anchorX = popupState?.anchorX ?: 0f,
                anchorY = popupState?.anchorY ?: 0f,
                anchorWidth = popupState?.anchorWidth ?: 0f,
                anchorHeight = popupState?.anchorHeight ?: 0f,
                isVertical = popupState?.isVertical ?: false,
                mediaInfo = popupState?.mediaInfo,
                onRequestScreenshot = {
                    val bitmap = vm.getCurrentPageBitmap(ocrPopupState?.sourcePage)
                    val profile = popupState?.activeProfile ?: defaultProfile
                    if (bitmap != null && profile.ankiCropMode == "full") {
                        val preset = CropPresets.aspectByKey(profile.ankiCropPreset)
                        if (preset != null) {
                            cropAroundAnchor(
                                bitmap = bitmap,
                                anchorX = popupState?.anchorX ?: 0f,
                                anchorY = popupState?.anchorY ?: 0f,
                                anchorWidth = popupState?.anchorWidth ?: 0f,
                                anchorHeight = popupState?.anchorHeight ?: 0f,
                                aspectX = preset.x,
                                aspectY = preset.y,
                            )
                        } else {
                            bitmap
                        }
                    } else {
                        bitmap
                    }
                },
                onRequestCover = {
                    withContext(Dispatchers.IO) {
                        val m = vm.state.value.manga ?: return@withContext null
                        val coverCache = Injekt.get<CoverCache>()
                        val customFile = coverCache.getCustomCoverFile(m.id).takeIf { it.isFile }
                        val cacheFile = customFile
                            ?: coverCache.getCoverFile(m.thumbnailUrl)?.takeIf { it.isFile }
                        cacheFile?.let { runCatching { it.readBytes() }.getOrNull() }
                            ?: m.thumbnailUrl?.removePrefix("file://")?.let { path ->
                                File(path).takeIf { it.isFile }?.let { f -> runCatching { f.readBytes() }.getOrNull() }
                            }
                    }
                },
                onCropTriggered = null,
                initialLookupDeferred = if (ocrPopupVisible) popupState?.deferredLookup else null,
                usePopup = false,
                desktopController = ocrPopupDesktopController,
                onNativeNavigateReady = { ocrNativeNavigate = it },
                activeProfile = popupState?.activeProfile ?: defaultProfile,
                onTermMatched = { charCount, _ ->
                    val viewer = vm.state.value.viewer
                    val anchorRect: android.graphics.RectF? = when (viewer) {
                        is WebtoonViewer -> viewer.refineActiveOcrBlock(charCount)
                        is PagerViewer -> {
                            var rect: android.graphics.RectF? = null
                            for (i in 0 until viewer.pager.childCount) {
                                val h = viewer.pager.getChildAt(i) as? PagerPageHolder
                                if (h?.hasActiveOcrBlock == true) {
                                    rect = h.refineActiveOcrBlock(charCount)
                                    break
                                }
                            }
                            rect
                        }
                        else -> null
                    }
                    requestFrame()
                    if (anchorRect != null) {
                        ocrPopupState = ocrPopupState?.copy(
                            anchorX = anchorRect.left,
                            anchorY = anchorRect.top,
                            anchorWidth = anchorRect.width(),
                            anchorHeight = anchorRect.height(),
                        )
                    }
                },
                titleId = vm.state.value.manga?.id?.toString(),
            )
        }

        // Subtle 2dp bottom-edge reading progress hairline when menu is hidden.
        if (!state.menuVisible && pages.size > 1 && state.currentPage > 0) {
            val fraction = (state.currentPage.toFloat() / pages.size.toFloat()).coerceIn(0f, 1f)
            val isRtl = currentViewer is eu.kanade.tachiyomi.ui.reader.viewer.pager.R2LPagerViewer
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(Color.White.copy(alpha = 0.08f)),
            ) {
                Box(
                    modifier = Modifier
                        .align(if (isRtl) Alignment.CenterEnd else Alignment.CenterStart)
                        .fillMaxWidth(fraction)
                        .height(2.dp)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
                )
            }
        }

        if (showGoToPageDialog) {
            DesktopGoToPageDialog(
                currentPage = state.currentPage.coerceAtLeast(1),
                totalPages = pages.size.coerceAtLeast(1),
                onDismiss = { showGoToPageDialog = false },
                onJump = { targetPage ->
                    showGoToPageDialog = false
                    activity.moveToPageIndex((targetPage - 1).coerceIn(0, (pages.size - 1).coerceAtLeast(0)))
                },
            )
        }

        if (showShortcutsHelp) {
            DesktopShortcutsHelpDialog(
                onDismiss = { showShortcutsHelp = false },
            )
        }
    }
}

@Composable
private fun DesktopGoToPageDialog(
    currentPage: Int,
    totalPages: Int,
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit,
) {
    var input by remember { mutableStateOf(currentPage.toString()) }
    val focusRequester = remember { FocusRequester() }
    val parsed = input.trim().toIntOrNull()
    val valid = parsed != null && parsed in 1..totalPages

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to page") },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { text -> input = text.filter { it.isDigit() } },
                label = { Text("Page (1–$totalPages)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(
                    onGo = { parsed?.takeIf { valid }?.let(onJump) },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
            )
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { parsed?.takeIf { valid }?.let(onJump) },
            ) {
                Text("Jump")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun DesktopShortcutsHelpDialog(
    onDismiss: () -> Unit,
) {
    val sections = remember {
        listOf(
            "Navigation" to listOf(
                "← / → / J / K / Space" to "Turn pages",
                "[ / ]  or  Mouse 4 / 5" to "Previous / Next page",
                "N / P" to "Next / Previous chapter",
                "Home / End" to "First / Last page",
                "G  or  Click page pill" to "Go to page…",
                "B" to "Toggle chapter bookmark",
                "Ctrl + C" to "Copy current page image",
                "M  or  Right-Click" to "Toggle reader menu",
                "F / F11" to "Toggle fullscreen",
                "Alt + ←  or  Mouse 4" to "Navigate back (outside reader)",
            ),
            "View & Zoom" to listOf(
                "Mouse Wheel" to "Smooth cursor zoom",
                "+ / - / 0" to "Zoom in / out / reset",
                "Middle-Click" to "Reset zoom (or toggle double-page)",
                "Z" to "Toggle hover-pan zoom",
                "D" to "Toggle double-page spread",
                "S" to "Shift double-page offset",
                "C" to "Toggle auto crop borders",
                "U" to "Toggle GPU 2x upscaler",
                "V" to "Cycle 3D atmosphere background",
            ),
            "OCR & Anki Mining" to listOf(
                "Shift + Hover" to "Instant dictionary lookup",
                "O" to "Toggle OCR overlay",
                "T" to "Toggle OCR box outlines",
                "R" to "Region crop re-OCR",
                "/  or  Ctrl+F" to "Search chapter OCR text",
                "A / Enter (in popup)" to "Mine current entry to Anki",
                "W (in popup)" to "Play / replay word audio",
                "E (in popup)" to "Open existing note in Anki",
                "↑ / ↓ (in popup)" to "Next / previous dictionary entry",
                "Esc" to "Dismiss popup / dialog",
                "? / H" to "Show / hide this shortcuts sheet",
            ),
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Desktop Shortcuts") },
        text = {
            Column(
                modifier = Modifier
                    .widthIn(min = 380.dp, max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                sections.forEachIndexed { idx, (header, items) ->
                    if (idx > 0) HorizontalDivider()
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = header,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        items.forEach { (keys, desc) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                ) {
                                    Text(
                                        text = keys,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}

private data class DesktopOcrPopupState(
    val lookupString: String,
    val fullText: String,
    val charOffset: Int,
    val repository: chimahon.DictionaryRepository,
    val anchorX: Float,
    val anchorY: Float,
    val anchorWidth: Float = 0f,
    val anchorHeight: Float = 0f,
    val isVertical: Boolean,
    val activeProfile: chimahon.anki.AnkiProfile,
    val mediaInfo: chimahon.MediaInfo? = null,
    val sourcePage: ReaderPage? = null,
    val deferredLookup: kotlinx.coroutines.Deferred<chimahon.DictionaryRepository.LookupResult2>? = null,
)

/**
 * Voyager wrapper so the reader lives on the app's navigation stack like the
 * Android `ReaderActivity` does in the activity task: pushed on top of the
 * current screen (Manga/History/Browse/...) and popped on exit, returning to
 * exactly that screen. As the root screen (verification `reader:` route)
 * there is nothing to pop to, so exit falls back to [onExitAtRoot].
 */
class DesktopReaderVoyagerScreen(
    val mangaId: Long,
    val chapterId: Long,
    private val onToggleFullscreen: () -> Unit = {},
    private val onExitAtRoot: () -> Unit = {},
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        DesktopReaderScreen(
            mangaId = mangaId,
            chapterId = chapterId,
            onBack = {
                if (navigator.canPop) navigator.pop() else onExitAtRoot()
            },
            onToggleFullscreen = onToggleFullscreen,
        )
    }
}

/**
 * Android view hierarchy host: measures/lays out on demand and renders the
 * real pager/webtoon views into a Skia raster image that Compose draws on its
 * own Skia canvas (no Swing/AWT compositing or pixel readback).
 */
private class ReaderHost(
    private val root: ViewGroup,
    private val getViewer: () -> Viewer?,
    private val activity: ReaderActivity,
    private val getVm: () -> ReaderViewModel,
) {

    val viewHost = DesktopViewHost(root)

    fun markLayout() = viewHost.markLayout()

    fun layout(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val syncResources: (android.content.res.Resources) -> Unit = { resources ->
            val metrics = resources.displayMetrics
            metrics.widthPixels = w
            metrics.heightPixels = h
            resources.configuration.apply {
                orientation = if (w > h) {
                    android.content.res.Configuration.ORIENTATION_LANDSCAPE
                } else {
                    android.content.res.Configuration.ORIENTATION_PORTRAIT
                }
                screenWidthDp = (w / metrics.density).toInt()
                screenHeightDp = (h / metrics.density).toInt()
                smallestScreenWidthDp = minOf(screenWidthDp, screenHeightDp)
            }
        }
        root.context?.resources?.let(syncResources)
        syncResources(android.content.res.Resources.getSystem())
        viewHost.layout(w, h)
    }

    fun relayout() = viewHost.relayout()

    fun render(skiaCanvas: org.jetbrains.skia.Canvas, w: Int, h: Int) = viewHost.render(skiaCanvas, w, h)

    fun findActiveOcrImageView(): eu.kanade.tachiyomi.ui.reader.viewer.OcrSubsamplingImageView? {
        val v = getViewer()?.getView() ?: return null
        return activeOcrImageView(v.width / 2f, v.height / 2f)
    }

    private fun activeOcrImageView(x: Float? = null, y: Float? = null): eu.kanade.tachiyomi.ui.reader.viewer.OcrSubsamplingImageView? {
        val viewer = getViewer() ?: return null
        var fallback: eu.kanade.tachiyomi.ui.reader.viewer.OcrSubsamplingImageView? = null
        val loc = IntArray(2)
        fun findRecursive(v: View): eu.kanade.tachiyomi.ui.reader.viewer.OcrSubsamplingImageView? {
            if (v.visibility != View.VISIBLE) return null
            if (v is eu.kanade.tachiyomi.ui.reader.viewer.OcrSubsamplingImageView && v.width > 0 && v.height > 0) {
                if (x == null || y == null) return v
                v.getLocationInWindow(loc)
                if (x >= loc[0] && x <= loc[0] + v.width && y >= loc[1] && y <= loc[1] + v.height) {
                    return v
                }
                if (fallback == null) fallback = v
            }
            if (v is ViewGroup) {
                for (i in v.childCount - 1 downTo 0) {
                    findRecursive(v.getChildAt(i))?.let { return it }
                }
            }
            return null
        }
        return findRecursive(viewer.getView()) ?: fallback
    }

    fun stopCursorPan() {
        findActiveOcrImageView()?.stopCursorPan()
    }

    fun resetZoom(): Boolean = findActiveOcrImageView()?.resetZoomSmooth() == true

    fun zoomByStep(steps: Float): Boolean = findActiveOcrImageView()?.zoomByStep(steps) == true

    fun hoverAt(x: Float, y: Float, isShiftPressed: Boolean, cursorPanMode: Boolean, eventTime: Long): Boolean {
        val viewer = getViewer() ?: return false
        val meta = if (isShiftPressed) android.view.KeyEvent.META_SHIFT_ON else 0
        val ev = android.view.MotionEvent.obtain(eventTime, eventTime, android.view.MotionEvent.ACTION_HOVER_MOVE, x, y, meta)
        // handleCursorPanHover schedules Choreographer (which wakes requestFrame) and
        // handleShiftHover invalidates when a block activates; don't force idle redraws.
        return viewer.handleGenericMotionEvent(ev)
    }

    fun wheelAt(delta: Float, x: Float, y: Float, isCtrlPressed: Boolean, eventTime: Long) {
        val viewer = getViewer()
        val vScroll = -delta
        if (viewer != null && vScroll != 0f) {
            val meta = if (isCtrlPressed) android.view.KeyEvent.META_CTRL_ON else 0
            val ev = android.view.MotionEvent.obtain(eventTime, eventTime, android.view.MotionEvent.ACTION_SCROLL, x, y, meta).apply {
                setAxisScroll(vScroll, 0f)
            }
            if (viewer.handleGenericMotionEvent(ev)) return
        }
        wheel(delta)
    }

    fun wheel(delta: Float) {
        val rotation = if (delta > 0f) 1 else if (delta < 0f) -1 else 0
        if (rotation == 0) return
        val viewer = getViewer()
        if (viewer is WebtoonViewer) {
            val step = (delta * 160f).toInt().let { if (it == 0) rotation * 160 else it }
            viewer.recycler.smoothScrollBy(0, step)
        } else if (viewer is PagerViewer) {
            if (rotation > 0) viewer.moveToNext() else viewer.moveToPrevious()
        } else {
            val vm = getVm()
            val total = vm.state.value.totalPages
            if (total > 0) {
                val currentIndex = (vm.state.value.currentPage - 1).coerceIn(0, total - 1)
                activity.moveToPageIndex((currentIndex + rotation).coerceIn(0, total - 1))
            }
        }
    }

    fun key(key: Key): Boolean {
        val androidCode = androidKeyCode(key)
        val viewer = getViewer()
        if (viewer != null && androidCode != 0) {
            var metaState = 0
            if (desktop.input.DesktopKeyRouting.isShiftDown) metaState = metaState or android.view.KeyEvent.META_SHIFT_ON
            if (desktop.input.DesktopKeyRouting.isCtrlDown) metaState = metaState or android.view.KeyEvent.META_CTRL_ON
            // Real viewers act on ACTION_DOWN (Space/J/K) or ACTION_UP (arrows/PageUp/Down);
            // dispatch Down+Up with live modifier state like the Android key pipeline does.
            val downHandled = viewer.handleKeyEvent(
                android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, androidCode, metaState),
            )
            val upHandled = viewer.handleKeyEvent(
                android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, androidCode, metaState),
            )
            if (downHandled || upHandled) return true
        }
        val vm = getVm()
        val total = vm.state.value.totalPages
        if (total <= 0) return false
        val currentIndex = (vm.state.value.currentPage - 1).coerceIn(0, total - 1)
        when (key) {
            Key.DirectionRight, Key.DirectionDown, Key.PageDown, Key.Spacebar ->
                if (currentIndex < total - 1) activity.moveToPageIndex(currentIndex + 1)
            Key.DirectionLeft, Key.DirectionUp, Key.PageUp ->
                if (currentIndex > 0) activity.moveToPageIndex(currentIndex - 1)
            Key.MoveHome -> activity.moveToPageIndex(0)
            Key.MoveEnd -> activity.moveToPageIndex(total - 1)
            Key.Escape -> activity.toggleMenu()
            else -> return false
        }
        relayout()
        return true
    }

    private fun androidKeyCode(key: Key): Int = when (key) {
        Key.DirectionLeft -> android.view.KeyEvent.KEYCODE_DPAD_LEFT
        Key.DirectionRight -> android.view.KeyEvent.KEYCODE_DPAD_RIGHT
        Key.DirectionUp -> android.view.KeyEvent.KEYCODE_DPAD_UP
        Key.DirectionDown -> android.view.KeyEvent.KEYCODE_DPAD_DOWN
        Key.PageUp -> android.view.KeyEvent.KEYCODE_PAGE_UP
        Key.PageDown -> android.view.KeyEvent.KEYCODE_PAGE_DOWN
        Key.VolumeDown -> android.view.KeyEvent.KEYCODE_VOLUME_DOWN
        Key.VolumeUp -> android.view.KeyEvent.KEYCODE_VOLUME_UP
        Key.Spacebar -> android.view.KeyEvent.KEYCODE_SPACE
        Key.J -> android.view.KeyEvent.KEYCODE_J
        Key.K -> android.view.KeyEvent.KEYCODE_K
        Key.Escape -> android.view.KeyEvent.KEYCODE_ESCAPE
        Key.MoveHome -> android.view.KeyEvent.KEYCODE_MOVE_HOME
        Key.MoveEnd -> android.view.KeyEvent.KEYCODE_MOVE_END
        else -> 0
    }
}

private fun Uri.toFileOrNull(): File? =
    runCatching { getPath()?.takeIf { it.isNotBlank() }?.let(::File) }.getOrNull()

/** "Share page" on desktop opens the cached image with the OS default viewer. */
private fun openSharedImage(context: Context, file: File) {
    val opened = runCatching {
        if (Desktop.isDesktopSupported()) {
            val desktop = Desktop.getDesktop()
            if (desktop.isSupported(Desktop.Action.OPEN)) {
                desktop.open(file)
                true
            } else {
                false
            }
        } else {
            false
        }
    }.getOrDefault(false)
    if (!opened) {
        runCatching {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(file.absolutePath), null)
        }
        context.toast(file.absolutePath)
    }
}

/** "Copy image" on desktop puts the decoded image on the OS clipboard. */
private fun copyImageToClipboard(context: Context, file: File) {
    val image = runCatching { ImageIO.read(file) }.getOrNull() ?: runCatching {
        val bytes = file.readBytes()
        val skiaImage = org.jetbrains.skia.Image.makeFromEncoded(bytes)
        val png = skiaImage.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)?.bytes
        png?.let { ImageIO.read(ByteArrayInputStream(it)) }
    }.getOrNull()
    val copied = image != null && runCatching {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(ImageTransferable(image), null)
        true
    }.getOrDefault(false)
    if (!copied) {
        runCatching {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(file.absolutePath), null)
        }
        context.toast(file.absolutePath)
    }
}

private class ImageTransferable(private val image: java.awt.Image) : Transferable {
    override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(DataFlavor.imageFlavor)

    override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = DataFlavor.imageFlavor == flavor

    override fun getTransferData(flavor: DataFlavor): Any {
        if (!isDataFlavorSupported(flavor)) throw UnsupportedFlavorException(flavor)
        return image
    }
}
