package desktop.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import org.jetbrains.skia.BackendTexture
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SurfaceOrigin
import org.jetbrains.skiko.SkiaLayer
import java.awt.Component
import java.awt.Container
import java.awt.Window
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/**
 * Low-level JNI bridge to `libmpv_render_jni.so` (libmpv OpenGL Render API).
 */
internal object MpvRenderBridge {
    val isAvailable: Boolean = runCatching {
        if (!System.getProperty("os.name").orEmpty().lowercase().contains("linux")) {
            return@runCatching false
        }
        System.loadLibrary("mpv_render_jni")
        nativeIsSupported()
    }.onFailure { err ->
        System.err.println("[mpv-render] Failed to load mpv_render_jni: $err")
    }.getOrDefault(false)

    @JvmStatic external fun nativeIsSupported(): Boolean
    @JvmStatic external fun nativeNeedsRender(): Boolean
    @JvmStatic external fun nativeHasCurrentGlContext(): Boolean
    @JvmStatic external fun nativeInit(): Int
    @JvmStatic external fun nativeEnsureFbo(width: Int, height: Int): Int
    @JvmStatic external fun nativeRender(force: Boolean): Int
    @JvmStatic external fun nativeWaitForUpdate(): Boolean
    @JvmStatic external fun nativeDestroy(deleteTexture: Boolean)
    @JvmStatic external fun nativeSetX11Fullscreen(xid: Long, fullscreen: Boolean): Boolean
}

private const val GL_TEXTURE_2D = 0x0DE1
private const val GL_RGBA8 = 0x8058

/**
 * Manages the libmpv OpenGL render context, offscreen FBO texture adopted by Skia,
 * and background wakeup thread that invalidates the Compose video Canvas on new frames.
 */
internal class MpvGlSurfaceController(
    private val onReadyChanged: (Boolean) -> Unit,
    private val onInitFailed: (String) -> Unit = {},
) {
    private var skiaLayer: SkiaLayer? = null
    private var directContext: DirectContext? = null
    private var initialized = false
    private var initFailed = false
    private var missingContextFrames = 0

    private fun failInit(reason: String) {
        if (initFailed) return
        initFailed = true
        System.err.println("[mpv-render] $reason")
        SwingUtilities.invokeLater {
            if (!disposed.get()) onInitFailed(reason)
        }
    }
    private var skiaImage: Image? = null
    private var texWidth = 0
    private var texHeight = 0
    private var waiterThread: Thread? = null
    private val redrawScheduled = AtomicBoolean(false)
    private val disposed = AtomicBoolean(false)

    var frameTick by mutableLongStateOf(0L)
        private set

    private fun resolveSkiaContext(): Pair<SkiaLayer, DirectContext>? {
        val cachedLayer = skiaLayer
        val cachedCtx = directContext
        if (cachedLayer != null && cachedCtx != null) return cachedLayer to cachedCtx

        val layer = findActiveSkiaLayer() ?: return null
        val ctx = extractDirectContext(layer) ?: return null
        skiaLayer = layer
        directContext = ctx
        return layer to ctx
    }

    private fun startWaiterThread() {
        if (waiterThread != null) return
        waiterThread = thread(isDaemon = true, name = "mpv-render-waiter") {
            while (!disposed.get()) {
                val hasFrame = MpvRenderBridge.nativeWaitForUpdate()
                if (!hasFrame || disposed.get()) break
                if (redrawScheduled.compareAndSet(false, true)) {
                    SwingUtilities.invokeLater {
                        redrawScheduled.set(false)
                        if (!disposed.get()) {
                            frameTick++
                            skiaLayer?.needRender()
                        }
                    }
                }
            }
        }
    }

    /**
     * Called inside Compose `Canvas.drawIntoCanvas` while Skiko's OpenGL context is current.
     */
    fun drawFrame(canvas: org.jetbrains.skia.Canvas, width: Int, height: Int) {
        if (disposed.get() || initFailed || width <= 0 || height <= 0) return
        if (!MpvRenderBridge.isAvailable) {
            failInit("MpvRenderBridge unavailable")
            return
        }
        val resolvedCtx = resolveSkiaContext()
        if (resolvedCtx == null) {
            if (++missingContextFrames >= 3) {
                failInit("Could not resolve Skiko DirectContext")
            }
            return
        }
        val (_, ctx) = resolvedCtx
        if (!MpvRenderBridge.nativeHasCurrentGlContext()) {
            if (++missingContextFrames >= 3) {
                failInit("No current GLX context in Skiko draw pass")
            }
            return
        }
        missingContextFrames = 0

        if (!initialized) {
            val rc = MpvRenderBridge.nativeInit()
            if (rc != 0) {
                failInit("nativeInit failed with rc=$rc")
                return
            }
            initialized = true
            startWaiterThread()
            SwingUtilities.invokeLater {
                if (!disposed.get()) onReadyChanged(true)
            }
        }

        val resized = texWidth != width || texHeight != height || skiaImage == null
        if (resized) {
            // Close previous Skia adopted image first so Skia deletes the old GL texture cleanly.
            skiaImage?.close()
            skiaImage = null
            val texId = MpvRenderBridge.nativeEnsureFbo(width, height)
            ctx.resetGLAll()
            if (texId <= 0) return
            val backendTex = BackendTexture.makeGL(
                width = width,
                height = height,
                isMipmapped = false,
                textureId = texId,
                textureTarget = GL_TEXTURE_2D,
                textureFormat = GL_RGBA8,
            )
            skiaImage = Image.adoptTextureFrom(
                context = ctx,
                backendTexture = backendTex,
                origin = SurfaceOrigin.TOP_LEFT,
                colorType = ColorType.RGBA_8888,
            )
            texWidth = width
            texHeight = height
        }

        // Only flush Skia & call mpv when a new video frame is actually ready or the surface resized.
        if (resized || MpvRenderBridge.nativeNeedsRender()) {
            ctx.flush()
            val renderResult = MpvRenderBridge.nativeRender(resized)
            if (renderResult != 0) {
                // mpv executed raw GL commands on the shared context; reset Skia's GL state cache.
                ctx.resetGLAll()
            }
        }

        val img = skiaImage ?: return
        canvas.drawImageRect(
            image = img,
            src = Rect.makeWH(texWidth.toFloat(), texHeight.toFloat()),
            dst = Rect.makeWH(width.toFloat(), height.toFloat()),
        )
    }

    fun requestRedraw() {
        if (!disposed.get()) {
            frameTick++
            skiaLayer?.needRender()
        }
    }

    fun dispose() {
        if (!disposed.compareAndSet(false, true)) return
        onReadyChanged(false)
        val hadAdoptedImage = skiaImage != null
        runCatching { skiaImage?.close() }
        skiaImage = null
        texWidth = 0
        texHeight = 0
        if (initialized && MpvRenderBridge.isAvailable) {
            // If Skia already adopted and closed the texture, don't double-delete it in nativeDestroy.
            MpvRenderBridge.nativeDestroy(!hadAdoptedImage)
        }
        initialized = false
        waiterThread = null
    }
}

