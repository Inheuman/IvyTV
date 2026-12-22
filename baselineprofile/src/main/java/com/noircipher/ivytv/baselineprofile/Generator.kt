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

        // The on-screen keyboard covers the URL field, so switch it off while filling in the form.
        device.executeShellCommand("ime list -s").lines().filter { it.isNotBlank() }
            .forEach { device.executeShellCommand("ime disable ${it.trim()}") }
        try {
            val field = checkNotNull(device.wait(Until.findObject(By.text("https://...")), 10_000)) {
                "URL field not visible. On screen: " + visibleText()
            }
            field.click()
            device.waitForIdle()
            device.executeShellCommand("input text $url")
            check(device.wait(Until.hasObject(By.text(url)), 5_000)) { "URL not typed. On screen: " + visibleText() }
            device.findObject(By.text("Connect")).click()
            check(device.wait(Until.gone(By.text("M3U URL")), 30_000)) {
                "Playlist did not load. On screen: " + visibleText()
            }
        } finally {
            device.executeShellCommand("ime reset")
        }
    }

    private fun MacrobenchmarkScope.visibleText() =
        device.findObjects(By.textStartsWith("")).joinToString(" | ") { it.text.orEmpty() }

    private fun MacrobenchmarkScope.press(vararg keys: Int) = keys.forEach {
        device.pressKeyCode(it)
        Thread.sleep(400)
    }
}
