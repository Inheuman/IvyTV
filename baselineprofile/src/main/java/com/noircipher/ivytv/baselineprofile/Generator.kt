package com.noircipher.ivytv.baselineprofile

import android.view.KeyEvent.*
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Generator {
    @get:Rule val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = "com.noircipher.ivytv", includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
        addPlaylistIfNeeded()
        Thread.sleep(5_000)

        // Player controls: reveal, move along the buttons, switch channel.
        press(KEYCODE_DPAD_UP, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_LEFT)
        // Back hides the controls, Back again opens the navigation.
        press(KEYCODE_BACK, KEYCODE_BACK)
        repeat(8) { press(KEYCODE_DPAD_RIGHT) }
        repeat(8) { press(KEYCODE_DPAD_LEFT) }
        press(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER)
    }

    private fun MacrobenchmarkScope.addPlaylistIfNeeded() {
        if (!device.wait(Until.hasObject(By.text("M3U URL")), 5_000)) return
        val url = requireNotNull(InstrumentationRegistry.getArguments().getString("playlist"))

        // The on-screen keyboard covers the form, so switch it off while filling it in.
        val imes = device.executeShellCommand("ime list -s").lines().map { it.trim() }.filter { it.isNotBlank() }
        imes.forEach { device.executeShellCommand("ime disable $it") }
        try {
            // The form opens with the Name field focused, so one DPAD_DOWN moves focus to the
            // URL field. Typing and activating Connect are done with injected key events on
            // purpose: they do not depend on how the Compose text fields are exposed to
            // accessibility. The placeholders ("https://...") and the editable texts of these
            // fields never appeared in the UiAutomator tree on this emulator, which is what
            // broke the previous By.text("https://...") and By.clazz(EditText) selectors.
            press(KEYCODE_DPAD_DOWN)
            device.executeShellCommand("input text $url")
            device.waitForIdle()
            press(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER)
            if (device.wait(Until.gone(By.text("M3U URL")), 30_000)) return

            // Fallback: tap the URL field by geometry (it sits right below the label),
            // clear whatever was typed, retype, then activate the Connect button.
            val label = device.findObject(By.text("M3U URL")) ?: return
            val bounds = label.visibleBounds
            device.click(bounds.centerX(), bounds.bottom + 40)
            device.waitForIdle()
            repeat(30) { device.pressKeyCode(KEYCODE_DEL) }
            device.executeShellCommand("input text $url")
            device.waitForIdle()
            device.findObject(By.text("Connect"))?.click()
            check(device.wait(Until.gone(By.text("M3U URL")), 30_000)) {
                "Playlist did not load. On screen: " + visibleText()
            }
        } finally {
            imes.forEach { device.executeShellCommand("ime enable $it") }
        }
    }

    // On this screen UiAutomator only reliably surfaces the static texts ("Add Link",
    // "Name", "M3U URL", "Connect"), so include the class names in the dump to make
    // failures diagnosable.
    private fun MacrobenchmarkScope.visibleText() =
        device.findObjects(By.textStartsWith(""))
            .mapNotNull { obj -> obj.text?.takeIf { it.isNotBlank() }?.let { "${obj.className} '$it'" } }
            .joinToString(" | ")

    private fun MacrobenchmarkScope.press(vararg keys: Int) = keys.forEach {
        device.pressKeyCode(it)
        Thread.sleep(400)
    }
}
