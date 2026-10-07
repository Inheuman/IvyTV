package com.example.tviptv.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates the Baseline Profile by driving the app through its critical user journeys.
 * The generated profile is used by ART to pre-compile these code paths on first launch.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() {
        rule.collect(packageName = "com.example.tviptv") {
            // CUJ 1: Cold start the app and wait for it to settle.
            startActivityAndWait()
            device.waitForIdle()

            // Give the playlist time to finish loading on first run.
            Thread.sleep(3_000)

            // CUJ 2: Open the navigation pane (OK button on the remote).
            device.pressDPadCenter()
            device.waitForIdle()
            Thread.sleep(500)

            // CUJ 3: Scroll down through the channel list.
            repeat(10) {
                device.pressDPadDown()
                device.waitForIdle()
            }

            // CUJ 4: Move focus to the category column and scroll.
            device.pressDPadLeft()
            device.waitForIdle()
            repeat(5) {
                device.pressDPadDown()
                device.waitForIdle()
            }

            // CUJ 5: Move focus to the playlist column.
            device.pressDPadLeft()
            device.waitForIdle()

            // CUJ 6: Close the pane and return to playback (Back button).
            device.pressBack()
            device.waitForIdle()
        }
    }
}
