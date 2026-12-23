package desktop.view

import android.view.MotionEvent
import android.view.View
import android.view.ViewParent
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import org.jetbrains.skia.Image

/**
 * Hosts an Android view hierarchy on the JVM desktop: measure/layout at the
 * Compose container size and render into a Skia raster image that Compose
 * draws on its own canvas. Shared by the real-app viewer host and the
 * AndroidView interop shim.
 */
class DesktopViewHost(val root: View) {
    private var lastWidth = -1
    private var lastHeight = -1
    private var layoutDirty = true
    private var downTime = 0L

    @Volatile
    var disallowIntercept: Boolean = false
        internal set

    init {
        root.setHostParent(
            ViewParent { disallow ->
                disallowIntercept = disallow
            },
        )
    }

    fun markLayout() {
        layoutDirty = true
    }

    fun layout(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        lastWidth = width
        lastHeight = height
        syncDisplayMetrics(width, height)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, width, height)
    }

    private fun syncDisplayMetrics(w: Int, h: Int) {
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
    }

    fun relayout() {
        if (lastWidth > 0 && lastHeight > 0) layout(lastWidth, lastHeight)
    }

    /** Routes desktop scroll wheel deltas to the deepest visible ScrollView or HorizontalScrollView. */
    fun scrollWheel(deltaY: Float): Boolean {
        val step = (deltaY * 120f).toInt().let {
            if (it == 0 && deltaY != 0f) (if (deltaY > 0f) 120 else -120) else it
        }
        if (step == 0) return false
        return dispatchWheelRecursive(root, step)
    }

    private fun dispatchWheelRecursive(view: View, step: Int): Boolean {
        if (view.visibility != View.VISIBLE) return false
        if (view is android.widget.ScrollView && view.canScrollVertically(0)) {
            view.scrollBy(0, step)
            return true
        }
        if (view is android.widget.HorizontalScrollView && view.canScrollHorizontally(0)) {
            view.scrollBy(-step, 0)
            return true
        }
        if (view is android.view.ViewGroup) {
            for (i in view.childCount - 1 downTo 0) {
                if (dispatchWheelRecursive(view.getChildAt(i), step)) return true
            }
        }
        return false
    }

    fun render(width: Int, height: Int): Image {
        if (layoutDirty || root.width != width || root.height != height) {
            layout(width, height)
            layoutDirty = false
        }
        return desktopand.ViewHooks.render(root, width, height)
    }

    fun render(skiaCanvas: org.jetbrains.skia.Canvas, width: Int, height: Int) {
        if (layoutDirty || root.width != width || root.height != height) {
            layout(width, height)
            layoutDirty = false
        }
        desktopand.ViewHooks.render(root, skiaCanvas, width, height)
    }

    fun touch(x: Float, y: Float, action: Int): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downTime = now
        return root.dispatchTouchEvent(
            MotionEvent.obtain(downTime, now, action, x, y, 0),
        )
    }
}

/**
 * Translates Compose pointer events to Android MotionEvents for a hosted
 * view hierarchy. Textual/gesture-specific handling stays in the caller.
 */
