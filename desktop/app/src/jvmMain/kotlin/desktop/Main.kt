package desktop

import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.LocalSystemTheme
import androidx.compose.ui.SystemTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.NavigatorDisposeBehavior
import chimahon.novel.ui.reader.NovelReaderActivity
import desktop.manga.DesktopMangaScreen
import desktop.oauth.DesktopOAuthLoopback
import desktop.player.DesktopPlayerVoyagerScreen
import desktop.reader.DesktopNovelVoyagerScreen
import desktop.reader.DesktopReaderVoyagerScreen
import desktopand.ResourceTable
import desktopand.ToastHooks
import eu.kanade.presentation.theme.TachiyomiTheme
import eu.kanade.presentation.util.DefaultNavigatorScreenTransition
import eu.kanade.presentation.util.DesktopUiOverrides
import eu.kanade.presentation.util.LocalDesktopUiOverrides
import tachiyomi.presentation.core.util.LayoutTokens
import tachiyomi.presentation.core.util.LocalIsDesktop
import tachiyomi.presentation.core.util.LocalLayoutTokens
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.domain.ui.model.ThemeMode
import eu.kanade.tachiyomi.ui.browse.extension.ExtensionsScreen
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceScreen
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.ui.more.OnboardingScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import tachiyomi.domain.source.interactor.GetRemoteManga
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Shared live window title updated by active desktop screens (e.g. reader). */
object DesktopWindowTitle {
    var title by mutableStateOf("Chimahon")

    fun reset() {
        title = "Chimahon"
    }
}

/**
 * Desktop entry point: boots the real Chimahon dependency graph and hosts the
 * real app screens in the app's own theme.
 *
 * Optional route arguments are used for verification screenshots:
 * `extensions`, `source:<sourceId>`, `manga:<mangaId>`, `favorite:<mangaId>`,
 * `reader:<mangaId>:<chapterId>`.
 */
