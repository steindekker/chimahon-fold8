package desktop.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AttributeSet
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import chimahon.DictionaryRepository
import chimahon.novel.data.FontManager
import chimahon.player.DownloadedSubtitleLoader
import chimahon.player.DownloadedSubtitles
import desktop.input.DesktopReaderInput
import eu.kanade.domain.source.anime.interactor.GetAnimeIncognitoState
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SerializableHoster.Companion.toHosterList
import eu.kanade.tachiyomi.animesource.model.Track
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.ui.dictionary.DictionaryNativeWarmup
import eu.kanade.tachiyomi.ui.dictionary.DictionaryPreferences
import eu.kanade.tachiyomi.ui.dictionary.getDictionaryPaths
import eu.kanade.tachiyomi.ui.player.AniyomiMPVView
import eu.kanade.tachiyomi.ui.player.Panels
import eu.kanade.tachiyomi.ui.player.PlayerViewModel.SubtitleCue
import eu.kanade.tachiyomi.ui.player.controls.CARDS_MAX_WIDTH
import eu.kanade.tachiyomi.ui.player.controls.NativeSubtitleGeometry
import eu.kanade.tachiyomi.ui.player.controls.NativeSubtitleRectangle
import eu.kanade.tachiyomi.ui.player.controls.SubtitleLookupRequest
import eu.kanade.tachiyomi.ui.player.controls.components.panels.AudioDelayCardTitle
import eu.kanade.tachiyomi.ui.player.controls.components.panels.DelayCard
import eu.kanade.tachiyomi.ui.player.controls.components.panels.DelayType
import eu.kanade.tachiyomi.ui.player.controls.components.panels.FiltersCard
import eu.kanade.tachiyomi.ui.player.controls.components.panels.SubtitleDelayCard
import eu.kanade.tachiyomi.ui.player.controls.components.panels.SubtitleDelayType
import eu.kanade.tachiyomi.ui.player.controls.components.panels.SubtitleListPanel
import eu.kanade.tachiyomi.ui.player.controls.components.panels.SubtitleSettingsColorsCard
import eu.kanade.tachiyomi.ui.player.controls.components.panels.SubtitleSettingsTypographyCard
import eu.kanade.tachiyomi.ui.player.controls.components.panels.SubtitlesMiscellaneousCard
import eu.kanade.tachiyomi.ui.player.controls.mergedHighlightBounds
import eu.kanade.tachiyomi.ui.player.loader.EpisodeLoader
import eu.kanade.tachiyomi.ui.player.loader.HosterLoader
import eu.kanade.tachiyomi.ui.player.settings.AudioPreferences
import eu.kanade.tachiyomi.ui.player.settings.SubtitlePreferences
import eu.kanade.tachiyomi.ui.player.utils.JimakuApi
import eu.kanade.tachiyomi.ui.player.utils.JimakuEntry
import eu.kanade.tachiyomi.ui.player.utils.JimakuFile
import eu.kanade.tachiyomi.ui.player.utils.JimakuMediaGuess
import eu.kanade.tachiyomi.ui.player.utils.SubtitleListEmptyReason
import eu.kanade.tachiyomi.ui.player.utils.SubtitleListTiming
import eu.kanade.tachiyomi.ui.player.utils.SubtitleListTrack
import eu.kanade.tachiyomi.ui.player.utils.computeCueSeekTargetSeconds
import eu.kanade.tachiyomi.ui.player.utils.decodeSubtitleCues
import eu.kanade.tachiyomi.ui.player.utils.displayName
import eu.kanade.tachiyomi.ui.player.utils.findActiveSubtitleCueMatch
import eu.kanade.tachiyomi.ui.player.utils.guessJimakuMedia
import eu.kanade.tachiyomi.ui.player.utils.isImageSubtitleCodec
import eu.kanade.tachiyomi.ui.player.utils.matchedSubtitleFiles
import eu.kanade.tachiyomi.ui.player.utils.maxSubtitleCueDuration
import eu.kanade.tachiyomi.ui.player.utils.prepareSubtitleCues
import eu.kanade.tachiyomi.ui.player.utils.selectJimakuEntries
import eu.kanade.tachiyomi.ui.player.utils.subtitleRegexFilterOptions
import eu.kanade.tachiyomi.ui.reader.viewer.OcrLookupPopup
import eu.kanade.tachiyomi.ui.reader.viewer.extractOcrLookupString
import eu.kanade.tachiyomi.util.system.toast
import `is`.xyz.mpv.MPVLib
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import tachiyomi.domain.entries.anime.interactor.GetAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.episode.interactor.GetEpisode
import tachiyomi.domain.episode.interactor.GetEpisodesByAnimeId
import tachiyomi.domain.episode.interactor.UpdateEpisode
import tachiyomi.domain.episode.model.Episode
import tachiyomi.domain.episode.model.EpisodeUpdate
import tachiyomi.domain.history.interactor.UpsertAnimeHistory
import tachiyomi.domain.history.model.AnimeHistoryUpdate
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.awt.Canvas
import java.awt.Color as AwtColor
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.io.File
import java.util.Date
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.math.roundToLong

private class PlayerRuntimeRefs {
    @Volatile var latestExactTimePos: Double = 0.0
    var subtitleCuesJob: Job? = null
    var backdropCaptureJob: Job? = null
    var resumeAfterLookup: Boolean = false
    var usedInitialHostList: Boolean = false
    var swingHostWindow: java.awt.Window? = null
}

private val EMPTY_ATTRS = object : AttributeSet {}

private val PLAYBACK_SPEEDS = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0)

private data class MpvTrackItem(
    val id: Int,
    val type: String,
    val label: String,
    val selected: Boolean,
    val codec: String? = null,
    val lang: String? = null,
)

private data class LocalSubtitleFile(
    val path: String,
    val title: String,
)

private data class ResolvedPlayback(
    val url: String,
    val title: String,
    val subtitle: String = "",
    val headers: List<Pair<String, String>> = emptyList(),
    val externalAudio: List<Track> = emptyList(),
    val externalSubs: List<Track> = emptyList(),
    val resumeSeconds: Double = 0.0,
    val sourceLang: String = "",
    val localSubs: List<LocalSubtitleFile> = emptyList(),
)

private sealed interface JimakuUiState {
    data object Idle : JimakuUiState
    data object ApiKeyRequired : JimakuUiState
    data class Searching(val title: String) : JimakuUiState
    data class EntryResults(val title: String, val entries: List<JimakuEntry>) : JimakuUiState
    data class LoadingFiles(val entry: JimakuEntry) : JimakuUiState
    data class FileResults(val entry: JimakuEntry, val files: List<JimakuFile>) : JimakuUiState
    data class Downloading(val file: JimakuFile) : JimakuUiState
    data class Done(val message: String) : JimakuUiState
    data class Error(val message: String) : JimakuUiState
}

private data class PlayerSubtitleLookupUi(
    val lookupString: String,
    val fullText: String,
    val charOffset: Int,
    val anchorX: Float,
    val anchorY: Float,
    val anchorWidth: Float,
    val anchorHeight: Float,
    val cueStartSeconds: Double? = null,
    val cueEndSeconds: Double? = null,
    val nativeRectangles: List<NativeSubtitleRectangle> = emptyList(),
    val matchedCharCount: Int = 0,
    val matchOffset: Int = 0,
)

/**
 * Extracts the native window handle (HWND on Windows, X11 Window ID on Linux)
 * for a displayable heavyweight AWT [Canvas] using `java.desktop`'s peer API.
 */
object DesktopNativeWindow {
    fun getWindowHandle(component: java.awt.Component): Long {
        if (!component.isDisplayable) return 0L
        return runCatching {
            val accessorCls = Class.forName("sun.awt.AWTAccessor")
            val compAccessorCls = Class.forName("sun.awt.AWTAccessor\$ComponentAccessor")
            val compAccessor = accessorCls.getMethod("getComponentAccessor").invoke(null)
            val getPeer = compAccessorCls.getMethod("getPeer", java.awt.Component::class.java)
            getPeer.trySetAccessible()
            val peer = getPeer.invoke(compAccessor, component) ?: return 0L
            for (methodName in listOf("getHWnd", "getWindow")) {
                val method = runCatching { peer.javaClass.getMethod(methodName) }.getOrNull()
                if (method != null) {
                    method.trySetAccessible()
                    val value = method.invoke(peer)
                    if (value is Number) return value.toLong()
                }
            }
            0L
        }.onFailure { err ->
            System.err.println("[desktop-player] failed to acquire native window handle: $err")
        }.getOrDefault(0L)
    }
}

/**
 * Ensures `cacert.pem` and `subfont.ttf` extracted from the `aniyomi-mpv-lib` AAR
 * exist inside `context.filesDir` so `tls-verify=yes` and subtitle rendering work.
 */
fun ensureMpvAssets(context: Context): File {
    val configDir = File(context.filesDir, "mpv").apply { mkdirs() }
    val fontsDir = FontManager.getFontsDir(context).apply { mkdirs() }
    val candidateDirs = buildList {
        System.getProperty("chimahon.mpvAssetsDir")?.takeIf { it.isNotBlank() }?.let { add(File(it)) }
        System.getProperty("chimahon.resDir")?.takeIf { it.isNotBlank() }?.let { add(File(it, "mpv")) }
        add(File("build/mpv-assets"))
        add(File("apprun/build/mpv-assets"))
    }
    val assetSource = candidateDirs.firstOrNull { File(it, "cacert.pem").isFile }
    if (assetSource != null) {
        val caSrc = File(assetSource, "cacert.pem")
        val caDst = File(context.filesDir, "cacert.pem")
        if (caSrc.isFile && (!caDst.isFile || caDst.length() != caSrc.length())) {
            caSrc.copyTo(caDst, overwrite = true)
        }
        val fontSrc = File(assetSource, "subfont.ttf")
        val fontDst = File(fontsDir, "subfont.ttf")
        if (fontSrc.isFile && !fontDst.isFile) {
            fontSrc.copyTo(fontDst, overwrite = true)
        }
        val configFontDst = File(configDir, "subfont.ttf")
        if (fontSrc.isFile && !configFontDst.isFile) {
            fontSrc.copyTo(configFontDst, overwrite = true)
        }
    } else {
        System.err.println("[desktop-player] mpv assets dir not found (looked in ${candidateDirs.joinToString()})")
    }
    return configDir
}

/**
 * Heavyweight AWT [Canvas] forwarding its native window handle (`HWND` / X11 ID)
 * and size changes directly into [AniyomiMPVView]'s `SurfaceHolder`.
 */
private class MpvHostCanvas(
    private val mpvView: AniyomiMPVView,
    private val onReadyChanged: (Boolean) -> Unit,
    private val onClick: (Float, Float, Int, Int) -> Unit = { _, _, _, _ -> },
    private val onDoubleClick: () -> Unit = {},
) : Canvas() {
    init {
        background = AwtColor.BLACK
        isFocusable = true
        addComponentListener(
            object : ComponentAdapter() {
                override fun componentResized(e: ComponentEvent?) {
                    dispatchCurrentSize()
                }
            },
        )
        addMouseListener(
            object : MouseAdapter() {
                private var pressX = 0
                private var pressY = 0
                private var pressButton = 0

                override fun mousePressed(e: MouseEvent) {
                    pressX = e.x
                    pressY = e.y
                    pressButton = e.button
                }

                override fun mouseReleased(e: MouseEvent) {
                    if (e.button != MouseEvent.BUTTON1 || pressButton != MouseEvent.BUTTON1) return
                    val dx = e.x - pressX
                    val dy = e.y - pressY
                    if (dx * dx + dy * dy > 100) return // drag, not click
                    if (e.clickCount >= 2) {
                        onDoubleClick()
                    } else {
                        val tx = graphicsConfiguration?.defaultTransform
                        val scaleX = tx?.scaleX ?: 1.0
                        val scaleY = tx?.scaleY ?: 1.0
                        onClick(
                            (e.x * scaleX).toFloat(),
                            (e.y * scaleY).toFloat(),
                            (width * scaleX).toInt().coerceAtLeast(1),
                            (height * scaleY).toInt().coerceAtLeast(1),
                        )
                    }
                }
            },
        )
    }

    override fun addNotify() {
        super.addNotify()
        val handle = DesktopNativeWindow.getWindowHandle(this)
        System.err.println("[desktop-player] canvas addNotify wid=$handle size=${width}x$height")
        if (handle != 0L) {
            mpvView.dispatchSurfaceCreated(handle)
            dispatchCurrentSize()
            onReadyChanged(true)
        }
    }

    override fun removeNotify() {
        System.err.println("[desktop-player] canvas removeNotify")
        onReadyChanged(false)
        mpvView.dispatchSurfaceDestroyed()
        super.removeNotify()
    }

    private fun dispatchCurrentSize() {
        if (!isDisplayable) return
        val tx = graphicsConfiguration?.defaultTransform
        val scaleX = tx?.scaleX ?: 1.0
        val scaleY = tx?.scaleY ?: 1.0
        val pxW = (width * scaleX).toInt().coerceAtLeast(1)
        val pxH = (height * scaleY).toInt().coerceAtLeast(1)
        mpvView.dispatchSurfaceChanged(0, pxW, pxH)
    }
}

class DesktopPlayerVoyagerScreen(
    val animeId: Long? = null,
    val episodeId: Long? = null,
    val standaloneUrl: String? = null,
    val standaloneTitle: String? = null,
    val hostListJson: String? = null,
    val hostIndex: Int? = null,
    val vidIndex: Int? = null,
    private val onToggleFullscreen: () -> Unit = {},
    private val isFullscreenProvider: () -> Boolean = { false },
    private val onExitAtRoot: () -> Unit = {},
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        DesktopPlayerScreen(
            animeId = animeId,
            episodeId = episodeId,
            standaloneUrl = standaloneUrl,
            standaloneTitle = standaloneTitle,
            initialHostListJson = hostListJson,
            initialHostIndex = hostIndex,
            initialVidIndex = vidIndex,
            onToggleFullscreen = onToggleFullscreen,
            isFullscreen = isFullscreenProvider(),
            onBack = {
                if (navigator.canPop) navigator.pop() else onExitAtRoot()
            },
        )
    }
}

