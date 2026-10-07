package com.example.tviptv.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() {
        rule.collect(packageName = "com.example.tviptv") {
            // CUJ 1: Cold start the app
            startActivityAndWait()

            // Wait for the main UI to be ready (adjust as needed)
            device.wait(Until.hasObject(By.text("Settings")), 5_000)

            // CUJ 2: Open the navigation pane
            device.pressDPadCenter()
            device.wait(Until.hasObject(By.text("Settings")), 2_000)

            // CUJ 3: Scroll through the channel list
            repeat(10) {
                device.pressDPadDown()
            }

            // CUJ 4: Navigate to categories
            device.pressDPadLeft()
            repeat(5) {
                device.pressDPadDown()
            }
        }
    }
}