fun main(args: Array<String>) {
    // Patch R id fields before moko's MR.strings initializes (R jars ship zero ids).
    ResourceTable.warm()
    val startExtensions = args.firstOrNull() == "extensions"
    val startOmakase = args.firstOrNull() == "omakase"
    val startSourceId = args.firstOrNull()?.removePrefix("source:")?.toLongOrNull()
    val startMangaId = args.firstOrNull()?.removePrefix("manga:")?.toLongOrNull()
    val favoriteMangaId = args.firstOrNull()?.removePrefix("favorite:")?.toLongOrNull()
    val initialReaderRoute = args.firstOrNull()?.removePrefix("reader:")?.split(":")?.mapNotNull { it.toLongOrNull() }
        ?.takeIf { it.size == 2 }?.let { it[0] to it[1] }
    val initialNovelDir = args.firstOrNull()?.takeIf { it.startsWith("noveldir:") }?.removePrefix("noveldir:")
    val initialVideoUrl = args.firstOrNull()?.takeIf { it.startsWith("video:") }?.removePrefix("video:")
    // First launch on the default route: choose the Chimahon folder here,
    // before anything is created, so internal and normal files are born in
    // it. No migration is ever needed (or performed).
    if (!startExtensions && !startOmakase && startSourceId == null && startMangaId == null && favoriteMangaId == null && initialReaderRoute == null && initialNovelDir == null && initialVideoUrl == null) {
        chooseChimahonRoot()
    }
    val app = bootDesktop()
    val uiScaleOverride = resolveDesktopUiScaleOverride()
    if (uiScaleOverride != null) {
        val dm = app.resources.displayMetrics
        dm.density = uiScaleOverride
        dm.scaledDensity = uiScaleOverride
        dm.densityDpi = kotlin.math.round(160f * uiScaleOverride).toInt()
        dm.xdpi = dm.densityDpi.toFloat()
        dm.ydpi = dm.densityDpi.toFloat()
        System.err.println("[desktop] HiDPI UI scale override: ${uiScaleOverride}x")
    }
    val dictPrefs = Injekt.get<eu.kanade.tachiyomi.ui.dictionary.DictionaryPreferences>()
    if (!dictPrefs.popupWidth().isSet()) dictPrefs.popupWidth().set(400)
    if (!dictPrefs.popupHeight().isSet()) dictPrefs.popupHeight().set(420)
    val subPrefs = Injekt.get<eu.kanade.tachiyomi.ui.player.settings.SubtitlePreferences>()
    if (!subPrefs.subtitleFontSize().isSet()) subPrefs.subtitleFontSize().set(24)
    val readerPrefs = Injekt.get<eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences>()
    if (!readerPrefs.desktopCursorPanMode().isSet()) readerPrefs.desktopCursorPanMode().set(true)
    if (favoriteMangaId != null) {
        // Same interactor the Add-to-library button calls.
        runBlocking {
            Injekt.get<eu.kanade.domain.manga.interactor.UpdateManga>()
                .awaitUpdateFavorite(favoriteMangaId, true)
        }
    }
    application {
        val awtScale = currentAwtDisplayScale()
        val windowScaleFactor = if (uiScaleOverride != null && awtScale <= 1.05f) uiScaleOverride else 1f
        val windowPrefs = remember { app.getSharedPreferences("desktop_window", 0) }
        val savedWidth = remember {
            windowPrefs.getFloat("width_dp", 1100f * windowScaleFactor).coerceIn(640f, 3840f)
        }
        val savedHeight = remember {
            windowPrefs.getFloat("height_dp", 800f * windowScaleFactor).coerceIn(480f, 2160f)
        }
        val savedPlacement = remember {
            when (windowPrefs.getString("placement", "floating")) {
                "maximized" -> WindowPlacement.Maximized
                else -> WindowPlacement.Floating
            }
        }
        val windowState = rememberWindowState(
            placement = savedPlacement,
            width = savedWidth.dp,
            height = savedHeight.dp,
        )
        LaunchedEffect(windowState.size, windowState.placement) {
            delay(400)
            val placementName = when (windowState.placement) {
                WindowPlacement.Maximized -> "maximized"
                WindowPlacement.Fullscreen -> return@LaunchedEffect
                WindowPlacement.Floating -> "floating"
            }
            windowPrefs.edit()
                .putString("placement", placementName)
                .apply {
                    if (windowState.placement == WindowPlacement.Floating) {
                        val w = windowState.size.width.value
                        val h = windowState.size.height.value
                        if (w >= 640f && h >= 480f) {
                            putFloat("width_dp", w)
                            putFloat("height_dp", h)
                        }
                    }
                }
                .apply()
        }
        var x11Fullscreen by remember { mutableStateOf(false) }
        var hostWindowRef by remember { mutableStateOf<java.awt.Window?>(null) }
        val isWindowFullscreen: () -> Boolean = {
            x11Fullscreen || windowState.placement == WindowPlacement.Fullscreen
        }
        val toggleFullscreen = {
            val hostWin = hostWindowRef
            val next = !isWindowFullscreen()
            val handledByX11 = if (hostWin != null && desktop.player.MpvRenderBridge.isAvailable) {
                val xid = desktop.player.DesktopNativeWindow.getWindowHandle(hostWin)
                if (xid != 0L) {
                    desktop.player.MpvRenderBridge.nativeSetX11Fullscreen(xid, next)
                } else {
                    false
                }
            } else {
                false
            }
            if (handledByX11) {
                x11Fullscreen = next
            } else {
                x11Fullscreen = false
                windowState.placement = if (next) {
                    WindowPlacement.Fullscreen
                } else {
                    WindowPlacement.Floating
                }
            }
        }
        Window(
            onCloseRequest = ::exitApplication,
            title = DesktopWindowTitle.title,
            state = windowState,
        ) {
            LaunchedEffect(window) {
                hostWindowRef = window
                runCatching {
                    System.err.println("[desktop] Skiko renderApi=${window.renderApi}")
                }
            }
            val baseDensity = LocalDensity.current
            val effectiveDensity = if (uiScaleOverride != null && (baseDensity.density <= 1.05f || hasExplicitUiScaleOverride())) {
                Density(density = uiScaleOverride, fontScale = baseDensity.fontScale)
            } else {
                baseDensity
            }
            CompositionLocalProvider(LocalDensity provides effectiveDensity) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
            val liveConfig = remember(maxWidth, maxHeight, effectiveDensity) {
                val pxW = kotlin.math.round(maxWidth.value * effectiveDensity.density).toInt().coerceAtLeast(1)
                val pxH = kotlin.math.round(maxHeight.value * effectiveDensity.density).toInt().coerceAtLeast(1)
                val dpi = kotlin.math.round(160f * effectiveDensity.density).toInt()
                val syncRes: (android.content.res.Resources) -> Unit = { res ->
                    res.displayMetrics.apply {
                        widthPixels = pxW
                        heightPixels = pxH
                        density = effectiveDensity.density
                        scaledDensity = effectiveDensity.density * effectiveDensity.fontScale
                        densityDpi = dpi
                        xdpi = dpi.toFloat()
                        ydpi = dpi.toFloat()
                    }
                    res.configuration.apply {
                        screenWidthDp = maxWidth.value.toInt().coerceAtLeast(1)
                        screenHeightDp = maxHeight.value.toInt().coerceAtLeast(1)
                        smallestScreenWidthDp = minOf(screenWidthDp, screenHeightDp)
                        densityDpi = dpi
                        orientation = if (maxWidth > maxHeight) {
                            android.content.res.Configuration.ORIENTATION_LANDSCAPE
                        } else {
                            android.content.res.Configuration.ORIENTATION_PORTRAIT
                        }
                    }
                }
                syncRes(app.resources)
                syncRes(android.content.res.Resources.getSystem())
                android.content.res.Configuration().apply {
                    screenWidthDp = maxWidth.value.toInt().coerceAtLeast(1)
                    screenHeightDp = maxHeight.value.toInt().coerceAtLeast(1)
                    smallestScreenWidthDp = minOf(screenWidthDp, screenHeightDp)
                    densityDpi = dpi
                    orientation = if (maxWidth > maxHeight) {
                        android.content.res.Configuration.ORIENTATION_LANDSCAPE
                    } else {
                        android.content.res.Configuration.ORIENTATION_PORTRAIT
                    }
                }
            }
            CompositionLocalProvider(
                LocalContext provides app,
                LocalView provides View(app),
                LocalResources provides app.resources,
                LocalConfiguration provides liveConfig,
            ) {
                val navigationEventOwner = rememberNavigationEventDispatcherOwner(parent = null)
                CompositionLocalProvider(
                    LocalNavigationEventDispatcherOwner provides navigationEventOwner,
                    // Desktop mouse targets: drop Material3's 48dp phone minimum
                    // a little, without touching density/font rasterization.
                    LocalMinimumInteractiveComponentSize provides 40.dp,
                    LocalIsDesktop provides true,
                    LocalLayoutTokens provides LayoutTokens(
                        chapterRowVerticalPadding = 6.dp,
                        chapterRowHorizontalPadding = 16.dp,
                        singleLineChapterRow = true,
                        inlineDescriptionCaret = true,
                        compactMenus = true,
                    ),
                    LocalDesktopUiOverrides provides DesktopUiOverrides(
                        mangaScreen = { params -> DesktopMangaScreen(params) },
                    ),
                ) {
                    val uiPreferences = remember { Injekt.get<UiPreferences>() }
                    val themeMode by uiPreferences.themeMode().collectAsState()
                    val appTheme by uiPreferences.appTheme().collectAsState()
                    val isAmoled by uiPreferences.themeDarkAmoled().collectAsState()
                    val customColor by uiPreferences.colorTheme().collectAsState()
                    val customStyle by uiPreferences.customThemeStyle().collectAsState()
                    @OptIn(InternalComposeUiApi::class)
                    val resolvedSystemTheme = when (themeMode) {
                        ThemeMode.LIGHT -> SystemTheme.Light
                        ThemeMode.DARK -> SystemTheme.Dark
                        ThemeMode.SYSTEM -> LocalSystemTheme.current
                    }
                    @OptIn(InternalComposeUiApi::class)
                    CompositionLocalProvider(LocalSystemTheme provides resolvedSystemTheme) {
                    key(themeMode, appTheme, isAmoled, customColor, customStyle) {
                        TachiyomiTheme(appTheme = appTheme, amoled = isAmoled) {
                        DisposableEffect(Unit) {
                            desktop.input.DesktopKeyRouting.install()
                            onDispose {
                                desktop.input.DesktopKeyRouting.uninstall()
                            }
                        }
                        Navigator(
                            screen = when {
                                initialReaderRoute != null -> DesktopReaderVoyagerScreen(
                                    initialReaderRoute.first,
                                    initialReaderRoute.second,
                                    onToggleFullscreen = toggleFullscreen,
                                    onExitAtRoot = { exitApplication() },
                                )
                                initialNovelDir != null -> DesktopNovelVoyagerScreen(
                                    bookDir = initialNovelDir,
                                    onExitAtRoot = { exitApplication() },
                                )
                                initialVideoUrl != null -> DesktopPlayerVoyagerScreen(
                                    standaloneUrl = initialVideoUrl,
                                    onToggleFullscreen = toggleFullscreen,
                                    isFullscreenProvider = isWindowFullscreen,
                                    onExitAtRoot = { exitApplication() },
                                )
                                startExtensions -> ExtensionsScreen()
                                startOmakase -> eu.kanade.presentation.more.settings.screen.HoshiOmakaseScreen
                                startMangaId != null -> MangaScreen(startMangaId, true)
                                favoriteMangaId != null -> MangaScreen(favoriteMangaId, true)
                                startSourceId != null -> BrowseSourceScreen(startSourceId, GetRemoteManga.QUERY_POPULAR)
                                else -> HomeScreen
                            },
                            disposeBehavior = NavigatorDisposeBehavior(
                                disposeNestedNavigators = false,
                                disposeSteps = true,
                            ),
                        ) { navigator ->
                            // Global desktop shortcuts active outside the reader too:
                            // F11 toggles fullscreen anywhere; Alt+Left navigates back.
                            DisposableEffect(navigator) {
                                desktop.input.DesktopReaderInput.globalKeyHandler = { key ->
                                    when (key) {
                                        Key.F11 -> {
                                            toggleFullscreen()
                                            true
                                        }
                                        Key.Back -> {
                                            if (navigator.canPop) {
                                                navigator.pop()
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        else -> false
                                    }
                                }
                                onDispose {
                                    desktop.input.DesktopReaderInput.globalKeyHandler = null
                                }
                            }
                            // Upstream code opens readers via ReaderActivity/NovelReaderActivity
                            // + startActivity; push a Voyager screen so exit pops back cleanly.
                            DisposableEffect(navigator) {
                                desktopand.ActivityStarter.setHandler { intent ->
                                    // OAuth browser launches (Drive/tracker sign-in):
                                    // loopback callback instead of a deep link.
                                    if (DesktopOAuthLoopback.tryHandle(app, intent)) {
                                        return@setHandler
                                    }
                                    val mangaId = intent.getLongExtra("manga", -1L)
                                    val chapterId = intent.getLongExtra("chapter", -1L)
                                    val bookDir = intent.getStringExtra(NovelReaderActivity.EXTRA_BOOK_DIR)
                                    val animeId = intent.getLongExtra("animeId", -1L)
                                    val episodeId = intent.getLongExtra("episodeId", -1L)
                                    val standaloneUrl = intent.getStringExtra("standaloneVideoUrl")
                                        ?.takeIf { it.isNotBlank() }
                                        ?: intent.dataString?.takeIf {
                                            intent.getBooleanExtra("standaloneVideo", false) ||
                                                intent.component?.className?.endsWith(".PlayerActivity") == true
                                        }
                                    if (animeId >= 0 && episodeId >= 0) {
                                        val hostIndex = intent.getIntExtra("hostIndex", -1).takeIf { it >= 0 }
                                        val vidIndex = intent.getIntExtra("vidIndex", -1).takeIf { it >= 0 }
                                        val hostListJson = intent.getStringExtra("hostList")
                                        val top = navigator.lastItem
                                        if (top !is DesktopPlayerVoyagerScreen ||
                                            top.animeId != animeId || top.episodeId != episodeId
                                        ) {
                                            navigator.push(
                                                DesktopPlayerVoyagerScreen(
                                                    animeId = animeId,
                                                    episodeId = episodeId,
                                                    hostListJson = hostListJson,
                                                    hostIndex = hostIndex,
                                                    vidIndex = vidIndex,
                                                    onToggleFullscreen = toggleFullscreen,
                                                    isFullscreenProvider = isWindowFullscreen,
                                                ),
                                            )
                                        }
                                    } else if (!standaloneUrl.isNullOrBlank()) {
                                        val title = intent.getStringExtra("standaloneVideoTitle")
                                        val top = navigator.lastItem
                                        if (top !is DesktopPlayerVoyagerScreen || top.standaloneUrl != standaloneUrl) {
                                            navigator.push(
                                                DesktopPlayerVoyagerScreen(
                                                    standaloneUrl = standaloneUrl,
                                                    standaloneTitle = title,
                                                    onToggleFullscreen = toggleFullscreen,
                                                    isFullscreenProvider = isWindowFullscreen,
                                                ),
                                            )
                                        }
                                    } else if (mangaId >= 0 && chapterId >= 0) {
                                        val top = navigator.lastItem
                                        if (top !is DesktopReaderVoyagerScreen ||
                                            top.mangaId != mangaId || top.chapterId != chapterId
                                        ) {
                                            navigator.push(
                                                DesktopReaderVoyagerScreen(
                                                    mangaId = mangaId,
                                                    chapterId = chapterId,
                                                    onToggleFullscreen = toggleFullscreen,
                                                ),
                                            )
                                        }
                                    } else if (!bookDir.isNullOrBlank()) {
                                        val novelId = intent.getLongExtra(NovelReaderActivity.EXTRA_NOVEL_ID, -1L)
                                            .takeIf { it >= 0L }
                                        val chapterIndex = intent.getIntExtra(NovelReaderActivity.EXTRA_CHAPTER_INDEX, -1)
                                            .takeIf { it >= 0 }
                                        val top = navigator.lastItem
                                        if (top !is DesktopNovelVoyagerScreen ||
                                            top.bookDir != bookDir ||
                                            top.novelId != novelId ||
                                            top.chapterIndex != chapterIndex
                                        ) {
                                            navigator.push(DesktopNovelVoyagerScreen(bookDir, novelId, chapterIndex))
                                        }
                                    } else if (
                                        intent.action == android.content.Intent.ACTION_VIEW &&
                                        intent.dataString?.let { it.startsWith("http://") || it.startsWith("https://") } == true
                                    ) {
                                        val url = intent.dataString!!
                                        runCatching {
                                            if (java.awt.Desktop.isDesktopSupported() &&
                                                java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)
                                            ) {
                                                java.awt.Desktop.getDesktop().browse(java.net.URI(url))
                                            } else {
                                                ProcessBuilder("xdg-open", url).start()
                                            }
                                        }
                                    }
                                }
                                onDispose {
                                    desktopand.ActivityStarter.setHandler(null)
                                }
                            }
                            // First installs only: mirror upstream
                            // MainActivity.ShowOnboarding() so the storage
                            // folder can be picked before anything else.
                            // Verification routes skip the gate.
                            if (!startExtensions && !startOmakase && startMangaId == null && favoriteMangaId == null && startSourceId == null && initialReaderRoute == null && initialNovelDir == null && initialVideoUrl == null) {
                                ShowDesktopOnboarding(navigator)
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(navigator) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Final)
                                                val change = event.changes.firstOrNull() ?: continue
                                                if (
                                                    event.type == PointerEventType.Press &&
                                                    !change.isConsumed &&
                                                    (event.button == PointerButton.Back || event.buttons.isBackPressed) &&
                                                    navigator.canPop
                                                ) {
                                                    navigator.pop()
                                                    change.consume()
                                                }
                                            }
                                        }
                                    },
                            ) {
                                DefaultNavigatorScreenTransition(navigator, Modifier.fillMaxSize())
                                DesktopToastOverlay(modifier = Modifier.align(Alignment.BottomCenter))
                            }
                        }
                        }
                    }
                    }
                }
            }
            }
            }
        }
    }
}

