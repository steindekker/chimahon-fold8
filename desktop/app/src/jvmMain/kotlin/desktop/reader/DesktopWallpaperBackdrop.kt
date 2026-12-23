package desktop.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Desktop reader background modes backed by the user's current OS desktop wallpaper.
 * Manga always stays at 100% viewport height; zero glow or artificial overlays.
 */
enum class DesktopWallpaperMode(val key: String, val label: String) {
    WALLPAPER("wallpaper", "Desktop Wallpaper"),
    WALLPAPER_DIM("wallpaper_dim", "Desktop Wallpaper (Dim)"),
    WALLPAPER_BLUR("wallpaper_blur", "Desktop Wallpaper (Soft)"),
    OFF("off", "Black"),
    ;

    fun next(): DesktopWallpaperMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromKey(key: String?): DesktopWallpaperMode =
            entries.firstOrNull { it.key == key } ?: WALLPAPER
    }
}

@Composable
fun DesktopWallpaperBackdrop(
    mode: DesktopWallpaperMode,
    modifier: Modifier = Modifier,
) {
    if (mode == DesktopWallpaperMode.OFF) {
        Box(modifier.fillMaxSize().background(Color.Black))
        return
    }

    var wallpaperBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(mode) {
        wallpaperBitmap = withContext(Dispatchers.IO) {
            DesktopWallpaperResolver.loadCurrentWallpaper()
        }
    }

    Box(modifier.fillMaxSize().background(Color.Black)) {
        val bmp = wallpaperBitmap
        if (bmp != null) {
            val blurRadius = when (mode) {
                DesktopWallpaperMode.WALLPAPER -> 3.dp
                DesktopWallpaperMode.WALLPAPER_DIM -> 3.dp
                DesktopWallpaperMode.WALLPAPER_BLUR -> 14.dp
                DesktopWallpaperMode.OFF -> 0.dp
            }
            val imageModifier = if (blurRadius > 0.dp) {
                Modifier.fillMaxSize().blur(blurRadius)
            } else {
                Modifier.fillMaxSize()
            }
            Image(
                bitmap = bmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                modifier = imageModifier,
            )
            val scrimAlpha = when (mode) {
                DesktopWallpaperMode.WALLPAPER -> 0.65f
                DesktopWallpaperMode.WALLPAPER_DIM -> 0.80f
                DesktopWallpaperMode.WALLPAPER_BLUR -> 0.60f
                DesktopWallpaperMode.OFF -> 1f
            }
            if (scrimAlpha > 0f) {
                Canvas(Modifier.fillMaxSize()) {
                    drawRect(Color.Black.copy(alpha = scrimAlpha))
                }
            }
        }
    }
}

/**
 * Resolves and caches the user's active desktop wallpaper across Linux (Ryoku, swww/awww,
 * Hyprpaper, GNOME, KDE), macOS, and Windows. Re-decodes automatically if the file changes.
 */
internal object DesktopWallpaperResolver {
    private var cachedPath: String? = null
    private var cachedMtime: Long = -1L
    private var cachedBitmap: ImageBitmap? = null

    @Synchronized
    fun loadCurrentWallpaper(): ImageBitmap? {
        val file = resolveWallpaperFile() ?: return null
        val path = file.absolutePath
        val mtime = file.lastModified()
        if (path == cachedPath && mtime == cachedMtime && cachedBitmap != null) {
            return cachedBitmap
        }
        val decoded = runCatching {
            val bytes = file.readBytes()
            val skiaImage = org.jetbrains.skia.Image.makeFromEncoded(bytes)
            try {
                skiaImage.toComposeImageBitmap()
            } finally {
                skiaImage.close()
            }
        }.getOrNull() ?: return cachedBitmap

        cachedPath = path
        cachedMtime = mtime
        cachedBitmap = decoded
        return decoded
    }

