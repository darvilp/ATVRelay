package dev.atvrelay.tv

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.Window
import androidx.lifecycle.Lifecycle
import dev.atvrelay.protocol.DpadKey

/** Deliver a tap to ATVRelay's own focused window on the receiver dispatcher. */
internal class TvNavigation(private val activity: MainActivity) {
    // Only ordinary in-app dialogs opt in. Never dispatch to a system window.
    class Panel(val window: Window, val close: () -> Unit)
    var panel: Panel? = null

    fun press(key: DpadKey) {
        val dialog = panel
        val window = dialog?.window ?: activity.window
        if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            !window.decorView.hasWindowFocus()) fail(409, "Use the TV remote for this screen.")

        val code = when (key) {
            DpadKey.UP -> KeyEvent.KEYCODE_DPAD_UP
            DpadKey.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
            DpadKey.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
            DpadKey.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
            DpadKey.OK -> KeyEvent.KEYCODE_DPAD_CENTER
            DpadKey.BACK -> {
                // Never fall through to the system Back action and leave the receiver.
                if (dialog != null) dialog.close()
                else if (activity.onBackPressedDispatcher.hasEnabledCallbacks())
                    activity.onBackPressedDispatcher.onBackPressed()
                return
            }
        }
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, 0,
            android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_DPAD)
        window.superDispatchKeyEvent(down)
        window.superDispatchKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))
    }
}