private fun hasExplicitUiScaleOverride(): Boolean =
    !System.getProperty("chimahon.uiScale").isNullOrBlank() ||
        !System.getenv("CHIMAHON_UI_SCALE").isNullOrBlank()

private fun currentAwtDisplayScale(): Float = runCatching {
    val scale = java.awt.GraphicsEnvironment
        .getLocalGraphicsEnvironment()
        .defaultScreenDevice
        .defaultConfiguration
        .defaultTransform
        .scaleX
        .toFloat()
    if (scale > 0f) scale else 1f
}.getOrDefault(1f)

/**
 * Resolves a HiDPI UI scale factor when running on Linux Wayland under XWayland
 * (e.g. xwayland-satellite on Niri/Hyprland/Sway) where Java2D reports scale=1.0
 * on physical 4K screens and OpenJDK X11 ignores fractional sun.java2d.uiScale.
 */
private fun resolveDesktopUiScaleOverride(): Float? {
    val explicit = (System.getProperty("chimahon.uiScale") ?: System.getenv("CHIMAHON_UI_SCALE"))
        ?.trim()
        ?.toFloatOrNull()
        ?.takeIf { it in 0.5f..4.0f }
    if (explicit != null) return explicit

    val isLinux = System.getProperty("os.name").orEmpty().lowercase().contains("linux")
    if (!isLinux) return null
    if (System.getenv("WAYLAND_DISPLAY").isNullOrBlank()) return null
    if (currentAwtDisplayScale() > 1.05f) return null

    // 1. Niri Wayland compositor: read active output's logical fractional scale.
    if (!System.getenv("NIRI_SOCKET").isNullOrBlank()) {
        readCommandOutput("niri", "msg", "-j", "focused-output")?.let { json ->
            Regex("\"logical\"\\s*:\\s*\\{[^}]*\"scale\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)")
                .find(json)
                ?.groupValues
                ?.getOrNull(1)
                ?.toFloatOrNull()
                ?.takeIf { it in 1.05f..4.0f }
                ?.let { return it }
        }
    }

    // 2. Hyprland compositor: read focused monitor's scale.
    if (!System.getenv("HYPRLAND_INSTANCE_SIGNATURE").isNullOrBlank()) {
        readCommandOutput("hyprctl", "monitors", "-j")?.let { json ->
            Regex("\"focused\"\\s*:\\s*true[^{}]*\"scale\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)|\"scale\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)[^{}]*\"focused\"\\s*:\\s*true")
                .find(json)
                ?.let { m -> (m.groupValues[1].ifEmpty { m.groupValues[2] }).toFloatOrNull() }
                ?.takeIf { it in 1.05f..4.0f }
                ?.let { return it }
        }
    }

    // 3. Standard desktop scale env vars.
    for (env in listOf("QT_SCALE_FACTOR", "GDK_SCALE")) {
        System.getenv(env)?.trim()?.toFloatOrNull()?.takeIf { it in 1.05f..4.0f }?.let { return it }
    }
    return null
}