    private fun resolveWallpaperFile(): File? {
        val home = System.getProperty("user.home")?.takeIf { it.isNotBlank() }?.let(::File) ?: return null
        val os = System.getProperty("os.name").orEmpty().lowercase()

        if (os.contains("linux")) {
            // 1. Ryoku desktop state (~/.local/state/ryoku/stage-walls.json -> "current")
            readJsonStringField(File(home, ".local/state/ryoku/stage-walls.json"), "current")
                ?.let { resolvePath(home, it) }
                ?.let { return it }

            // 2. Ryoku shell config (~/.config/ryoku/shell.json -> "wallpaperPath")
            readJsonStringField(File(home, ".config/ryoku/shell.json"), "wallpaperPath")
                ?.let { resolvePath(home, it) }
                ?.let { return it }

            // 3. swww / awww query (Wayland wallpaper daemons)
            for (cmd in listOf("swww", "awww")) {
                runCommand(cmd, "query")?.let { out ->
                    Regex("image:\\s*(.+)").find(out)?.groupValues?.getOrNull(1)?.trim()
                        ?.let { resolvePath(home, it) }
                        ?.let { return it }
                }
            }

            // 4. Hyprpaper config (~/.config/hypr/hyprpaper.conf)
            val hyprpaper = File(home, ".config/hypr/hyprpaper.conf")
            if (hyprpaper.isFile) {
                runCatching { hyprpaper.readLines() }.getOrDefault(emptyList()).forEach { line ->
                    val trimmed = line.trim()
                    if (trimmed.startsWith("wallpaper") && trimmed.contains(",")) {
                        val candidate = trimmed.substringAfter(",").trim()
                        resolvePath(home, candidate)?.let { return it }
                    }
                }
            }

            // 5. GNOME / GTK desktop background via gsettings
            for (key in listOf("picture-uri-dark", "picture-uri")) {
                runCommand("gsettings", "get", "org.gnome.desktop.background", key)
                    ?.trim()
                    ?.trim('\'', '"')
                    ?.let { resolvePath(home, it) }
                    ?.let { return it }
            }

            // 6. KDE Plasma desktop wallpaper config
            val plasma = File(home, ".config/plasma-org.kde.plasma.desktop-appletsrc")
            if (plasma.isFile) {
                runCatching { plasma.readLines() }.getOrDefault(emptyList()).forEach { line ->
                    val trimmed = line.trim()
                    if (trimmed.startsWith("Image=")) {
                        resolvePath(home, trimmed.removePrefix("Image=").trim())?.let { return it }
                    }
                }
            }
        } else if (os.contains("mac")) {
            runCommand("osascript", "-e", "tell application \"Finder\" to get POSIX path of (get desktop picture as alias)")
                ?.trim()
                ?.let { resolvePath(home, it) }
                ?.let { return it }
        } else if (os.contains("win")) {
            runCommand("reg", "query", "HKCU\\Control Panel\\Desktop", "/v", "WallPaper")
                ?.let { out ->
                    Regex("WallPaper\\s+REG_SZ\\s+(.+)").find(out)?.groupValues?.getOrNull(1)?.trim()
                        ?.let { resolvePath(home, it) }
                        ?.let { return it }
                }
        }
        return null
    }

    private fun readJsonStringField(file: File, fieldName: String): String? {
        if (!file.isFile) return null
        val text = runCatching { file.readText() }.getOrNull() ?: return null
        val regex = Regex("\"${Regex.escape(fieldName)}\"\\s*:\\s*\"([^\"]+)\"")
        return regex.find(text)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
    }

    private fun resolvePath(home: File, raw: String): File? {
        val cleaned = raw.trim().trim('\'', '"')
        if (cleaned.isBlank()) return null
        val file = when {
            cleaned.startsWith("file://") -> runCatching { File(URI(cleaned)) }.getOrNull()
            cleaned.startsWith("~/") -> File(home, cleaned.removePrefix("~/"))
            else -> File(cleaned)
        } ?: return null
        return file.takeIf { it.isFile && it.canRead() }
    }

    private fun runCommand(vararg cmd: String): String? = runCatching {
        val proc = ProcessBuilder(*cmd).redirectErrorStream(false).start()
        if (!proc.waitFor(1_000, TimeUnit.MILLISECONDS)) {
            proc.destroyForcibly()
            return@runCatching null
        }
        if (proc.exitValue() != 0) return@runCatching null
        proc.inputStream.bufferedReader().use { it.readText() }
    }.getOrNull()
}