fun Modifier.desktopTouchInput(
    host: DesktopViewHost,
    onEvent: () -> Unit,
    onScroll: (Float) -> Boolean = { false },
    onScrollAt: ((deltaY: Float, x: Float, y: Float, isCtrlPressed: Boolean, eventTime: Long) -> Boolean)? = null,
    onHover: ((x: Float, y: Float, isShiftPressed: Boolean, eventTime: Long) -> Boolean)? = null,
    onSecondaryClick: (() -> Boolean)? = null,
    onTertiaryClick: (() -> Boolean)? = null,
    onMouseBack: (() -> Boolean)? = null,
    onMouseForward: (() -> Boolean)? = null,
    onPointerActivity: (() -> Unit)? = null,
    consumeTouch: Boolean = true,
): Modifier = pointerInput(host, consumeTouch) {
    awaitPointerEventScope {
        var activeTouch = false
        var lastHoverTime = 0L
        var lastScrollTime = 0L
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull() ?: continue
            onPointerActivity?.invoke()
            when (event.type) {
                PointerEventType.Press -> {
                    when {
                        event.button == PointerButton.Secondary || event.buttons.isSecondaryPressed -> {
                            if (onSecondaryClick?.invoke() == true) {
                                onEvent()
                                change.consume()
                            }
                        }
                        event.button == PointerButton.Tertiary || event.buttons.isTertiaryPressed -> {
                            if (onTertiaryClick?.invoke() == true) {
                                onEvent()
                                change.consume()
                            }
                        }
                        event.button == PointerButton.Back || event.buttons.isBackPressed -> {
                            if (onMouseBack?.invoke() == true) {
                                onEvent()
                                change.consume()
                            }
                        }
                        event.button == PointerButton.Forward || event.buttons.isForwardPressed -> {
                            if (onMouseForward?.invoke() == true) {
                                onEvent()
                                change.consume()
                            }
                        }
                        else -> {
                            host.disallowIntercept = false
                            activeTouch = true
                            if (host.touch(change.position.x, change.position.y, MotionEvent.ACTION_DOWN)) {
                                onEvent()
                                if (consumeTouch || host.disallowIntercept) {
                                    change.consume()
                                }
                            }
                        }
                    }
                }
                PointerEventType.Move -> if (activeTouch && event.changes.any { it.pressed } && change.position != change.previousPosition) {
                    if (!consumeTouch && change.isConsumed) {
                        host.touch(change.position.x, change.position.y, MotionEvent.ACTION_CANCEL)
                        activeTouch = false
                        onEvent()
                    } else {
                        if (host.touch(change.position.x, change.position.y, MotionEvent.ACTION_MOVE)) {
                            onEvent()
                            if (consumeTouch || host.disallowIntercept) {
                                change.consume()
                            }
                        }
                        if (!consumeTouch && !host.disallowIntercept) {
                            val finalEvent = awaitPointerEvent(PointerEventPass.Final)
                            val finalChange = finalEvent.changes.firstOrNull()
                            if (finalChange != null && finalChange.isConsumed) {
                                host.touch(finalChange.position.x, finalChange.position.y, MotionEvent.ACTION_CANCEL)
                                activeTouch = false
                                onEvent()
                            }
                        }
                    }
                } else if (!activeTouch && onHover != null) {
                    val shift = event.keyboardModifiers.isShiftPressed || desktop.input.DesktopKeyRouting.isShiftDown
                    eu.kanade.tachiyomi.ui.reader.viewer.DesktopInputState.isShiftHeld = shift
                    val t = maxOf(android.os.SystemClock.uptimeMillis(), lastHoverTime + 1L)
                    lastHoverTime = t
                    if (onHover(change.position.x, change.position.y, shift, t)) {
                        onEvent()
                    }
                }
                PointerEventType.Release -> {
                    if (activeTouch) {
                        val handled = host.touch(change.position.x, change.position.y, MotionEvent.ACTION_UP)
                        activeTouch = false
                        host.disallowIntercept = false
                        if (handled) {
                            onEvent()
                            if (consumeTouch) {
                                change.consume()
                            }
                        }
                    }
                }
                PointerEventType.Scroll -> {
                    val ctrl = event.keyboardModifiers.isCtrlPressed || desktop.input.DesktopKeyRouting.isCtrlDown
                    eu.kanade.tachiyomi.ui.reader.viewer.DesktopInputState.isCtrlHeld = ctrl
                    val t = maxOf(android.os.SystemClock.uptimeMillis(), lastScrollTime + 1L)
                    lastScrollTime = t
                    val handled = if (onScrollAt != null) {
                        onScrollAt(
                            change.scrollDelta.y,
                            change.position.x,
                            change.position.y,
                            ctrl,
                            t,
                        )
                    } else {
                        onScroll(change.scrollDelta.y)
                    }
                    if (handled) {
                        onEvent()
                        change.consume()
                    }
                }
            }
        }
    }
}