@Composable
internal fun MpvVideoCanvas(
    controller: MpvGlSurfaceController,
    onTap: (x: Float, y: Float, width: Int, height: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnTap by rememberUpdatedState(onTap)

    DisposableEffect(controller) {
        onDispose {
            controller.dispose()
        }
    }

    Box(
        modifier = modifier
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { offset ->
                        currentOnTap(
                            offset.x,
                            offset.y,
                            size.width.coerceAtLeast(1),
                            size.height.coerceAtLeast(1),
                        )
                    },
                )
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Subscribe ONLY the draw scope to frameTick so 60fps video causes zero recomposition.
            val tick = controller.frameTick
            if (tick >= 0L) {
                val w = size.width.toInt()
                val h = size.height.toInt()
                drawIntoCanvas { composeCanvas ->
                    controller.drawFrame(composeCanvas.nativeCanvas, w, h)
                }
            }
        }
    }
}

private fun findActiveSkiaLayer(): SkiaLayer? {
    val windows = Window.getWindows().filter { it.isShowing }
    for (win in windows) {
        val found = findSkiaLayerIn(win)
        if (found != null) return found
    }
    return null
}

private fun findSkiaLayerIn(root: Container): SkiaLayer? {
    val queue = ArrayDeque<Component>()
    queue.add(root)
    while (queue.isNotEmpty()) {
        val c = queue.removeFirst()
        if (c is SkiaLayer) return c
        if (c is Container) {
            for (child in c.components) queue.add(child)
        }
    }
    return null
}

private fun extractDirectContext(layer: SkiaLayer): DirectContext? {
    return runCatching {
        val redrawerMethod = layer.javaClass.getMethod("getRedrawer\$skiko")
        redrawerMethod.isAccessible = true
        val redrawer = redrawerMethod.invoke(layer) ?: return null
        val handlerField = findFieldRecursive(redrawer.javaClass, "contextHandler") ?: return null
        handlerField.isAccessible = true
        val handler = handlerField.get(redrawer) ?: return null
        val ctxField = findFieldRecursive(handler.javaClass, "context") ?: return null
        ctxField.isAccessible = true
        ctxField.get(handler) as? DirectContext
    }.onFailure { err ->
        System.err.println("[mpv-render] Failed to resolve Skiko DirectContext: $err")
    }.getOrNull()
}

private fun findFieldRecursive(cls: Class<*>, name: String): java.lang.reflect.Field? {
    var cur: Class<*>? = cls
    while (cur != null) {
        runCatching { return cur.getDeclaredField(name) }
        cur = cur.superclass
    }
    return null
}