private fun readCommandOutput(vararg cmd: String): String? = runCatching {
    val proc = ProcessBuilder(*cmd).redirectErrorStream(false).start()
    val finished = proc.waitFor(1_000, java.util.concurrent.TimeUnit.MILLISECONDS)
    if (!finished) {
        proc.destroyForcibly()
        return@runCatching null
    }
    if (proc.exitValue() != 0) return@runCatching null
    proc.inputStream.bufferedReader().use { it.readText() }
}.getOrNull()

/**
 * Resolves the single Chimahon root folder before any app state is created.
 * An explicit `-Dchimahon.root` (tests/launcher) wins; otherwise a tiny
 * pointer file (`~/.chimahon-desktop/chimahon.properties`, the only file in
 * the bootstrap dir) remembers the first-launch choice. With neither, the
 * user picks the folder here in a chooser (default `~/Chimahon`); headless
 * runs take the default. Cancel also takes the default so first launch is
 * never blocked. Sets the `chimahon.root` system property that
 * `android.os.Environment` and `android.content.Context` both derive from.
 */
private fun chooseChimahonRoot() {
    if (System.getProperty("chimahon.root") != null || System.getProperty("chimahon.dataDir") != null) {
        return
    }
    val home = java.io.File(System.getProperty("user.home"))
    val bootstrapDir = java.io.File(home, ".chimahon-desktop")
    val pointer = java.io.File(bootstrapDir, "chimahon.properties")
    if (pointer.isFile) {
        try {
            val props = java.util.Properties()
            pointer.inputStream().use { props.load(it) }
            val saved = props.getProperty("root")?.takeIf { it.isNotBlank() }
            if (saved != null) {
                System.setProperty("chimahon.root", saved)
                System.err.println("[desktop] chimahon root (saved): $saved")
                return
            }
        } catch (t: Throwable) {
            System.err.println("[desktop] chimahon root pointer unreadable, re-choosing: $t")
        }
    }
    var chosen = java.io.File(home, "Chimahon")
    if (!java.awt.GraphicsEnvironment.isHeadless()) {
        val picked = desktop.util.NativeFileDialogs.pickFolder(
            title = "Choose Chimahon folder",
            initialDir = chosen.takeIf { it.isDirectory } ?: home,
        )
        if (picked != null) {
            chosen = picked
        }
    }
    chosen.mkdirs()
    bootstrapDir.mkdirs()
    try {
        val props = java.util.Properties()
        props.setProperty("root", chosen.absolutePath)
        pointer.outputStream().use { props.store(it, "chimahon-desktop") }
    } catch (t: Throwable) {
        System.err.println("[desktop] chimahon root pointer write failed (folder still applies this run): $t")
    }
    System.setProperty("chimahon.root", chosen.absolutePath)
    System.err.println("[desktop] chimahon root: ${chosen.absolutePath}")
}