@Composable
fun DesktopPlayerScreen(
    animeId: Long?,
    episodeId: Long?,
    standaloneUrl: String?,
    standaloneTitle: String?,
    initialHostListJson: String? = null,
    initialHostIndex: Int? = null,
    initialVidIndex: Int? = null,
    onToggleFullscreen: () -> Unit = {},
    isFullscreen: Boolean = false,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val getAnime = remember { Injekt.get<GetAnime>() }
    val getEpisode = remember { Injekt.get<GetEpisode>() }
    val getEpisodesByAnimeId = remember { Injekt.get<GetEpisodesByAnimeId>() }
    val updateEpisode = remember { Injekt.get<UpdateEpisode>() }
    val upsertAnimeHistory = remember { Injekt.get<UpsertAnimeHistory>() }
    val getAnimeIncognitoState = remember { Injekt.get<GetAnimeIncognitoState>() }
    val sourceManager = remember { Injekt.get<AnimeSourceManager>() }
    val networkHelper = remember { Injekt.get<NetworkHelper>() }
    val streamProxy = remember { MpvStreamProxy(networkHelper.client) }
    val subtitlePreferences = remember { Injekt.get<SubtitlePreferences>() }
    val dictionaryPreferences = remember { Injekt.get<DictionaryPreferences>() }
    val dictionaryRepository = remember { Injekt.get<DictionaryRepository>() }
    val jimakuApi = remember { JimakuApi() }
    val downloadedSubtitleLoader = remember { DownloadedSubtitleLoader() }

    var activeEpisodeId by remember { mutableStateOf(episodeId) }
    var anime by remember { mutableStateOf<Anime?>(null) }
    var episodeList by remember { mutableStateOf<List<Episode>>(emptyList()) }
    var currentEpisode by remember { mutableStateOf<Episode?>(null) }

    var loadingMessage by remember { mutableStateOf<String?>("Loading video...") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var displayTitle by remember { mutableStateOf(standaloneTitle ?: "Video Player") }
    var displaySubtitle by remember { mutableStateOf("") }

    var isPaused by remember { mutableStateOf(false) }
    var timePos by remember { mutableDoubleStateOf(0.0) }
    var duration by remember { mutableDoubleStateOf(0.0) }
    var volume by remember { mutableIntStateOf(100) }
    var isMuted by remember { mutableStateOf(false) }
    var speed by remember { mutableDoubleStateOf(1.0) }
    var isSeekingSlider by remember { mutableStateOf(false) }
    var sliderPos by remember { mutableDoubleStateOf(0.0) }
    var tracks by remember { mutableStateOf<List<MpvTrackItem>>(emptyList()) }
    var activeAid by remember { mutableIntStateOf(-1) }
    var activeSid by remember { mutableIntStateOf(-1) }
    var activeSecondarySid by remember { mutableIntStateOf(-1) }

    var activePanel by remember { mutableStateOf(Panels.None) }
    var subtitleListTrack by remember { mutableStateOf(SubtitleListTrack.Primary) }
    var subtitleCues by remember { mutableStateOf<ImmutableList<SubtitleCue>>(persistentListOf()) }
    var activeSubtitleCueIndices by remember { mutableStateOf<ImmutableSet<Int>>(persistentSetOf()) }
    var activeSubtitleCueIndex by remember { mutableStateOf<Int?>(null) }
    var nearestSubtitleCueIndex by remember { mutableStateOf<Int?>(null) }
    var subtitleListEmptyReason by remember { mutableStateOf(SubtitleListEmptyReason.WaitingForCues) }
    var subtitleListTiming by remember { mutableStateOf(SubtitleListTiming()) }
    var maxSubtitleCueDurationSeconds by remember { mutableDoubleStateOf(0.0) }
    val runtimeRefs = remember { PlayerRuntimeRefs() }
    val subtitleJson = remember { Json { ignoreUnknownKeys = true } }

    var speedMenuOpen by remember { mutableStateOf(false) }
    var osdMessage by remember { mutableStateOf<String?>(null) }
    var osdTick by remember { mutableIntStateOf(0) }
    fun showOsd(msg: String) {
        osdMessage = msg
        osdTick++
    }
    LaunchedEffect(osdTick) {
        if (osdMessage != null) {
            kotlinx.coroutines.delay(1400L)
            osdMessage = null
        }
    }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var showEpisodesDialog by remember { mutableStateOf(false) }
    var jimakuDialogOpen by remember { mutableStateOf(false) }
    var jimakuState by remember { mutableStateOf<JimakuUiState>(JimakuUiState.Idle) }
    var jimakuApiKeyInput by remember { mutableStateOf("") }
    var jimakuTitleInput by remember { mutableStateOf("") }
    var jimakuEditingApiKey by remember { mutableStateOf(false) }
    var lookupRequest by remember { mutableStateOf<PlayerSubtitleLookupUi?>(null) }
    var frozenFrameBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var frozenGeometries by remember { mutableStateOf<List<Pair<String, NativeSubtitleGeometry>>>(emptyList()) }

    var useGlRender by remember { mutableStateOf(MpvRenderBridge.isAvailable) }
    var mpvInitialized by remember { mutableStateOf(false) }
    var canvasReady by remember { mutableStateOf(false) }
    val glSurfaceController = remember {
        MpvGlSurfaceController(
            onReadyChanged = { ready -> canvasReady = ready },
            onInitFailed = { reason ->
                System.err.println("[desktop-player] GL render unavailable ($reason); falling back to SwingPanel embed")
                if (mpvInitialized) {
                    runCatching { MPVLib.setPropertyString("vo", "gpu") }
                }
                useGlRender = false
            },
        )
    }
    var pendingPlayback by remember { mutableStateOf<ResolvedPlayback?>(null) }
    var currentPlayback by remember { mutableStateOf<ResolvedPlayback?>(null) }
    var currentSourceLang by remember { mutableStateOf("") }
    var videoOrigin by remember { mutableStateOf(Offset.Zero) }
    var videoSize by remember { mutableStateOf(IntSize.Zero) }
    var rootWindowSize by remember { mutableStateOf(IntSize.Zero) }

    val mpvView = remember { AniyomiMPVView(context, EMPTY_ATTRS) }

    /**
     * Mirrors Aniyomi PlayerViewModel.saveWatchingProgress()/saveEpisodeHistory():
     * saves the episode's last position/seen flag and an anime history row
     * (unless incognito). Runs synchronously on the IO dispatcher under
     * NonCancellable because it is also called from composition disposal
     * (back, next/previous episode, window close), where the composition's
     * rememberCoroutineScope is already cancelled.
     */
    fun persistProgress(blocking: Boolean = false) {
        val ep = currentEpisode ?: return
        val dur = duration.roundToLong().coerceAtLeast(0L)
        val pos = runtimeRefs.latestExactTimePos.roundToLong().coerceAtLeast(timePos.roundToLong()).coerceAtLeast(0L)
        if (dur <= 0L && pos <= 0L) return
        val seen = ep.seen || (dur > 0L && pos.toDouble() / dur.toDouble() >= 0.85)
        val progress = EpisodeUpdate(
            id = ep.id,
            lastSecondSeen = if (seen && dur > 0L && pos >= dur - 2L) 0L else pos,
            totalSeconds = if (dur > 0L) dur else ep.totalSeconds,
            seen = seen,
        )
        val source = anime?.source
        val saveBlock: suspend () -> Unit = {
            runCatching {
                val incognito = runCatching { getAnimeIncognitoState.await(source) }.getOrDefault(false)
                if (!incognito) {
                    updateEpisode.await(progress)
                    upsertAnimeHistory.await(AnimeHistoryUpdate(ep.id, Date(), 0))
                }
            }.onFailure { err ->
                System.err.println("[desktop-player] persistProgress failed: $err")
            }
        }
        if (blocking) {
            runBlocking { withContext(Dispatchers.IO + NonCancellable) { saveBlock() } }
        } else {
            scope.launch(Dispatchers.IO + NonCancellable) { saveBlock() }
        }
    }

    fun refreshTracks() {
        if (!mpvInitialized) return
        val count = MPVLib.getPropertyInt("track-list/count") ?: 0
        val list = ArrayList<MpvTrackItem>(count)
        for (i in 0 until count) {
            val type = MPVLib.getPropertyString("track-list/$i/type") ?: continue
            if (type != "audio" && type != "sub") continue
            val id = MPVLib.getPropertyInt("track-list/$i/id") ?: continue
            val title = MPVLib.getPropertyString("track-list/$i/title")?.takeIf { it.isNotBlank() }
            val lang = MPVLib.getPropertyString("track-list/$i/lang")?.takeIf { it.isNotBlank() }
            val codec = MPVLib.getPropertyString("track-list/$i/codec")?.takeIf { it.isNotBlank() }
            val selected = MPVLib.getPropertyBoolean("track-list/$i/selected") ?: false
            val label = when {
                title != null && lang != null -> "$title ($lang)"
                title != null -> title
                lang != null -> lang
                else -> "Track $id"
            }
            list.add(MpvTrackItem(id = id, type = type, label = label, selected = selected, codec = codec, lang = lang))
        }
        tracks = list
        activeAid = MPVLib.getPropertyString("aid")?.toIntOrNull() ?: -1
        activeSid = MPVLib.getPropertyString("sid")?.toIntOrNull() ?: -1
        activeSecondarySid = MPVLib.getPropertyString("secondary-sid")?.toIntOrNull() ?: -1
    }

    fun selectPreferredJapaneseSubtitle(): Boolean {
        if (!mpvInitialized) return false
        refreshTracks()
        val subs = tracks.filter { it.type == "sub" && !isImageSubtitleCodec(it.codec) }
        if (subs.isEmpty()) return false
        fun isJapanese(t: MpvTrackItem): Boolean {
            val l = t.lang?.trim()?.lowercase().orEmpty()
            val lbl = t.label.lowercase()
            return l in setOf("ja", "jpn", "jp") ||
                l.startsWith("ja-") || l.startsWith("ja_") ||
                lbl.contains("japanese") || lbl.contains("日本語") ||
                lbl.contains(".ja.") || lbl.contains("(ja)") || lbl.contains("(jpn)") ||
                lbl.contains("jpn")
        }
        fun isSrt(t: MpvTrackItem): Boolean {
            val c = t.codec?.trim()?.lowercase().orEmpty()
            val lbl = t.label.lowercase()
            return c == "subrip" || c == "srt" || lbl.contains("subrip") || lbl.contains("srt")
        }
        fun isAss(t: MpvTrackItem): Boolean {
            val c = t.codec?.trim()?.lowercase().orEmpty()
            val lbl = t.label.lowercase()
            return c == "ass" || c == "ssa" || lbl.contains("ass") || lbl.contains("ssa")
        }
        val jpSubs = subs.filter(::isJapanese)
        val best = jpSubs.firstOrNull(::isSrt)
            ?: jpSubs.firstOrNull(::isAss)
            ?: jpSubs.firstOrNull()
            ?: return false
        mpvView.sid = best.id
        activeSid = best.id
        refreshTracks()
        return true
    }

    fun currentSubtitleListTiming(track: SubtitleListTrack = subtitleListTrack): SubtitleListTiming {
        if (!mpvInitialized) return SubtitleListTiming()
        return if (track == SubtitleListTrack.Secondary) {
            val delay = runCatching { MPVLib.getPropertyDouble("secondary-sub-delay") }.getOrNull()
                ?.takeIf { it.isFinite() } ?: 0.0
            SubtitleListTiming(speed = 1.0, delaySeconds = delay)
        } else {
            val subSpeed = runCatching { MPVLib.getPropertyDouble("sub-speed") }.getOrNull()
                ?.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
            val delay = runCatching { MPVLib.getPropertyDouble("sub-delay") }.getOrNull()
                ?.takeIf { it.isFinite() } ?: 0.0
            SubtitleListTiming(speed = subSpeed, delaySeconds = delay)
        }
    }

    fun updateActiveSubtitleCue(posSeconds: Double = runtimeRefs.latestExactTimePos) {
        if (activePanel != Panels.SubtitleSideList || !mpvInitialized) return
        val track = subtitleListTrack
        val timing = currentSubtitleListTiming(track)
        subtitleListTiming = timing
        val subStart = if (track == SubtitleListTrack.Secondary) {
            runCatching { MPVLib.getPropertyDouble("secondary-sub-start") }.getOrNull()
        } else {
            runCatching { MPVLib.getPropertyDouble("sub-start") }.getOrNull()
        }
        val match = findActiveSubtitleCueMatch(
            cues = subtitleCues,
            maxCueDuration = maxSubtitleCueDurationSeconds,
            subStart = subStart,
            playbackPosSeconds = posSeconds,
            timing = timing,
        )
        val activeSet = match.activeIndices.toImmutableSet()
        if (activeSubtitleCueIndices != activeSet) activeSubtitleCueIndices = activeSet
        if (activeSubtitleCueIndex != match.anchorCueIndex) activeSubtitleCueIndex = match.anchorCueIndex
        if (nearestSubtitleCueIndex != match.nearestCueIndex) nearestSubtitleCueIndex = match.nearestCueIndex
    }

    fun refreshSubtitleCues() {
        if (!mpvInitialized || activePanel != Panels.SubtitleSideList) return
        if (activeSecondarySid == -1 && subtitleListTrack == SubtitleListTrack.Secondary) {
            subtitleListTrack = SubtitleListTrack.Primary
        }
        val track = subtitleListTrack
        val sid = if (track == SubtitleListTrack.Secondary) activeSecondarySid else activeSid
        if (sid == -1) {
            runtimeRefs.subtitleCuesJob?.cancel()
            subtitleCues = persistentListOf()
            activeSubtitleCueIndices = persistentSetOf()
            activeSubtitleCueIndex = null
            nearestSubtitleCueIndex = null
            subtitleListEmptyReason = SubtitleListEmptyReason.NoTrackSelected
            subtitleListTiming = currentSubtitleListTiming(track)
            return
        }
        val trackMeta = tracks.firstOrNull { it.type == "sub" && it.id == sid }
        subtitleListEmptyReason = if (isImageSubtitleCodec(trackMeta?.codec)) {
            SubtitleListEmptyReason.ImageBasedTrack
        } else {
            SubtitleListEmptyReason.WaitingForCues
        }
        val options = subtitlePreferences.subtitleRegexFilterOptions()
        runtimeRefs.subtitleCuesJob?.cancel()
        runtimeRefs.subtitleCuesJob = scope.launch(Dispatchers.Default) {
            val rawJson = if (track == SubtitleListTrack.Primary) {
                runCatching { MPVLib.getPropertyString("sub-lines") }.getOrNull()
            } else {
                runCatching { MPVLib.getPropertyString("secondary-sub-lines") }.getOrNull()
            }
            val rawCues = decodeSubtitleCues(rawJson, subtitleJson)
            val prepared = prepareSubtitleCues(rawCues, options)
            val maxDur = maxSubtitleCueDuration(prepared)
            val immutable = prepared.toImmutableList()
            withContext(Dispatchers.Main) {
                if (activePanel != Panels.SubtitleSideList || subtitleListTrack != track) return@withContext
                maxSubtitleCueDurationSeconds = maxDur
                subtitleCues = immutable
                updateActiveSubtitleCue()
            }
        }
    }

    fun selectSubtitleCue(cueIndex: Int) {
        val cue = subtitleCues.firstOrNull { it.index == cueIndex } ?: return
        val target = computeCueSeekTargetSeconds(cue, currentSubtitleListTiming(), duration)
        if (mpvInitialized && target.isFinite()) {
            timePos = target
            runtimeRefs.latestExactTimePos = target
            MPVLib.command(arrayOf("seek", target.toString(), "absolute+exact"))
        }
    }

    fun exitPlayer() {
        persistProgress()
        onBack()
    }

    fun seekBy(deltaSeconds: Double) {
        if (!mpvInitialized) return
        MPVLib.command(arrayOf("seek", deltaSeconds.toString(), "relative"))
    }

    fun adjustSpeed(delta: Double) {
        if (!mpvInitialized) return
        val next = (kotlin.math.round((speed + delta) * 100.0) / 100.0).coerceIn(0.25, 4.0)
        speed = next
        MPVLib.setPropertyDouble("speed", next)
        showOsd("Speed: ${trimSpeed(next)}x")
    }

    fun resetSpeed() {
        if (!mpvInitialized) return
        speed = 1.0
        MPVLib.setPropertyDouble("speed", 1.0)
        showOsd("Speed: 1x")
    }

    fun adjustSubDelay(deltaSec: Double) {
        if (!mpvInitialized) return
        val cur = MPVLib.getPropertyDouble("sub-delay") ?: 0.0
        val next = kotlin.math.round((cur + deltaSec) * 100.0) / 100.0
        MPVLib.setPropertyDouble("sub-delay", next)
        showOsd("Sub delay: %+.2fs".format(java.util.Locale.ROOT, next))
    }

    fun cycleSubtitleTrack(forward: Boolean) {
        if (!mpvInitialized) return
        val subIds = listOf(-1) + tracks.filter { it.type == "sub" }.map { it.id }
        if (subIds.size <= 1) return
        val idx = subIds.indexOf(activeSid).coerceAtLeast(0)
        val nextId = subIds[(idx + (if (forward) 1 else -1) + subIds.size) % subIds.size]
        mpvView.sid = nextId
        activeSid = nextId
        refreshTracks()
        val label = tracks.firstOrNull { it.type == "sub" && it.id == nextId }?.label ?: "Off"
        showOsd("Subtitles: $label")
    }

    fun adjustVolume(delta: Int) {
        if (!mpvInitialized) return
        val next = (volume + delta).coerceIn(0, 150)
        volume = next
        isMuted = false
        MPVLib.setPropertyBoolean("mute", false)
        MPVLib.setPropertyInt("volume", next)
        showOsd("Volume: $next%")
    }

    fun toggleMute() {
        if (!mpvInitialized) return
        val next = !isMuted
        isMuted = next
        MPVLib.setPropertyBoolean("mute", next)
        showOsd(if (next) "Muted" else "Volume: $volume%")
    }

    fun togglePause() {
        if (!mpvInitialized) return
        if (lookupRequest != null) {
            runtimeRefs.backdropCaptureJob?.cancel()
            runtimeRefs.backdropCaptureJob = null
            lookupRequest = null
            frozenFrameBitmap = null
            frozenGeometries = emptyList()
            runtimeRefs.resumeAfterLookup = false
            MPVLib.setPropertyBoolean("pause", false)
            return
        }
        val currentPaused = MPVLib.getPropertyBoolean("pause") ?: isPaused
        val next = !currentPaused
        isPaused = next
        MPVLib.setPropertyBoolean("pause", next)
        if (next) persistProgress()
    }

    fun pickExternalSubtitle() {
        if (!mpvInitialized) return
        kotlin.concurrent.thread(isDaemon = true, name = "desktop-sub-picker") {
            val picked = desktop.util.NativeFileDialogs.pickFile(
                title = "Load external subtitle",
                extensions = listOf("ass", "ssa", "srt", "vtt", "sub"),
            ) ?: return@thread
            SwingUtilities.invokeLater {
                MPVLib.command(arrayOf("sub-add", picked.absolutePath, "select"))
                context.toast("Loaded subtitle: ${picked.name}")
            }
        }
    }

    fun savedJimakuSubtitles(episodeId: Long): List<File> =
        File(context.filesDir, "jimaku_subtitles/$episodeId").listFiles()
            ?.filter {
                it.isFile && it.length() > 0 &&
                    it.extension.lowercase() in setOf("srt", "ass", "ssa", "vtt", "sub")
            }
            ?.sortedBy { it.name }
            .orEmpty()

    /**
     * Subtitle files bundled with the episode's download (`_subs` folder via
     * DownloadedSubtitleLoader, matching Android's restoreDownloadedSubtitle)
     * plus previously downloaded Jimaku subtitles for this episode.
     */
    fun resolveLocalSubtitles(
        loadedAnime: Anime,
        loadedEp: Episode,
        loadedEpisodes: List<Episode>,
        source: AnimeSource,
    ): List<LocalSubtitleFile> {
        val result = ArrayList<LocalSubtitleFile>()
        val position = DownloadedSubtitles.positionsForEpisodes(loadedEpisodes)[loadedEp.id] ?: 0
        runCatching {
            downloadedSubtitleLoader.findForPosition(loadedAnime.title, source, position)
        }.getOrNull()?.let { file ->
            val path = file.filePath ?: file.uri.path
            if (!path.isNullOrBlank() && File(path).isFile) {
                result += LocalSubtitleFile(path, file.name ?: File(path).name)
            }
        }
        savedJimakuSubtitles(loadedEp.id).forEach { file ->
            result += LocalSubtitleFile(file.absolutePath, file.name)
        }
        return result
    }

    fun currentJimakuGuess(): JimakuMediaGuess {
        val overrideTitle = subtitlePreferences.jimakuTitleForAnime(anime?.id).get().trim()
        val candidates = listOfNotNull(
            anime?.title,
            displayTitle.takeIf { it.isNotBlank() && it != "Video Player" },
            displaySubtitle.takeIf { it.isNotBlank() },
            currentEpisode?.name,
            currentPlayback?.title?.takeIf { it.isNotBlank() },
            currentPlayback?.subtitle?.takeIf { it.isNotBlank() },
        )
        val parsedCandidates = candidates.mapNotNull(::guessJimakuMedia)
        val parsed = parsedCandidates.firstOrNull { it.season != null || it.episode != null }
            ?: parsedCandidates.firstOrNull()
        val title = overrideTitle
            .ifBlank { anime?.title.orEmpty() }
            .ifBlank { parsed?.title.orEmpty() }
            .ifBlank { displayTitle }
        val episode = currentEpisode?.episodeNumber
            ?.takeIf { it >= 0f }
            ?.toInt()
            ?: parsed?.episode
        return JimakuMediaGuess(title.trim(), episode, parsed?.season)
    }

    suspend fun loadJimakuFilesForGuess(
        apiKey: String,
        entry: JimakuEntry,
        guess: JimakuMediaGuess,
    ): List<JimakuFile> {
        return jimakuApi.getFiles(apiKey, entry.id, guess.episode)
            .matchedSubtitleFiles(guess, episodeFiltered = guess.episode != null)
            .ifEmpty {
                if (guess.episode == null) {
                    emptyList()
                } else {
                    jimakuApi.getFiles(apiKey, entry.id, null)
                        .matchedSubtitleFiles(guess, episodeFiltered = false)
                }
            }
            .distinctBy { it.url }
    }

    fun searchJimakuSubtitles() {
        val apiKey = subtitlePreferences.jimakuApiKey().get().trim()
        if (apiKey.isBlank()) {
            jimakuState = JimakuUiState.ApiKeyRequired
            return
        }
        val guess = currentJimakuGuess()
        if (guess.title.isBlank()) {
            jimakuState = JimakuUiState.Error("Set a Jimaku title before searching")
            return
        }
        jimakuState = JimakuUiState.Searching(guess.displayName())
        scope.launch {
            try {
                val entries = withContext(Dispatchers.IO) { jimakuApi.searchEntries(apiKey, guess.title) }
                if (entries.isEmpty()) {
                    jimakuState = JimakuUiState.Error("No Jimaku entries found for \"${guess.title}\"")
                    return@launch
                }
                val entry = selectJimakuEntries(entries, guess.title).firstOrNull() ?: entries.first()
                jimakuState = JimakuUiState.LoadingFiles(entry)
                val files = withContext(Dispatchers.IO) { loadJimakuFilesForGuess(apiKey, entry, guess) }
                jimakuState = if (files.isEmpty()) {
                    JimakuUiState.Error("No matching SRT Jimaku subtitles found for ${entry.name}")
                } else {
                    JimakuUiState.FileResults(entry, files)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                jimakuState = JimakuUiState.Error(e.message ?: "Jimaku search failed")
            }
        }
    }

    fun loadJimakuEntryFiles(entry: JimakuEntry) {
        val apiKey = subtitlePreferences.jimakuApiKey().get().trim()
        val guess = currentJimakuGuess()
        jimakuState = JimakuUiState.LoadingFiles(entry)
        scope.launch {
            try {
                val files = withContext(Dispatchers.IO) { loadJimakuFilesForGuess(apiKey, entry, guess) }
                jimakuState = if (files.isEmpty()) {
                    JimakuUiState.Error("No matching SRT Jimaku subtitles found for ${entry.name}")
                } else {
                    JimakuUiState.FileResults(entry, files)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                jimakuState = JimakuUiState.Error(e.message ?: "Failed to load Jimaku subtitles")
            }
        }
    }

    fun saveJimakuApiKeyAndSearch(apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isBlank()) return
        subtitlePreferences.jimakuApiKey().set(trimmed)
        jimakuEditingApiKey = false
        jimakuState = JimakuUiState.Idle
        searchJimakuSubtitles()
    }

    fun selectSubtitleById(id: Int) {
        mpvView.sid = id
        activeSid = id
    }

    fun selectSubtitleByTitle(title: String) {
        runCatching {
            val count = MPVLib.getPropertyInt("track-list/count") ?: 0
            for (i in 0 until count) {
                if (MPVLib.getPropertyString("track-list/$i/type") != "sub") continue
                if (MPVLib.getPropertyString("track-list/$i/title") == title) {
                    val id = MPVLib.getPropertyInt("track-list/$i/id") ?: continue
                    selectSubtitleById(id)
                    return
                }
            }
        }.onFailure { System.err.println("[desktop-player] selectSubtitleByTitle failed: $it") }
    }

    fun downloadJimakuFile(file: JimakuFile) {
        val apiKey = subtitlePreferences.jimakuApiKey().get().trim()
        val epId = currentEpisode?.id
        jimakuState = JimakuUiState.Downloading(file)
        scope.launch {
            try {
                val targetDir = if (epId != null && epId > 0) {
                    File(context.filesDir, "jimaku_subtitles/$epId")
                } else {
                    File(context.cacheDir, "jimaku_subtitles")
                }
                val saved = withContext(Dispatchers.IO) { jimakuApi.downloadFile(apiKey, file, targetDir) }
                if (currentEpisode?.id == epId) {
                    MPVLib.command(arrayOf("sub-add", saved.absolutePath, "cached", file.name))
                    selectSubtitleByTitle(file.name)
                }
                refreshTracks()
                jimakuState = JimakuUiState.Done("Jimaku subtitle added: ${file.name}")
                context.toast("Jimaku subtitle added: ${file.name}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                jimakuState = JimakuUiState.Error(e.message ?: "Failed to download Jimaku subtitle")
            }
        }
    }

    fun captureFrozenFrameForBackdrop(): ImageBitmap? {
        if (!mpvInitialized) return null
        val tmpFile = File(context.cacheDir, "desktop_player_backdrop.jpg")
        return runCatching {
            tmpFile.delete()
            // Use "window" mode so subtitles and letterbox geometry match the live window pixel-for-pixel
            // (keeping NativeSubtitleGeometry highlight rects and re-tap hitboxes perfectly aligned).
            MPVLib.command(arrayOf("screenshot-to-file", tmpFile.absolutePath, "window"))
            if (!tmpFile.isFile || tmpFile.length() <= 0L) {
                MPVLib.command(arrayOf("screenshot-to-file", tmpFile.absolutePath, "subtitles"))
            }
            if (!tmpFile.isFile || tmpFile.length() <= 0L) return@runCatching null
            org.jetbrains.skia.Image.makeFromEncoded(tmpFile.readBytes()).toComposeImageBitmap()
        }.getOrNull().also {
            runCatching { tmpFile.delete() }
        }
    }

    suspend fun captureScreenshotForAnki(): Bitmap? = withContext(Dispatchers.IO) {
        if (!mpvInitialized) return@withContext null
        val tmpFile = File(context.cacheDir, "desktop_anki_screenshot_${System.nanoTime()}.png")
        val flag = if (subtitlePreferences.screenshotSubtitles().get()) "subtitles" else "video"
        runCatching {
            tmpFile.delete()
            MPVLib.command(arrayOf("screenshot-to-file", tmpFile.absolutePath, flag))
            if (!tmpFile.isFile || tmpFile.length() <= 0L) return@runCatching null
            BitmapFactory.decodeFile(tmpFile.absolutePath)
        }.getOrNull().also {
            runCatching { tmpFile.delete() }
        }
    }

    suspend fun captureSentenceAudioForAnki(startSeconds: Double?, endSeconds: Double?): ByteArray? =
        withContext(Dispatchers.IO) {
            if (!mpvInitialized) return@withContext null
            val inputPath = MPVLib.getPropertyString("path")?.takeIf { it.isNotBlank() }
                ?: currentPlayback?.url?.takeIf { it.isNotBlank() }
                ?: return@withContext null
            val rawStart = startSeconds
                ?: MPVLib.getPropertyDouble("sub-start")
                ?: (runtimeRefs.latestExactTimePos - 2.0).coerceAtLeast(0.0)
            val rawEnd = endSeconds
                ?: MPVLib.getPropertyDouble("sub-end")
                ?: (rawStart + 4.0)
            if (!rawStart.isFinite() || !rawEnd.isFinite() || rawEnd <= rawStart) return@withContext null
            val padBefore = subtitlePreferences.subtitleAudioPaddingBeforeMillis().get()
                .coerceIn(0, SubtitlePreferences.AUDIO_PADDING_MAX_MILLIS) / 1000.0
            val padAfter = subtitlePreferences.subtitleAudioPaddingAfterMillis().get()
                .coerceIn(0, SubtitlePreferences.AUDIO_PADDING_MAX_MILLIS) / 1000.0
            val start = (rawStart - padBefore).coerceAtLeast(0.0)
            val durationSec = (rawEnd + padAfter - start).coerceIn(0.2, 30.0)

            val outFile = File(context.cacheDir, "desktop_anki_audio_${System.nanoTime()}.m4a")
            runCatching {
                // Respect the active audio track (e.g. Japanese track on dual-audio anime).
                var audioInputPath = inputPath
                var audioStreamIndex: Int? = null
                val trackCount = MPVLib.getPropertyInt("track-list/count") ?: 0
                var embeddedAudioIdx = 0
                for (i in 0 until trackCount) {
                    if (MPVLib.getPropertyString("track-list/$i/type") != "audio") continue
                    val isExternal = MPVLib.getPropertyBoolean("track-list/$i/external") == true
                    val isSelected = MPVLib.getPropertyBoolean("track-list/$i/selected") == true
                    if (isSelected) {
                        if (isExternal) {
                            val extPath = MPVLib.getPropertyString("track-list/$i/external-filename")
                            if (!extPath.isNullOrBlank()) audioInputPath = extPath
                        } else {
                            audioStreamIndex = embeddedAudioIdx
                        }
                        break
                    }
                    if (!isExternal) embeddedAudioIdx++
                }
                val headers = currentPlayback?.headers.orEmpty()
                val cmd = buildList {
                    add("ffmpeg")
                    add("-nostdin")
                    add("-hide_banner")
                    add("-loglevel"); add("error")
                    if (audioInputPath.startsWith("http", ignoreCase = true) && headers.isNotEmpty()) {
                        add("-headers")
                        add(headers.joinToString("") { (k, v) -> "$k: $v\r\n" })
                    }
                    add("-ss"); add("%.3f".format(java.util.Locale.ROOT, start))
                    add("-i"); add(audioInputPath)
                    add("-t"); add("%.3f".format(java.util.Locale.ROOT, durationSec))
                    if (audioStreamIndex != null) {
                        add("-map"); add("0:a:$audioStreamIndex")
                    }
                    add("-vn"); add("-sn"); add("-dn")
                    add("-c:a"); add("aac")
                    add("-b:a"); add("128k")
                    add("-y"); add(outFile.absolutePath)
                }
                val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
                val finished = proc.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    return@runCatching null
                }
                if (proc.exitValue() == 0 && outFile.isFile && outFile.length() > 0L) {
                    outFile.readBytes()
                } else {
                    null
                }
            }.getOrNull().also {
                runCatching { outFile.delete() }
            }
        }

    suspend fun captureAnimatedVideoForAnki(startSeconds: Double?, endSeconds: Double?): ByteArray? =
        withContext(Dispatchers.IO) {
            if (!mpvInitialized) return@withContext null
            val inputPath = MPVLib.getPropertyString("path")?.takeIf { it.isNotBlank() }
                ?: currentPlayback?.url?.takeIf { it.isNotBlank() }
                ?: return@withContext null
            val rawStart = startSeconds
                ?: MPVLib.getPropertyDouble("sub-start")
                ?: (runtimeRefs.latestExactTimePos - 2.0).coerceAtLeast(0.0)
            val rawEnd = endSeconds
                ?: MPVLib.getPropertyDouble("sub-end")
                ?: (rawStart + 4.0)
            if (!rawStart.isFinite() || !rawEnd.isFinite() || rawEnd <= rawStart) return@withContext null
            val start = rawStart.coerceAtLeast(0.0)
            val durationSec = (rawEnd - start).coerceIn(0.25, 10.0)

            val outFile = File(context.cacheDir, "desktop_anki_scene_${System.nanoTime()}.avif")
            runCatching {
                val headers = currentPlayback?.headers.orEmpty()
                val cmd = buildList {
                    add("ffmpeg")
                    add("-nostdin")
                    add("-hide_banner")
                    add("-loglevel"); add("error")
                    if (inputPath.startsWith("http", ignoreCase = true) && headers.isNotEmpty()) {
                        add("-headers")
                        add(headers.joinToString("") { (k, v) -> "$k: $v\r\n" })
                    }
                    add("-ss"); add("%.3f".format(java.util.Locale.ROOT, start))
                    add("-t"); add("%.3f".format(java.util.Locale.ROOT, durationSec))
                    add("-i"); add(inputPath)
                    add("-an"); add("-sn"); add("-dn")
                    add("-map"); add("0:v:0")
                    add("-vf")
                    add(
                        "scale=w=640:h=640:force_original_aspect_ratio=decrease," +
                            "crop=trunc(iw/2)*2:trunc(ih/2)*2,setsar=1,fps=8,format=yuv420p",
                    )
                    add("-frames:v"); add("80")
                    add("-c:v"); add("libsvtav1")
                    add("-preset"); add("8")
                    add("-crf"); add("35")
                    add("-strict"); add("-2")
                    add("-f"); add("avif")
                    add("-y"); add(outFile.absolutePath)
                }
                val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
                val finished = proc.waitFor(25, java.util.concurrent.TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    return@runCatching null
                }
                if (proc.exitValue() == 0 && outFile.isFile && outFile.length() > 0L) {
                    outFile.readBytes()
                } else {
                    null
                }
            }.getOrNull().also {
                runCatching { outFile.delete() }
            }
        }

    fun pauseForSubtitleLookup() {
        if (!mpvInitialized) return
        if (lookupRequest == null) {
            runtimeRefs.resumeAfterLookup = !isPaused
        }
        if (!isPaused) {
            MPVLib.setPropertyBoolean("pause", true)
        }
    }

    fun closeSubtitleLookup() {
        runtimeRefs.backdropCaptureJob?.cancel()
        runtimeRefs.backdropCaptureJob = null
        lookupRequest = null
        frozenFrameBitmap = null
        frozenGeometries = emptyList()
        if (runtimeRefs.resumeAfterLookup && mpvInitialized) {
            MPVLib.setPropertyBoolean("pause", false)
        }
        runtimeRefs.resumeAfterLookup = false
    }

    fun openSubtitleLookup(
        request: SubtitleLookupRequest,
        geometries: List<Pair<String, NativeSubtitleGeometry>> = emptyList(),
    ) {
        val nextUi = PlayerSubtitleLookupUi(
            lookupString = request.lookupString,
            fullText = request.fullText,
            charOffset = request.charOffset,
            anchorX = request.anchorX,
            anchorY = request.anchorY,
            anchorWidth = request.anchorWidth,
            anchorHeight = request.anchorHeight,
            cueStartSeconds = request.cueStartSeconds,
            cueEndSeconds = request.cueEndSeconds,
            nativeRectangles = request.nativeRectangles,
        )
        val wasOpen = lookupRequest != null
        pauseForSubtitleLookup()
        // Restore true window DisplayMetrics before OcrLookupPopup lays out (nested Android views
        // hosted in DesktopViewHost can overwrite global displayMetrics with their own child size).
        if (rootWindowSize.width > 0 && rootWindowSize.height > 0) {
            syncDesktopDisplayMetrics(context, rootWindowSize.width, rootWindowSize.height)
        }
        if (useGlRender) {
            // Pure Compose OpenGL surface: popup and highlight float directly over live mpv video!
            if (!wasOpen) frozenGeometries = geometries
            lookupRequest = nextUi
            return
        }
        if (wasOpen) {
            lookupRequest = nextUi
            return
        }
        // Fallback SwingPanel path: capture frozen frame off EDT so "window" screenshots match 1:1.
        runtimeRefs.backdropCaptureJob?.cancel()
        runtimeRefs.backdropCaptureJob = scope.launch {
            val captured = withContext(Dispatchers.IO) { captureFrozenFrameForBackdrop() }
            if (rootWindowSize.width > 0 && rootWindowSize.height > 0) {
                syncDesktopDisplayMetrics(context, rootWindowSize.width, rootWindowSize.height)
            }
            frozenFrameBitmap = captured
            frozenGeometries = geometries
            lookupRequest = nextUi
        }
    }

    fun readCurrentSubtitleGeometries(): List<Pair<String, NativeSubtitleGeometry>> {
        if (!mpvInitialized) return emptyList()
        return sequenceOf("sub-text-geometry", "secondary-sub-text-geometry")
            .mapNotNull { property ->
                NativeSubtitleGeometry.parse(MPVLib.getPropertyString(property))?.let { property to it }
            }
            .toList()
    }

    /**
     * Android's tap-on-native-subtitle dictionary lookup: the MPV fork exposes
     * `sub-text-geometry`; translate the canvas click into window coordinates
     * (the desktop video area sits below the top bar).
     */
    fun lookupSubtitleAt(x: Float, y: Float, width: Int, height: Int, useFrozen: Boolean = false): Boolean {
        val geometries = if (useFrozen && frozenGeometries.isNotEmpty()) {
            frozenGeometries
        } else {
            readCurrentSubtitleGeometries()
        }
        val request = geometries
            .asSequence()
            .mapNotNull { (property, geom) ->
                geom.lookupAt(x, y, width, height, property)
            }
            .firstOrNull()
        if (request == null) {
            if (lookupRequest != null) {
                closeSubtitleLookup()
                return true
            }
            return false
        }
        openSubtitleLookup(
            request.copy(
                anchorX = request.anchorX + videoOrigin.x,
                anchorY = request.anchorY + videoOrigin.y,
                lineLeft = request.lineLeft + videoOrigin.x,
                lineTop = request.lineTop + videoOrigin.y,
            ),
            geometries = geometries,
        )
        return true
    }

    fun lookupCurrentSubtitle() {
        val geometries = readCurrentSubtitleGeometries()
        val text = sequenceOf("sub-text", "secondary-sub-text")
            .mapNotNull { property -> MPVLib.getPropertyString(property)?.takeIf { it.isNotBlank() } }
            .firstOrNull()
        if (text == null) {
            context.toast("No active subtitle line to look up")
            return
        }
        val lookup = extractOcrLookupString(text, 0).take(80).trim()
        if (lookup.isBlank()) return
        val w = videoSize.width.coerceAtLeast(1280).toFloat()
        val h = videoSize.height.coerceAtLeast(720).toFloat()
        val subStart = MPVLib.getPropertyDouble("sub-start")
        val subEnd = MPVLib.getPropertyDouble("sub-end")
        openSubtitleLookup(
            SubtitleLookupRequest(
                lookupString = lookup,
                fullText = text,
                charOffset = 0,
                tapCharOffset = 0,
                lineText = text,
                lineIndex = 0,
                lineStartOffset = 0,
                anchorX = videoOrigin.x + w * 0.25f,
                anchorY = videoOrigin.y + h * 0.80f,
                anchorWidth = w * 0.5f,
                anchorHeight = h * 0.1f,
                lineLeft = videoOrigin.x + w * 0.25f,
                lineTop = videoOrigin.y + h * 0.80f,
                lineWidth = w * 0.5f,
                lineHeight = h * 0.1f,
                cueStartSeconds = subStart,
                cueEndSeconds = subEnd,
            ),
            geometries = geometries,
        )
    }

    BackHandler {
        when {
            lookupRequest != null -> closeSubtitleLookup()
            activePanel != Panels.None -> activePanel = Panels.None
            jimakuDialogOpen -> {
                jimakuDialogOpen = false
                jimakuState = JimakuUiState.Idle
            }
            showEpisodesDialog -> showEpisodesDialog = false
            showSubtitleDialog -> showSubtitleDialog = false
            showAudioDialog -> showAudioDialog = false
            speedMenuOpen -> speedMenuOpen = false
            else -> exitPlayer()
        }
    }

    LaunchedEffect(activePanel, subtitleListTrack, activeSid, activeSecondarySid, tracks, mpvInitialized) {
        if (activePanel == Panels.SubtitleSideList && mpvInitialized) {
            refreshSubtitleCues()
        }
    }

    // Initialize libmpv once and attach event observer.
    DisposableEffect(mpvView) {
        val observer = object : MPVLib.EventObserver {
            override fun eventProperty(property: String) {
                if (property == "track-list") {
                    SwingUtilities.invokeLater { refreshTracks() }
                }
            }

            override fun eventProperty(property: String, value: Long) {
                SwingUtilities.invokeLater {
                    when (property) {
                        "duration" -> duration = value.toDouble().coerceAtLeast(0.0)
                        "volume" -> volume = value.toInt().coerceIn(0, 200)
                    }
                }
            }

            override fun eventProperty(property: String, value: Boolean) {
                SwingUtilities.invokeLater {
                    when (property) {
                        "pause" -> isPaused = value
                        "eof-reached" -> if (value) persistProgress()
                    }
                }
            }

            override fun eventProperty(property: String, value: String) {
                SwingUtilities.invokeLater {
                    when (property) {
                        "aid" -> activeAid = value.toIntOrNull() ?: -1
                        "sid" -> activeSid = value.toIntOrNull() ?: -1
                        "secondary-sid" -> activeSecondarySid = value.toIntOrNull() ?: -1
                    }
                }
            }

            private var lastUiTimePos = -1.0

            override fun eventProperty(property: String, value: Double) {
                when (property) {
                    "time-pos" -> {
                        val clamped = value.coerceAtLeast(0.0)
                        runtimeRefs.latestExactTimePos = clamped
                        // Throttle UI seekbar updates to 4 Hz to avoid 60 fps full-screen Skiko redraws.
                        if (kotlin.math.abs(clamped - lastUiTimePos) >= 0.25) {
                            lastUiTimePos = clamped
                            SwingUtilities.invokeLater {
                                if (!isSeekingSlider) timePos = clamped
                                if (activePanel == Panels.SubtitleSideList) {
                                    updateActiveSubtitleCue(clamped)
                                }
                            }
                        }
                    }
                    "speed" -> SwingUtilities.invokeLater { speed = value }
                }
            }

            override fun event(eventId: Int) {
                if (eventId == MPVLib.mpvEventId.MPV_EVENT_FILE_LOADED) {
                    val loaded = currentPlayback
                    if (loaded != null) {
                        val useProxy = System.getProperty("os.name").lowercase().contains("win")
                        loaded.externalAudio.forEach { audio ->
                            val target = if (useProxy && audio.url.startsWith("https://", true)) {
                                streamProxy.wrap(audio.url, loaded.headers)
                            } else {
                                audio.url
                            }
                            MPVLib.command(arrayOf("audio-add", target, "auto", audio.lang))
                        }
                        loaded.externalSubs.forEach { sub ->
                            val target = if (useProxy && sub.url.startsWith("https://", true)) {
                                streamProxy.wrap(sub.url, loaded.headers)
                            } else {
                                sub.url
                            }
                            MPVLib.command(arrayOf("sub-add", target, "auto", sub.lang))
                        }
                        loaded.localSubs.forEach { sub ->
                            MPVLib.command(arrayOf("sub-add", sub.path, "auto", sub.title))
                        }
                        val localSubTitle = loaded.localSubs.firstOrNull()?.title
                        scope.launch {
                            kotlinx.coroutines.delay(450)
                            if (!selectPreferredJapaneseSubtitle() && localSubTitle != null && activeSid == -1) {
                                selectSubtitleByTitle(localSubTitle)
                                refreshTracks()
                            }
                        }
                        if (loaded.resumeSeconds > 5.0) {
                            MPVLib.command(arrayOf("seek", loaded.resumeSeconds.toString(), "absolute"))
                        }
                    }
                    MPVLib.setPropertyBoolean("pause", false)
                    SwingUtilities.invokeLater {
                        loadingMessage = null
                        errorMessage = null
                        isPaused = false
                        duration = MPVLib.getPropertyDouble("duration") ?: duration
                        refreshTracks()
                    }
                } else if (eventId == MPVLib.mpvEventId.MPV_EVENT_END_FILE) {
                    SwingUtilities.invokeLater {
                        persistProgress()
                    }
                }
            }

            override fun efEvent(err: String?) {
                if (!err.isNullOrBlank()) {
                    SwingUtilities.invokeLater {
                        loadingMessage = null
                        errorMessage = "Playback failed: $err"
                    }
                }
            }
        }

        val ok = runCatching {
            val configDir = ensureMpvAssets(context)
            val cacheDir = File(context.cacheDir, "mpv").apply { mkdirs() }
            MPVLib.addObserver(observer)
            mpvView.initialize(configDir.absolutePath, cacheDir.absolutePath, logLvl = "warn")
            if (useGlRender) {
                MPVLib.setPropertyString("vo", "libmpv")
            }
            // Let our host UI receive mouse/keyboard events instead of mpv's child window.
            MPVLib.setPropertyBoolean("input-cursor", false)
            MPVLib.setPropertyBoolean("input-vo-keyboard", false)
            MPVLib.setPropertyBoolean("input-default-bindings", false)
            // Ensure an audible default volume on desktop.
            volume = MPVLib.getPropertyInt("volume") ?: 100
            mpvInitialized = true
        }.onFailure { err ->
            System.err.println("[desktop-player] MPV init failed: $err")
            err.printStackTrace()
            loadingMessage = null
            errorMessage = "MPV failed to initialize: ${err.message ?: err}"
        }.isSuccess

        onDispose {
            persistProgress(blocking = true)
            streamProxy.close()
            if (useGlRender) {
                glSurfaceController.dispose()
            }
            if (ok) {
                MPVLib.removeObserver(observer)
                runCatching {
                    mpvView.isExiting = true
                    if (!useGlRender) {
                        mpvView.dispatchSurfaceDestroyed()
                    }
                    mpvView.destroyPlayer()
                }.onFailure { err ->
                    System.err.println("[desktop-player] MPV destroy error: $err")
                }
            }
        }
    }

    // Keyboard shortcuts while player is active (mpv-style QoL bindings).
    DisposableEffect(mpvInitialized) {
        val prev = DesktopReaderInput.keyHandler
        DesktopReaderInput.keyHandler = { key ->
            if (jimakuDialogOpen) {
                false
            } else {
                val shift = desktop.input.DesktopKeyRouting.isShiftDown
                when (key) {
                    Key.Spacebar, Key.P -> { togglePause(); true }
                    Key.DirectionLeft -> {
                        if (mpvInitialized) MPVLib.command(arrayOf("sub-seek", "-1"))
                        true
                    }
                    Key.DirectionRight -> {
                        if (mpvInitialized) MPVLib.command(arrayOf("sub-seek", "1"))
                        true
                    }
                    Key.A -> { seekBy(if (shift) -30.0 else -5.0); true }
                    Key.D -> { seekBy(if (shift) 30.0 else 5.0); true }
                    Key.DirectionUp -> {
                        if (mpvInitialized) {
                            MPVLib.setPropertyBoolean("sub-visibility", true)
                            showOsd("Subtitles: Shown")
                        }
                        true
                    }
                    Key.DirectionDown -> {
                        if (mpvInitialized) {
                            MPVLib.setPropertyBoolean("sub-visibility", false)
                            showOsd("Subtitles: Hidden")
                        }
                        true
                    }
                    // [ and ] map to VolumeDown / VolumeUp in DesktopKeyRouting: mpv speed control
                    Key.VolumeDown -> {
                        if (shift) adjustSpeed(-(speed / 2.0)) else adjustSpeed(-0.1)
                        true
                    }
                    Key.VolumeUp -> {
                        if (shift) adjustSpeed(speed) else adjustSpeed(0.1)
                        true
                    }
                    Key.Backspace -> { resetSpeed(); true }
                    Key.Comma -> {
                        if (mpvInitialized) MPVLib.command(arrayOf("frame-back-step"))
                        true
                    }
                    Key.Period -> {
                        if (mpvInitialized) MPVLib.command(arrayOf("frame-step"))
                        true
                    }
                    Key.Nine, Key.Minus -> { adjustVolume(-5); true }
                    Key.Zero, Key.Plus -> { adjustVolume(5); true }
                    Key.M -> { toggleMute(); true }
                    Key.Z -> {
                        if (shift) {
                            if (mpvInitialized) {
                                MPVLib.setPropertyDouble("sub-delay", 0.0)
                                showOsd("Sub delay: 0.00s")
                            }
                        } else {
                            adjustSubDelay(-0.1)
                        }
                        true
                    }
                    Key.X -> { adjustSubDelay(0.1); true }
                    Key.J -> { cycleSubtitleTrack(!shift); true }
                    Key.L -> {
                        activePanel = if (activePanel == Panels.SubtitleSideList) Panels.None else Panels.SubtitleSideList
                        true
                    }
                    Key.S -> {
                        if (shift && mpvInitialized) {
                            MPVLib.command(arrayOf("screenshot"))
                            showOsd("Screenshot saved")
                        } else {
                            showSubtitleDialog = !showSubtitleDialog
                        }
                        true
                    }
                    Key.T -> { if (tracks.any { it.type == "audio" }) showAudioDialog = !showAudioDialog; true }
                    Key.V -> {
                        activePanel = if (activePanel == Panels.VideoFilters) Panels.None else Panels.VideoFilters
                        true
                    }
                    Key.PageUp -> {
                        val idx = episodeList.indexOfFirst { it.id == activeEpisodeId }
                        if (idx > 0) {
                            persistProgress()
                            activeEpisodeId = episodeList[idx - 1].id
                        }
                        true
                    }
                    Key.PageDown -> {
                        val idx = episodeList.indexOfFirst { it.id == activeEpisodeId }
                        if (idx in 0 until episodeList.lastIndex) {
                            persistProgress()
                            activeEpisodeId = episodeList[idx + 1].id
                        }
                        true
                    }
                    Key.MoveHome -> {
                        if (mpvInitialized) MPVLib.command(arrayOf("seek", "0", "absolute"))
                        true
                    }
                    Key.F, Key.F11 -> { onToggleFullscreen(); true }
                    Key.Escape -> {
                        when {
                            lookupRequest != null -> closeSubtitleLookup()
                            activePanel != Panels.None -> activePanel = Panels.None
                            isFullscreen -> onToggleFullscreen()
                            else -> exitPlayer()
                        }
                        true
                    }
                    else -> false
                }
            }
        }
        onDispose {
            DesktopReaderInput.keyHandler = prev
        }
    }

    // Resolve standalone URL or anime episode URL whenever activeEpisodeId changes.
    LaunchedEffect(animeId, activeEpisodeId, standaloneUrl) {
        errorMessage = null
        loadingMessage = "Resolving stream..."
        timePos = 0.0
        duration = 0.0
        tracks = emptyList()

        if (!standaloneUrl.isNullOrBlank()) {
            val resolved = ResolvedPlayback(
                url = standaloneUrl,
                title = standaloneTitle ?: standaloneUrl.substringAfterLast('/').substringAfterLast('\\'),
            )
            displayTitle = resolved.title
            displaySubtitle = ""
            currentPlayback = resolved
            pendingPlayback = resolved
            return@LaunchedEffect
        }

        val targetAnimeId = animeId
        val targetEpisodeId = activeEpisodeId
        if (targetAnimeId == null || targetEpisodeId == null) {
            loadingMessage = null
            errorMessage = "Missing anime/episode target."
            return@LaunchedEffect
        }

        val resolved = withContext(Dispatchers.IO) {
            val loadedAnime = anime ?: getAnime.await(targetAnimeId)
                ?: return@withContext Result.failure<ResolvedPlayback>(IllegalStateException("Anime not found."))
            val loadedEpisodes = if (episodeList.isEmpty()) {
                getEpisodesByAnimeId.await(targetAnimeId).sortedBy { it.episodeNumber }
            } else {
                episodeList
            }
            val loadedEp = getEpisode.await(targetEpisodeId)
                ?: loadedEpisodes.firstOrNull { it.id == targetEpisodeId }
                ?: return@withContext Result.failure(IllegalStateException("Episode not found."))
            val source = sourceManager.getOrStub(loadedAnime.source)

            val hosters: List<Hoster> = if (!runtimeRefs.usedInitialHostList && !initialHostListJson.isNullOrBlank()) {
                runtimeRefs.usedInitialHostList = true
                runCatching { initialHostListJson.toHosterList() }.getOrDefault(emptyList())
            } else {
                EpisodeLoader.getHosters(loadedEp, loadedAnime, source)
            }
            if (hosters.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("No streams returned by source."))
            }

            val video: Video? = if (initialHostIndex != null && initialVidIndex != null) {
                val selectedHoster = hosters.getOrNull(initialHostIndex)
                val selectedVideo = selectedHoster?.videoList?.getOrNull(initialVidIndex)
                if (selectedVideo != null) {
                    if (selectedVideo.videoUrl.isNotBlank()) selectedVideo else HosterLoader.getResolvedVideo(source, selectedVideo)
                } else {
                    HosterLoader.getBestVideo(source, hosters)
                }
            } else {
                HosterLoader.getBestVideo(source, hosters)
            }

            if (video == null || video.videoUrl.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Could not resolve a playable video URL."))
            }

            anime = loadedAnime
            episodeList = loadedEpisodes
            currentEpisode = loadedEp
            val localSubs = resolveLocalSubtitles(loadedAnime, loadedEp, loadedEpisodes, source)

            val headerPairs = video.headers?.let { h ->
                (0 until h.size).map { i -> h.name(i) to h.value(i) }
            } ?: emptyList()
            val resumeSec = if (!loadedEp.seen && loadedEp.lastSecondSeen > 5L) {
                loadedEp.lastSecondSeen.toDouble()
            } else {
                0.0
            }
            Result.success(
                ResolvedPlayback(
                    url = video.videoUrl,
                    title = loadedAnime.title,
                    subtitle = loadedEp.name,
                    headers = headerPairs,
                    externalAudio = video.audioTracks,
                    externalSubs = video.subtitleTracks,
                    resumeSeconds = resumeSec,
                    sourceLang = source.lang.orEmpty(),
                    localSubs = localSubs,
                ),
            )
        }

        resolved.onSuccess { playback ->
            displayTitle = playback.title
            displaySubtitle = playback.subtitle
            currentPlayback = playback
            currentSourceLang = playback.sourceLang
            loadingMessage = "Starting player..."
            pendingPlayback = playback
        }.onFailure { err ->
            loadingMessage = null
            errorMessage = err.message ?: "Failed to load episode."
        }
    }

    // If GL render fell back to SwingPanel embed after MPV initialized, switch vo from libmpv to gpu.
    LaunchedEffect(useGlRender, mpvInitialized) {
        if (!useGlRender && mpvInitialized) {
            runCatching { MPVLib.setPropertyString("vo", "gpu") }
        }
    }

    // Load the resolved URL once both libmpv and the native AWT Canvas HWND are ready.
    LaunchedEffect(mpvInitialized, canvasReady, pendingPlayback) {
        val playback = pendingPlayback ?: return@LaunchedEffect
        if (!mpvInitialized || !canvasReady) return@LaunchedEffect
        pendingPlayback = null

        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        val isHttpUrl = playback.url.startsWith("http://", ignoreCase = true) ||
            playback.url.startsWith("https://", ignoreCase = true)
        val hasCommaHeader = playback.headers.any { (_, v) -> ',' in v }
        val useProxy = isHttpUrl && (
            (isWindows && playback.url.startsWith("https://", ignoreCase = true)) ||
                hasCommaHeader
            )
        MPVLib.setOptionString("network-timeout", "30")
        MPVLib.setOptionString("stream-lavf-o", "reconnect=1,reconnect_streamed=1,reconnect_delay_max=5")
        val targetUrl = if (useProxy) {
            streamProxy.clearSession()
            MPVLib.setOptionString("http-header-fields", "")
            streamProxy.wrap(playback.url, playback.headers)
        } else {
            val headerLines = playback.headers.joinToString(",") { (k, v) -> "$k: $v" }
            MPVLib.setOptionString("http-header-fields", headerLines)
            playback.url
        }
        loadingMessage = "Buffering..."
        if (useGlRender) {
            MPVLib.command(arrayOf("loadfile", targetUrl, "replace"))
        } else {
            mpvView.loadFileWhenSurfaceReady(targetUrl)
        }
    }

    val currentIdx = episodeList.indexOfFirst { it.id == activeEpisodeId }
    val prevEp = if (currentIdx > 0) episodeList[currentIdx - 1] else null
    val nextEp = if (currentIdx in 0 until episodeList.lastIndex) episodeList[currentIdx + 1] else null
    val audioTracks = remember(tracks) { tracks.filter { it.type == "audio" } }
    val subTracks = remember(tracks) { tracks.filter { it.type == "sub" } }

    val hasMenuOverlay = showSubtitleDialog ||
        showAudioDialog ||
        showEpisodesDialog ||
        jimakuDialogOpen ||
        speedMenuOpen ||
        activePanel != Panels.None
    val hasOverlay = hasMenuOverlay || lookupRequest != null

    var controlsVisible by remember { mutableStateOf(false) }
    var isHoveringControls by remember { mutableStateOf(false) }
    var controlsInteractionTick by remember { mutableIntStateOf(0) }
    var cursorVisible by remember { mutableStateOf(true) }
    var cursorMoveTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(controlsVisible, controlsInteractionTick, isPaused, isSeekingSlider, hasMenuOverlay, isHoveringControls, lookupRequest) {
        if (lookupRequest != null) {
            controlsVisible = false
            return@LaunchedEffect
        }
        if (isSeekingSlider || hasMenuOverlay || isHoveringControls) {
            controlsVisible = true
            return@LaunchedEffect
        }
        if (controlsVisible) {
            kotlinx.coroutines.delay(1500L)
            if (!isSeekingSlider && !hasMenuOverlay && !isHoveringControls) {
                controlsVisible = false
            }
        }
    }

    LaunchedEffect(cursorVisible, cursorMoveTick, controlsVisible, hasOverlay) {
        if (controlsVisible || hasOverlay) {
            cursorVisible = true
            return@LaunchedEffect
        }
        if (cursorVisible) {
            kotlinx.coroutines.delay(2200L)
            if (!controlsVisible && !hasOverlay) {
                cursorVisible = false
            }
        }
    }

    LaunchedEffect(controlsVisible, mpvInitialized, activePanel, useGlRender) {
        if (!useGlRender || !mpvInitialized || activePanel == Panels.SubtitleSettings) return@LaunchedEffect
        val basePos = subtitlePreferences.subtitlePos().get().coerceIn(
            SubtitlePreferences.POSITION_MIN,
            SubtitlePreferences.POSITION_MAX,
        )
        val targetPos = if (controlsVisible) minOf(basePos, 86) else basePos
        MPVLib.setPropertyInt("sub-pos", targetPos)
    }

    val controlsHoverModifier = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                when (ev.type) {
                    PointerEventType.Enter, PointerEventType.Move -> {
                        isHoveringControls = true
                        controlsVisible = true
                    }
                    PointerEventType.Exit -> {
                        isHoveringControls = false
                        controlsInteractionTick++
                    }
                    else -> Unit
                }
            }
        }
    }

    val highlightColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    val blankPointerIcon = remember {
        val img = java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        PointerIcon(
            java.awt.Toolkit.getDefaultToolkit().createCustomCursor(img, java.awt.Point(0, 0), "blank_player_cursor"),
        )
    }
    val hideCursor = useGlRender && !cursorVisible && !controlsVisible && !hasOverlay

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerHoverIcon(if (hideCursor) blankPointerIcon else PointerIcon.Default)
            .onGloballyPositioned { coords ->
                rootWindowSize = coords.size
                syncDesktopDisplayMetrics(context, coords.size.width, coords.size.height)
            }
            .pointerInput(Unit) {
                val bottomHoverZonePx = 84.dp.toPx()
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        if (ev.type == PointerEventType.Move || ev.type == PointerEventType.Enter) {
                            cursorVisible = true
                            cursorMoveTick++
                            val pos = ev.changes.firstOrNull()?.position
                            val inBottomZone = pos != null && size.height > 0 &&
                                pos.y >= (size.height - bottomHoverZonePx).coerceAtLeast(0f)
                            if (lookupRequest == null && inBottomZone && pos != null) {
                                val canvasX = pos.x - videoOrigin.x
                                val canvasY = pos.y - videoOrigin.y
                                val overSubtitle = !controlsVisible &&
                                    mpvInitialized &&
                                    readCurrentSubtitleGeometries().any { (property, geom) ->
                                        geom.lookupAt(canvasX, canvasY, size.width, size.height, property) != null
                                    }
                                if (!overSubtitle) {
                                    controlsVisible = true
                                    controlsInteractionTick++
                                }
                            }
                        } else if (ev.type == PointerEventType.Exit) {
                            isHoveringControls = false
                            controlsInteractionTick++
                        }
                    }
                }
            },
    ) {
        val topBarContent: @Composable (Modifier) -> Unit = { barMod ->
            Row(
                modifier = barMod
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = ::exitPlayer) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White,
                    )
                }
                Column(modifier = Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(
                        text = displayTitle,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (displaySubtitle.isNotBlank()) {
                        Text(
                            text = displaySubtitle,
                            color = Color(0xFFB9BCC8),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(
                    onClick = {
                        activePanel = if (activePanel == Panels.SubtitleSideList) Panels.None else Panels.SubtitleSideList
                    },
                    enabled = mpvInitialized,
                ) {
                    Icon(
                        Icons.Default.FormatListBulleted,
                        contentDescription = "Subtitle overview",
                        tint = if (activePanel == Panels.SubtitleSideList) {
                            MaterialTheme.colorScheme.primary
                        } else if (mpvInitialized) {
                            Color.White
                        } else {
                            Color(0xFF555762)
                        },
                    )
                }
                IconButton(
                    onClick = {
                        activePanel = if (activePanel == Panels.SubtitleSettings) Panels.None else Panels.SubtitleSettings
                    },
                    enabled = mpvInitialized,
                ) {
                    Icon(
                        Icons.Default.Tune,
                        contentDescription = "Subtitle appearance & size",
                        tint = if (activePanel == Panels.SubtitleSettings) {
                            MaterialTheme.colorScheme.primary
                        } else if (mpvInitialized) {
                            Color.White
                        } else {
                            Color(0xFF555762)
                        },
                    )
                }
                IconButton(
                    onClick = ::lookupCurrentSubtitle,
                    enabled = mpvInitialized && subTracks.isNotEmpty(),
                ) {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = "Look up subtitle line",
                        tint = if (mpvInitialized && subTracks.isNotEmpty()) Color.White else Color(0xFF555762),
                    )
                }
                IconButton(onClick = onToggleFullscreen) {
                    Icon(
                        if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        contentDescription = "Toggle fullscreen",
                        tint = Color.White,
                    )
                }
            }
        }

        val statusLine = when {
            errorMessage != null -> errorMessage
            loadingMessage != null -> loadingMessage
            else -> null
        }

        val bottomBarContent: @Composable (Modifier) -> Unit = { barMod ->
            Column(modifier = barMod.fillMaxWidth()) {
                if (statusLine != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xCC15161C))
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (errorMessage == null) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            text = statusLine,
                            color = if (errorMessage != null) MaterialTheme.colorScheme.error else Color(0xFFD0D2DC),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 6.dp),
                ) {
                    PlayerSeekBar(
                        timePosProvider = { timePos },
                        duration = duration,
                        isSeeking = isSeekingSlider,
                        sliderPos = sliderPos,
                        onValueChange = {
                            isSeekingSlider = true
                            sliderPos = it
                        },
                        onValueChangeFinished = {
                            val target = sliderPos
                            isSeekingSlider = false
                            timePos = target
                            runtimeRefs.latestExactTimePos = target
                            if (mpvInitialized) {
                                MPVLib.command(arrayOf("seek", target.toString(), "absolute"))
                            }
                        },
                    )

                    Box(modifier = Modifier.fillMaxWidth()) {
                        // Left: playback speed (Android bottom-left control).
                        Box(modifier = Modifier.align(Alignment.CenterStart)) {
                            TextButton(
                                onClick = { speedMenuOpen = true },
                                enabled = mpvInitialized,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = "${trimSpeed(speed)}x",
                                    color = if (mpvInitialized) Color.White else Color(0xFF6B6D77),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            DropdownMenu(
                                expanded = speedMenuOpen,
                                onDismissRequest = { speedMenuOpen = false },
                            ) {
                                PLAYBACK_SPEEDS.forEach { option ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                "${trimSpeed(option)}x" + if (option == speed) "  ✓" else "",
                                            )
                                        },
                                        onClick = {
                                            speedMenuOpen = false
                                            speed = option
                                            MPVLib.setPropertyDouble("speed", option)
                                        },
                                    )
                                }
                            }
                        }

                        // True-centered transport: previous, -10s, play/pause, +10s, next.
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PlayerIconButton(
                                icon = Icons.Default.SkipPrevious,
                                description = "Previous episode",
                                enabled = prevEp != null,
                                size = 28.dp,
                            ) {
                                if (prevEp != null) {
                                    persistProgress()
                                    activeEpisodeId = prevEp.id
                                }
                            }
                            PlayerIconButton(
                                icon = Icons.Default.Replay10,
                                description = "Back 10 seconds",
                                enabled = mpvInitialized,
                                size = 26.dp,
                            ) { seekBy(-10.0) }
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 8.dp)
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (mpvInitialized) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                                        } else {
                                            Color(0xFF2A2B34)
                                        },
                                    )
                                    .clickable(enabled = mpvInitialized, onClick = ::togglePause),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                    contentDescription = if (isPaused) "Play" else "Pause",
                                    tint = if (mpvInitialized) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        Color(0xFF6B6D77)
                                    },
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            PlayerIconButton(
                                icon = Icons.Default.Forward10,
                                description = "Forward 10 seconds",
                                enabled = mpvInitialized,
                                size = 26.dp,
                            ) { seekBy(10.0) }
                            PlayerIconButton(
                                icon = Icons.Default.SkipNext,
                                description = "Next episode",
                                enabled = nextEp != null,
                                size = 28.dp,
                            ) {
                                if (nextEp != null) {
                                    persistProgress()
                                    activeEpisodeId = nextEp.id
                                }
                            }
                        }

                        // Right: episodes, audio, subtitles, mute + volume.
                        Row(
                            modifier = Modifier.align(Alignment.CenterEnd),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (episodeList.isNotEmpty()) {
                                PlayerIconButton(
                                    icon = Icons.AutoMirrored.Filled.List,
                                    description = "Episodes",
                                    enabled = true,
                                    size = 22.dp,
                                ) { showEpisodesDialog = true }
                            }
                            if (audioTracks.isNotEmpty()) {
                                PlayerIconButton(
                                    icon = Icons.Default.Audiotrack,
                                    description = "Audio tracks",
                                    enabled = mpvInitialized,
                                    size = 22.dp,
                                ) { showAudioDialog = true }
                            }
                            PlayerIconButton(
                                icon = Icons.Default.Subtitles,
                                description = "Subtitles",
                                enabled = mpvInitialized,
                                size = 22.dp,
                            ) { showSubtitleDialog = true }
                            PlayerIconButton(
                                icon = if (isMuted || volume == 0) {
                                    Icons.AutoMirrored.Filled.VolumeOff
                                } else {
                                    Icons.AutoMirrored.Filled.VolumeUp
                                },
                                description = "Mute",
                                enabled = mpvInitialized,
                                size = 22.dp,
                                onClick = ::toggleMute,
                            )
                            Slider(
                                value = (if (isMuted) 0 else volume).toFloat().coerceIn(0f, 150f),
                                onValueChange = {
                                    val next = it.toInt()
                                    volume = next
                                    isMuted = next == 0
                                    if (mpvInitialized) {
                                        MPVLib.setPropertyBoolean("mute", isMuted)
                                        MPVLib.setPropertyInt("volume", next)
                                    }
                                },
                                valueRange = 0f..150f,
                                modifier = Modifier.width(84.dp),
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = Color(0xFF3B3B47),
                                ),
                            )
                        }
                    }
                }
            }
        }

        if (useGlRender) {
            // Full-bleed OpenGL video canvas with auto-hiding floating overlay controls.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .onGloballyPositioned { coords ->
                        videoOrigin = coords.positionInRoot()
                        videoSize = coords.size
                    },
            ) {
                val activeLookup = lookupRequest
                if (mpvInitialized) {
                    MpvVideoCanvas(
                        controller = glSurfaceController,
                        onTap = { x, y, w, h ->
                            if (!lookupSubtitleAt(x, y, w, h, useFrozen = activeLookup != null)) {
                                togglePause()
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (activeLookup != null && activeLookup.matchedCharCount > 0 && activeLookup.nativeRectangles.isNotEmpty()) {
                    ComposeCanvas(modifier = Modifier.fillMaxSize()) {
                        val start = activeLookup.charOffset + activeLookup.matchOffset
                        val end = start + activeLookup.matchedCharCount
                        activeLookup.nativeRectangles.mergedHighlightBounds(start, end).forEach { rect ->
                            drawRect(highlightColor, rect.topLeft, rect.size)
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                Column(modifier = controlsHoverModifier.fillMaxWidth()) {
                    topBarContent(
                        Modifier.background(Color(0xFF0E1016).copy(alpha = 0.58f)),
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = Color.White.copy(alpha = 0.08f))
                }
            }

            AnimatedVisibility(
                visible = controlsVisible || statusLine != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Column(modifier = controlsHoverModifier.fillMaxWidth()) {
                    HorizontalDivider(thickness = 0.5.dp, color = Color.White.copy(alpha = 0.08f))
                    bottomBarContent(
                        Modifier.background(Color(0xFF0E1016).copy(alpha = 0.58f)),
                    )
                }
            }
        } else {
            // Non-GL fallback (Windows SwingPanel): keep bars outside heavyweight Canvas.
            LaunchedEffect(hasOverlay) {
                androidx.compose.runtime.withFrameNanos { }
                runtimeRefs.swingHostWindow?.let { requestSkiaRedraw(it) }
                androidx.compose.runtime.withFrameNanos { }
                runtimeRefs.swingHostWindow?.let { requestSkiaRedraw(it) }
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0C0D10)),
            ) {
                topBarContent(Modifier)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color.Black)
                        .onGloballyPositioned { coords ->
                            videoOrigin = coords.positionInRoot()
                            videoSize = coords.size
                        },
                ) {
                    val activeLookup = lookupRequest
                    val backdrop = frozenFrameBitmap
                    if (activeLookup != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(activeLookup, videoSize) {
                                    detectTapGestures { offset ->
                                        lookupSubtitleAt(
                                            x = offset.x,
                                            y = offset.y,
                                            width = videoSize.width.coerceAtLeast(1),
                                            height = videoSize.height.coerceAtLeast(1),
                                            useFrozen = true,
                                        )
                                    }
                                },
                        ) {
                            if (backdrop != null) {
                                Image(
                                    bitmap = backdrop,
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            if (activeLookup.matchedCharCount > 0 && activeLookup.nativeRectangles.isNotEmpty()) {
                                ComposeCanvas(modifier = Modifier.fillMaxSize()) {
                                    val start = activeLookup.charOffset + activeLookup.matchOffset
                                    val end = start + activeLookup.matchedCharCount
                                    activeLookup.nativeRectangles.mergedHighlightBounds(start, end).forEach { rect ->
                                        drawRect(highlightColor, rect.topLeft, rect.size)
                                    }
                                }
                            }
                        }
                    }
                    SwingPanel(
                        modifier = if (hasOverlay) Modifier.size(0.dp) else Modifier.fillMaxSize(),
                        factory = {
                            MpvHostCanvas(
                                mpvView = mpvView,
                                onReadyChanged = { ready -> canvasReady = ready },
                                onClick = { x, y, w, h ->
                                    if (!lookupSubtitleAt(x, y, w, h)) {
                                        togglePause()
                                    }
                                },
                                onDoubleClick = onToggleFullscreen,
                            )
                        },
                        update = { canvas ->
                            val shouldShow = !hasOverlay
                            var changed = false
                            if (canvas.isVisible != shouldShow) {
                                canvas.isVisible = shouldShow
                                changed = true
                            }
                            canvas.parent?.let { p ->
                                if (p.background != java.awt.Color.BLACK) {
                                    p.background = java.awt.Color.BLACK
                                }
                                if (p.isVisible != shouldShow) {
                                    p.isVisible = shouldShow
                                    changed = true
                                }
                            }
                            val ancestor = SwingUtilities.getWindowAncestor(canvas)
                            if (ancestor != null) {
                                runtimeRefs.swingHostWindow = ancestor
                                if (ancestor.background != java.awt.Color.BLACK) {
                                    ancestor.background = java.awt.Color.BLACK
                                }
                                (ancestor as? javax.swing.RootPaneContainer)?.contentPane?.let { cp ->
                                    if (cp.background != java.awt.Color.BLACK) {
                                        cp.background = java.awt.Color.BLACK
                                    }
                                }
                            }
                            if (changed && ancestor != null) {
                                canvas.parent?.revalidate()
                                SwingUtilities.invokeLater {
                                    requestSkiaRedraw(ancestor)
                                    SwingUtilities.invokeLater { requestSkiaRedraw(ancestor) }
                                }
                            }
                        },
                    )
                }
                bottomBarContent(Modifier.background(Color(0xFF111218)))
            }
        }

    // Lightweight mpv-style OSD pill for speed / volume / sub-delay / track feedback.
    AnimatedVisibility(
        visible = osdMessage != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
            .align(Alignment.TopStart)
            .padding(start = 20.dp, top = 64.dp),
    ) {
        Text(
            text = osdMessage.orEmpty(),
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF0E1016).copy(alpha = 0.68f))
                .border(0.5.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }

    if (showEpisodesDialog) {
        PlayerOverlayDialog(
            title = "Episodes",
            onDismissRequest = { showEpisodesDialog = false },
            text = {
                Column(
                    modifier = Modifier
                        .widthIn(min = 280.dp)
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    episodeList.forEach { ep ->
                        val selected = ep.id == activeEpisodeId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    showEpisodesDialog = false
                                    if (!selected) {
                                        persistProgress()
                                        activeEpisodeId = ep.id
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = ep.name,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showEpisodesDialog = false }) { Text("Close") }
            },
        )
    }

    if (showSubtitleDialog) {
        PlayerOverlayDialog(
            title = "Subtitles",
            onDismissRequest = { showSubtitleDialog = false },
            text = {
                Column(
                    modifier = Modifier
                        .widthIn(min = 300.dp)
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    DialogChoiceRow(
                        label = "Off",
                        selected = activeSid == -1,
                        onClick = {
                            selectSubtitleById(-1)
                            refreshTracks()
                            showSubtitleDialog = false
                        },
                    )
                    if (subTracks.isEmpty()) {
                        Text(
                            text = "No subtitle tracks yet",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                    subTracks.forEach { track ->
                        DialogChoiceRow(
                            label = track.label,
                            selected = track.id == activeSid,
                            onClick = {
                                selectSubtitleById(track.id)
                                refreshTracks()
                                showSubtitleDialog = false
                            },
                        )
                    }
                    if (subTracks.size > 1) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        Text(
                            text = "Secondary subtitle",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                        DialogChoiceRow(
                            label = "None",
                            selected = activeSecondarySid == -1,
                            onClick = {
                                mpvView.secondarySid = -1
                                activeSecondarySid = -1
                                refreshTracks()
                            },
                        )
                        subTracks.filter { it.id != activeSid }.forEach { track ->
                            DialogChoiceRow(
                                label = track.label,
                                selected = track.id == activeSecondarySid,
                                onClick = {
                                    mpvView.secondarySid = track.id
                                    activeSecondarySid = track.id
                                    refreshTracks()
                                },
                            )
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    DialogActionRow(
                        icon = Icons.Default.FormatListBulleted,
                        label = "Subtitle overview",
                    ) {
                        showSubtitleDialog = false
                        activePanel = Panels.SubtitleSideList
                    }
                    DialogActionRow(
                        icon = Icons.Default.Settings,
                        label = "Subtitle appearance & size…",
                    ) {
                        showSubtitleDialog = false
                        activePanel = Panels.SubtitleSettings
                    }
                    DialogActionRow(
                        icon = Icons.Default.Timer,
                        label = "Subtitle delay & speed…",
                    ) {
                        showSubtitleDialog = false
                        activePanel = Panels.SubtitleDelay
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    DialogActionRow(
                        icon = Icons.Default.Subtitles,
                        label = "Add subtitle file…",
                    ) {
                        showSubtitleDialog = false
                        pickExternalSubtitle()
                    }
                    DialogActionRow(
                        icon = Icons.Default.Search,
                        label = "Look up current subtitle line",
                        enabled = subTracks.isNotEmpty(),
                    ) {
                        showSubtitleDialog = false
                        lookupCurrentSubtitle()
                    }
                    DialogActionRow(
                        icon = Icons.Default.Download,
                        label = "Search Jimaku subtitles…",
                    ) {
                        showSubtitleDialog = false
                        val storedKey = subtitlePreferences.jimakuApiKey().get()
                        jimakuApiKeyInput = ""
                        jimakuTitleInput = currentJimakuGuess().title
                        jimakuEditingApiKey = storedKey.isBlank()
                        jimakuState = if (storedKey.isBlank()) JimakuUiState.ApiKeyRequired else JimakuUiState.Idle
                        jimakuDialogOpen = true
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubtitleDialog = false }) { Text("Close") }
            },
        )
    }

    if (showAudioDialog) {
        PlayerOverlayDialog(
            title = "Audio",
            onDismissRequest = { showAudioDialog = false },
            text = {
                Column(
                    modifier = Modifier
                        .widthIn(min = 280.dp)
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    audioTracks.forEach { track ->
                        DialogChoiceRow(
                            label = track.label,
                            selected = track.id == activeAid,
                            onClick = {
                                mpvView.aid = track.id
                                activeAid = track.id
                                refreshTracks()
                                showAudioDialog = false
                            },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    DialogActionRow(
                        icon = Icons.Default.Timer,
                        label = "Audio delay…",
                    ) {
                        showAudioDialog = false
                        activePanel = Panels.AudioDelay
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAudioDialog = false }) { Text("Close") }
            },
        )
    }

    if (jimakuDialogOpen) {
        val storedKey = subtitlePreferences.jimakuApiKey().get().trim()
        PlayerOverlayDialog(
            title = "Jimaku subtitles",
            onDismissRequest = {
                jimakuDialogOpen = false
                jimakuState = JimakuUiState.Idle
            },
            text = {
                Column(
                    modifier = Modifier
                        .widthIn(min = 340.dp)
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (storedKey.isBlank() || jimakuEditingApiKey || jimakuState is JimakuUiState.ApiKeyRequired) {
                        OutlinedTextField(
                            value = jimakuApiKeyInput,
                            onValueChange = { jimakuApiKeyInput = it },
                            label = { Text("Jimaku API key") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = { saveJimakuApiKeyAndSearch(jimakuApiKeyInput) },
                            enabled = jimakuApiKeyInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Save key & search")
                        }
                        if (storedKey.isNotBlank()) {
                            TextButton(onClick = {
                                jimakuEditingApiKey = false
                                jimakuState = JimakuUiState.Idle
                            }) {
                                Text("Cancel key change")
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value = jimakuTitleInput,
                            onValueChange = {
                                jimakuTitleInput = it
                                subtitlePreferences.jimakuTitleForAnime(anime?.id).set(it)
                            },
                            label = { Text("Jimaku title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Button(
                                onClick = {
                                    subtitlePreferences.jimakuTitleForAnime(anime?.id).set(jimakuTitleInput)
                                    searchJimakuSubtitles()
                                },
                                enabled = jimakuState !is JimakuUiState.Searching &&
                                    jimakuState !is JimakuUiState.LoadingFiles &&
                                    jimakuState !is JimakuUiState.Downloading,
                            ) {
                                Text("Search")
                            }
                            TextButton(onClick = {
                                jimakuEditingApiKey = true
                                jimakuApiKeyInput = ""
                            }) {
                                Text("Change API key")
                            }
                        }
                    }

                    when (val st = jimakuState) {
                        JimakuUiState.Idle -> {
                            Text(
                                text = "Search Jimaku for subtitles matching this anime/episode. " +
                                    "Downloaded subtitles are reused automatically next time.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        JimakuUiState.ApiKeyRequired -> {
                            Text(
                                text = "Enter your Jimaku API key (jimaku.cc account) to search.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        is JimakuUiState.Searching -> JimakuStatusRow("Searching entries for ${st.title}…")
                        is JimakuUiState.LoadingFiles -> JimakuStatusRow("Loading subtitle files for ${st.entry.name}…")
                        is JimakuUiState.Downloading -> JimakuStatusRow("Downloading ${st.file.name}…")
                        is JimakuUiState.EntryResults -> {
                            Text("Pick the matching entry:", style = MaterialTheme.typography.labelLarge)
                            st.entries.forEach { entry ->
                                val label = listOfNotNull(
                                    entry.name,
                                    entry.englishName?.takeIf { it.isNotBlank() && it != entry.name },
                                ).joinToString(" / ")
                                DialogActionRow(
                                    icon = Icons.Default.Subtitles,
                                    label = label,
                                ) { loadJimakuEntryFiles(entry) }
                            }
                        }
                        is JimakuUiState.FileResults -> {
                            Text(
                                "${st.entry.name} — pick a subtitle file:",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            st.files.forEach { file ->
                                DialogActionRow(
                                    icon = Icons.Default.Download,
                                    label = "${file.name} (${formatFileSize(file.size)})",
                                ) { downloadJimakuFile(file) }
                            }
                        }
                        is JimakuUiState.Done -> {
                            Text(
                                text = st.message,
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        is JimakuUiState.Error -> {
                            Text(
                                text = st.message,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (storedKey.isNotBlank() && jimakuTitleInput.isNotBlank()) {
                                DialogActionRow(
                                    icon = Icons.Default.Search,
                                    label = "Retry search",
                                ) {
                                    subtitlePreferences.jimakuTitleForAnime(anime?.id).set(jimakuTitleInput)
                                    searchJimakuSubtitles()
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    jimakuDialogOpen = false
                    jimakuState = JimakuUiState.Idle
                }) {
                    Text("Close")
                }
            },
        )
    }

    if (activePanel != Panels.None) {
        DesktopPlayerPanels(
            panelShown = activePanel,
            subtitleCues = subtitleCues,
            activeSubtitleCueIndices = activeSubtitleCueIndices,
            activeSubtitleCueIndex = activeSubtitleCueIndex,
            nearestSubtitleCueIndex = nearestSubtitleCueIndex,
            subtitleListTrack = subtitleListTrack,
            hasSecondarySubtitle = activeSecondarySid != -1,
            subtitleListEmptyReason = subtitleListEmptyReason,
            subtitleListTiming = subtitleListTiming,
            onSelectSubtitleListTrack = { track ->
                subtitleListTrack = track
                refreshSubtitleCues()
            },
            onSelectSubtitleCue = { cueIndex -> selectSubtitleCue(cueIndex) },
            onLookupSubtitleCueWord = { req -> openSubtitleLookup(req) },
            onDismissRequest = { activePanel = Panels.None },
            modifier = Modifier.fillMaxSize(),
        )
    }

    // Keep OcrLookupPopup mounted (matching Android's PlayerSubtitleLookupPopup) so dictionaries
    // warm up as soon as the player opens and the first subtitle click pops up instantly.
    val activeProfile = remember(anime?.id, anime?.source, currentSourceLang) {
        dictionaryPreferences.profileResolver.resolve(
            animeId = anime?.id ?: 0L,
            sourceId = anime?.source ?: 0L,
            sourceLang = currentSourceLang,
        )
    }
    LaunchedEffect(activeProfile) {
        DictionaryNativeWarmup.warm(context)
        withContext(Dispatchers.IO) {
            runCatching {
                dictionaryRepository.warmUp(getDictionaryPaths(context, activeProfile), activeProfile.id)
            }
        }
    }
    val lookup = lookupRequest
    OcrLookupPopup(
        visible = lookup != null,
        lookupString = lookup?.lookupString.orEmpty(),
        fullText = lookup?.fullText.orEmpty(),
        charOffset = lookup?.charOffset ?: 0,
        onDismiss = { closeSubtitleLookup() },
        repository = dictionaryRepository,
        anchorX = lookup?.anchorX ?: 0f,
        anchorY = lookup?.anchorY ?: 0f,
        anchorWidth = lookup?.anchorWidth ?: 0f,
        anchorHeight = lookup?.anchorHeight ?: 0f,
        isVertical = false,
        activeProfile = activeProfile,
        type = "anime",
        mediaInfo = remember(anime?.title, currentEpisode?.name) {
            chimahon.MediaInfo(
                mangaTitle = anime?.title.orEmpty(),
                chapterName = currentEpisode?.name.orEmpty(),
            )
        },
        onRequestScreenshot = { captureScreenshotForAnki() },
        onRequestAnimatedScene = {
            captureAnimatedVideoForAnki(lookup?.cueStartSeconds, lookup?.cueEndSeconds)
        },
        onRequestSentenceAudio = {
            captureSentenceAudioForAnki(lookup?.cueStartSeconds, lookup?.cueEndSeconds)
        },
        onTermMatched = { count, offset ->
            lookupRequest = lookupRequest?.copy(
                matchedCharCount = count,
                matchOffset = offset,
            )
        },
        onContentReadyChange = { ready ->
            if (ready && !useGlRender) {
                runtimeRefs.swingHostWindow?.let { w -> SwingUtilities.invokeLater { requestSkiaRedraw(w) } }
            }
        },
        dismissOnOutsideTap = false,
        usePopup = false,
        // Consume taps inside the popup surface so they never fall through to MpvVideoCanvas underneath.
        modifier = Modifier.pointerInput(Unit) { detectTapGestures {} },
        titleId = anime?.id?.toString(),
    )
    }
}

@Composable
private fun DesktopPlayerPanels(
    panelShown: Panels,
    subtitleCues: ImmutableList<SubtitleCue>,
    activeSubtitleCueIndices: ImmutableSet<Int>,
    activeSubtitleCueIndex: Int?,
    nearestSubtitleCueIndex: Int?,
    subtitleListTrack: SubtitleListTrack,
    hasSecondarySubtitle: Boolean,
    subtitleListEmptyReason: SubtitleListEmptyReason,
    subtitleListTiming: SubtitleListTiming,
    onSelectSubtitleListTrack: (SubtitleListTrack) -> Unit,
    onSelectSubtitleCue: (Int) -> Unit,
    onLookupSubtitleCueWord: (SubtitleLookupRequest) -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (panelShown) {
        Panels.None -> Unit
        Panels.SubtitleSideList -> {
            SubtitleListPanel(
                cues = subtitleCues,
                activeCueIndices = activeSubtitleCueIndices,
                activeCueIndex = activeSubtitleCueIndex,
                nearestCueIndex = nearestSubtitleCueIndex,
                selectedTrack = subtitleListTrack,
                hasSecondaryTrack = hasSecondarySubtitle,
                emptyReason = subtitleListEmptyReason,
                timing = subtitleListTiming,
                onSelectTrack = onSelectSubtitleListTrack,
                onSelectCue = onSelectSubtitleCue,
                onSyncCue = {},
                onLookupWord = onLookupSubtitleCueWord,
                onDismissRequest = onDismissRequest,
                forceSidePanel = true,
                panelAlignment = Alignment.CenterStart,
                modifier = modifier.padding(top = 56.dp, bottom = 104.dp),
            )
        }
        Panels.SubtitleSettings -> {
            Box(
                modifier = modifier.padding(top = 64.dp, end = 20.dp, bottom = 108.dp),
                contentAlignment = Alignment.TopEnd,
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .width(CARDS_MAX_WIDTH)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF141620).copy(alpha = 0.78f))
                            .border(0.5.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Subtitle settings",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                        IconButton(onClick = onDismissRequest) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                        }
                    }
                    SubtitleSettingsTypographyCard()
                    SubtitleSettingsColorsCard()
                    SubtitlesMiscellaneousCard()
                }
            }
        }
        Panels.SubtitleDelay -> {
            val subtitlePreferences = remember { Injekt.get<SubtitlePreferences>() }
            var affectedSubtitle by remember { mutableStateOf(SubtitleDelayType.Primary) }
            var delayMs by remember {
                mutableIntStateOf(((MPVLib.getPropertyDouble("sub-delay") ?: 0.0) * 1000.0).toInt())
            }
            var secondaryDelayMs by remember {
                mutableIntStateOf(((MPVLib.getPropertyDouble("secondary-sub-delay") ?: 0.0) * 1000.0).toInt())
            }
            var subSpeed by remember {
                mutableStateOf((MPVLib.getPropertyDouble("sub-speed") ?: 1.0).toFloat())
            }
            LaunchedEffect(subSpeed) {
                if (subSpeed in 0.1f..10f) MPVLib.setPropertyDouble("sub-speed", subSpeed.toDouble())
            }
            LaunchedEffect(delayMs, secondaryDelayMs, affectedSubtitle) {
                val sec = (if (affectedSubtitle == SubtitleDelayType.Secondary) secondaryDelayMs else delayMs) / 1000.0
                when (affectedSubtitle) {
                    SubtitleDelayType.Primary -> MPVLib.setPropertyDouble("sub-delay", sec)
                    SubtitleDelayType.Secondary -> MPVLib.setPropertyDouble("secondary-sub-delay", sec)
                    SubtitleDelayType.Both -> {
                        MPVLib.setPropertyDouble("sub-delay", sec)
                        MPVLib.setPropertyDouble("secondary-sub-delay", sec)
                    }
                }
            }
            Box(
                modifier = modifier.padding(top = 64.dp, end = 20.dp, bottom = 108.dp),
                contentAlignment = Alignment.BottomEnd,
            ) {
                SubtitleDelayCard(
                    delay = if (affectedSubtitle == SubtitleDelayType.Secondary) secondaryDelayMs else delayMs,
                    onDelayChange = { next ->
                        if (affectedSubtitle == SubtitleDelayType.Secondary) secondaryDelayMs = next else delayMs = next
                    },
                    speed = subSpeed,
                    onSpeedChange = { subSpeed = it },
                    affectedSubtitle = affectedSubtitle,
                    onTypeChange = { affectedSubtitle = it },
                    onApply = {
                        when (affectedSubtitle) {
                            SubtitleDelayType.Primary -> {
                                subtitlePreferences.subtitlesDelay().set(delayMs)
                                subtitlePreferences.subtitlesSpeed().set(subSpeed)
                            }
                            SubtitleDelayType.Secondary -> {
                                subtitlePreferences.subtitlesSecondaryDelay().set(secondaryDelayMs)
                            }
                            SubtitleDelayType.Both -> {
                                subtitlePreferences.subtitlesDelay().set(delayMs)
                                subtitlePreferences.subtitlesSecondaryDelay().set(delayMs)
                            }
                        }
                    },
                    onReset = {
                        when (affectedSubtitle) {
                            SubtitleDelayType.Primary -> {
                                delayMs = 0
                                subSpeed = 1f
                            }
                            SubtitleDelayType.Secondary -> secondaryDelayMs = 0
                            SubtitleDelayType.Both -> {
                                delayMs = 0
                                secondaryDelayMs = 0
                            }
                        }
                    },
                    onClose = onDismissRequest,
                )
            }
        }
        Panels.AudioDelay -> {
            val audioPreferences = remember { Injekt.get<AudioPreferences>() }
            var delayMs by remember {
                mutableIntStateOf(((MPVLib.getPropertyDouble("audio-delay") ?: 0.0) * 1000.0).toInt())
            }
            LaunchedEffect(delayMs) {
                MPVLib.setPropertyDouble("audio-delay", delayMs / 1000.0)
            }
            Box(
                modifier = modifier.padding(top = 64.dp, end = 20.dp, bottom = 108.dp),
                contentAlignment = Alignment.BottomEnd,
            ) {
                DelayCard(
                    delay = delayMs,
                    onDelayChange = { delayMs = it },
                    onApply = { audioPreferences.audioDelay().set(delayMs) },
                    onReset = { delayMs = 0 },
                    title = { AudioDelayCardTitle(onClose = onDismissRequest) },
                    delayType = DelayType.Audio,
                )
            }
        }
        Panels.VideoFilters -> {
            Box(
                modifier = modifier.padding(top = 64.dp, end = 20.dp, bottom = 108.dp),
                contentAlignment = Alignment.BottomEnd,
            ) {
                FiltersCard(onClose = onDismissRequest)
            }
        }
        Panels.SubtitleRegex -> Unit
    }
}

@Composable
private fun PlayerSeekBar(
    timePosProvider: () -> Double,
    duration: Double,
    isSeeking: Boolean,
    sliderPos: Double,
    onValueChange: (Double) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    val shownPos = if (isSeeking) sliderPos else timePosProvider()
    val maxDur = duration.coerceAtLeast(1.0)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formatTime(shownPos),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.width(56.dp),
        )
        Slider(
            value = shownPos.toFloat().coerceIn(0f, maxDur.toFloat()),
            onValueChange = { onValueChange(it.toDouble()) },
            onValueChangeFinished = onValueChangeFinished,
            valueRange = 0f..maxDur.toFloat(),
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = Color(0xFF3B3B47),
            ),
        )
        Text(
            text = formatTime(duration),
            color = Color(0xFFB9BCC8),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.End,
            modifier = Modifier.width(56.dp),
        )
    }
}

@Composable
private fun PlayerOverlayDialog(
    title: String,
    onDismissRequest: () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismissRequest,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 340.dp, max = 520.dp)
                .padding(24.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF161822).copy(alpha = 0.84f))
                .border(0.5.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(20.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
            )
            Spacer(Modifier.height(14.dp))
            text()
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                confirmButton()
            }
        }
    }
}

private fun syncDesktopDisplayMetrics(context: android.content.Context, w: Int, h: Int) {
    if (w <= 0 || h <= 0) return
    val sync: (android.content.res.Resources) -> Unit = { res ->
        val m = res.displayMetrics
        if (m.widthPixels != w || m.heightPixels != h) {
            m.widthPixels = w
            m.heightPixels = h
            res.configuration.apply {
                orientation = if (w > h) {
                    android.content.res.Configuration.ORIENTATION_LANDSCAPE
                } else {
                    android.content.res.Configuration.ORIENTATION_PORTRAIT
                }
                screenWidthDp = (w / m.density).toInt()
                screenHeightDp = (h / m.density).toInt()
                smallestScreenWidthDp = minOf(screenWidthDp, screenHeightDp)
            }
        }
    }
    runCatching {
        context.resources?.let(sync)
        sync(android.content.res.Resources.getSystem())
    }
}

private fun requestSkiaRedraw(root: java.awt.Container) {
    val queue = ArrayDeque<java.awt.Component>()
    queue.add(root)
    while (queue.isNotEmpty()) {
        val c = queue.removeFirst()
        if (c is org.jetbrains.skiko.SkiaLayer) {
            c.needRender()
        }
        if (c is java.awt.Container) {
            for (child in c.components) queue.add(child)
        }
    }
    root.repaint()
}

private fun formatTime(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0L)
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

private fun trimSpeed(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()

@Composable
private fun PlayerIconButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    size: Dp,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (enabled) Color.White else Color(0xFF555762),
            modifier = Modifier.size(size),
        )
    }
}

@Composable
private fun DialogChoiceRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DialogActionRow(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun JimakuStatusRow(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = text,
            color = Color(0xFFD0D2DC),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun formatFileSize(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }
}
