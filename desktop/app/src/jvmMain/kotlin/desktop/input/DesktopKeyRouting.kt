package desktop.input

import androidx.activity.compose.DesktopBackDispatcher
import androidx.compose.ui.input.key.Key
import eu.kanade.tachiyomi.ui.reader.viewer.DesktopInputState
import java.awt.KeyboardFocusManager
import java.awt.KeyEventDispatcher
import java.awt.event.KeyEvent as AwtKeyEvent

/** Process-wide keyboard route for the active reader viewer. */
object DesktopReaderInput {
    @Volatile
    var keyHandler: ((Key) -> Boolean)? = null

    fun dispatch(key: Key): Boolean = keyHandler?.invoke(key) ?: false
}

/**
 * AWT-level key router: Compose key preview needs a focused node, so a
 * KeyEventDispatcher catches window keys first. Escape is offered to
 * [DesktopBackDispatcher] (modal/selection back handling), then everything
 * maps to the reader viewer when one is active.
 */
object DesktopKeyRouting {
    private var dispatcher: KeyEventDispatcher? = null

    @Volatile
    var isShiftDown: Boolean = false
        private set

    @Volatile
    var isCtrlDown: Boolean = false
        private set

    fun install() {
        if (dispatcher != null) return
        val d = KeyEventDispatcher { event ->
            if (event !is AwtKeyEvent) return@KeyEventDispatcher false
            isShiftDown = event.isShiftDown
            isCtrlDown = event.isControlDown
            DesktopInputState.isShiftHeld = event.isShiftDown
            DesktopInputState.isCtrlHeld = event.isControlDown
            if (event.id != AwtKeyEvent.KEY_PRESSED) {
                false
            } else {
                val hasCommandMod = event.isControlDown || event.isAltDown || event.isMetaDown
                val key = mapKey(event.keyCode, hasCommandMod)
                if (key == null) {
                    false
                } else if (key == Key.Escape && DesktopBackDispatcher.dispatch()) {
                    true
                } else {
                    DesktopReaderInput.dispatch(key)
                }
            }
        }
        dispatcher = d
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(d)
    }

    fun uninstall() {
        val d = dispatcher ?: return
        dispatcher = null
        isShiftDown = false
        isCtrlDown = false
        runCatching {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(d)
        }
    }

    private fun mapKey(keyCode: Int, hasCommandMod: Boolean): Key? = when (keyCode) {
        AwtKeyEvent.VK_LEFT -> Key.DirectionLeft
        AwtKeyEvent.VK_RIGHT -> Key.DirectionRight
        AwtKeyEvent.VK_UP -> Key.DirectionUp
        AwtKeyEvent.VK_DOWN -> Key.DirectionDown
        AwtKeyEvent.VK_PAGE_UP -> Key.PageUp
        AwtKeyEvent.VK_PAGE_DOWN -> Key.PageDown
        AwtKeyEvent.VK_SPACE -> Key.Spacebar
        AwtKeyEvent.VK_HOME -> Key.MoveHome
        AwtKeyEvent.VK_END -> Key.MoveEnd
        AwtKeyEvent.VK_ESCAPE -> Key.Escape
        AwtKeyEvent.VK_ENTER -> if (!hasCommandMod) Key.Enter else null
        AwtKeyEvent.VK_A -> if (!hasCommandMod) Key.A else null
        AwtKeyEvent.VK_J -> if (!hasCommandMod) Key.J else null
        AwtKeyEvent.VK_K -> if (!hasCommandMod) Key.K else null
        AwtKeyEvent.VK_M -> if (!hasCommandMod) Key.M else null
        AwtKeyEvent.VK_N -> if (!hasCommandMod) Key.N else null
        AwtKeyEvent.VK_O -> if (!hasCommandMod) Key.O else null
        AwtKeyEvent.VK_P -> if (!hasCommandMod) Key.P else null
        AwtKeyEvent.VK_U -> if (!hasCommandMod) Key.U else null
        AwtKeyEvent.VK_Z -> if (!hasCommandMod) Key.Z else null
        AwtKeyEvent.VK_F -> if (!hasCommandMod) Key.F else null
        AwtKeyEvent.VK_F11 -> Key.F11
        // PC has no volume keys: [ and ] turn pages like Android volume keys
        // (volume-down = previous, volume-up = next in both viewers).
        AwtKeyEvent.VK_OPEN_BRACKET -> Key.VolumeDown
        AwtKeyEvent.VK_CLOSE_BRACKET -> Key.VolumeUp
        else -> null
    }
}