/** Desktop equivalent of upstream `MainActivity.ShowOnboarding()`. */
@Composable
private fun ShowDesktopOnboarding(navigator: Navigator) {
    val basePreferences = remember { Injekt.get<BasePreferences>() }
    val shown by basePreferences.shownOnboardingFlow().collectAsState()
    LaunchedEffect(shown) {
        if (!shown && navigator.lastItem !is OnboardingScreen) {
            navigator.push(OnboardingScreen())
        }
    }
}

@Composable
private fun DesktopToastOverlay(modifier: Modifier = Modifier) {
    var toastState by remember { mutableStateOf<Pair<Long, String>?>(null) }
    DisposableEffect(Unit) {
        var seq = 0L
        ToastHooks.setListener { msg ->
            seq += 1L
            toastState = seq to msg
        }
        onDispose {
            ToastHooks.setListener(null)
        }
    }
    LaunchedEffect(toastState?.first) {
        val current = toastState ?: return@LaunchedEffect
        delay(2_600)
        if (toastState?.first == current.first) {
            toastState = null
        }
    }
    AnimatedVisibility(
        visible = toastState != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier.padding(bottom = 28.dp, start = 24.dp, end = 24.dp),
    ) {
        val message = toastState?.second.orEmpty()
        Surface(
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 6.dp,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
}
