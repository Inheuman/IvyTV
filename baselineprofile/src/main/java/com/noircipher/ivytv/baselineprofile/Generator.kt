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
        device.findObjects(By.clazz("android.widget.EditText"))[1].text = url
        device.waitForIdle()
        device.findObject(By.text("Connect")).click()
        check(device.wait(Until.gone(By.text("M3U URL")), 30_000)) { "Playlist did not load" }
    }

    private fun MacrobenchmarkScope.press(vararg keys: Int) = keys.forEach {
        device.pressKeyCode(it)
        Thread.sleep(400)
    }
}
