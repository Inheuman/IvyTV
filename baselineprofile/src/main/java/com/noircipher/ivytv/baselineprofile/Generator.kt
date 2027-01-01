package com.noircipher.ivytv.baselineprofile

import android.view.KeyEvent.*
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import android.graphics.Rect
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
        waitForPlayer()

        // Player controls: reveal, move along the buttons, change channel (this also fills Recent).
        press(KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER)
        // Back hides the controls, Back again opens the navigation.
        press(KEYCODE_BACK, KEYCODE_BACK)

        // Channel row: single steps, then held keys.
        repeat(8) { press(KEYCODE_DPAD_RIGHT) }
        repeat(8) { press(KEYCODE_DPAD_LEFT) }
        hold(KEYCODE_DPAD_RIGHT, 20)
        hold(KEYCODE_DPAD_LEFT, 20)

        // Recent, above the channels, and back.
        press(KEYCODE_DPAD_UP, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN)
        // Categories: switch the list, then go back into it.
        press(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT)
        // The rows further down, and back up.
        press(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_UP)

        // Search, typing one letter.
        if (tap(By.desc("Search"))) {
            press(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_RIGHT, KEYCODE_BACK)
            press(KEYCODE_BACK) // search closes to the player: reopen the navigation
        }
        // Settings and its tabs.
        if (tap(By.text("Settings"))) {
            press(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_BACK)
        }
    }

    /** Clicks a control if it is on screen; a missing one only shortens the journey. */
    private fun MacrobenchmarkScope.tap(selector: BySelector): Boolean {
        val found = device.wait(Until.findObject(selector), 3_000) ?: return false
        found.click()
        device.waitForIdle()
        return true
    }

    /** Back-to-back presses from one shell call: close to a held key's pace. */
    private fun MacrobenchmarkScope.hold(key: Int, times: Int) {
        device.executeShellCommand("input keyevent" + " $key".repeat(times))
        device.waitForIdle()
    }

    /** Waits for the channel grid (its "All channels" heading) after the playlist was added. */
    private fun MacrobenchmarkScope.waitForPlayer() {
        check(device.wait(Until.hasObject(By.textStartsWith("All channels")), 45_000)) {
            "The channel list never appeared. On screen: " + visibleText()
        }
        Thread.sleep(2_000)
    }

    private fun MacrobenchmarkScope.addPlaylistIfNeeded() {
        // Gate on the form's own field label. "Add playlist" is also a permanent row of the
        // navigation's playlists pane, so it cannot say whether the form is up.
        if (!device.wait(Until.hasObject(By.text("Playlist link")), 5_000)) return
        val url = requireNotNull(InstrumentationRegistry.getArguments().getString("playlist"))

        // Capture everything the typing and the submit need while the accessibility
        // tree is still pristine. Once a text field gains input focus, Compose can
        // drop nodes from the tree on this emulator — that is what silently swallowed
        // the "Connect" click before (findObject returned null and ?.click() no-oped).
        // The on-screen keyboard covers the lower half of the form, so switch every
        // IME off before typing, and wait until none is left: a lingering keyboard
        // window eats the injected keys.
        val imes = device.executeShellCommand("ime list -s").lines().map { it.trim() }.filter { it.isNotBlank() }
        imes.forEach { device.executeShellCommand("ime disable $it") }
        try {
            for (attempt in 1..5) {
                if (device.executeShellCommand("ime list -s").lines().none { it.isNotBlank() }) break
                Thread.sleep(1_000)
            }

            device.waitForIdle()
            val labelBounds = device.findObject(By.text("Playlist link"))?.visibleBounds
            val urlFieldBounds = device.findObjects(By.clazz("android.widget.EditText"))
                .maxByOrNull { it.visibleBounds.bottom }?.visibleBounds
            val addBounds = device.findObject(By.text("Add"))?.visibleBounds

            // Fill the URL field. Typing always lands in the focused field, so never
            // rely on DPAD navigation here: on this emulator the initial focus does
            // not reliably leave the Name field, which once typed the URL into the
            // playlist name. Every plan is followed by a verification that the text
            // really arrived in the field below the "Playlist link" label.
            var typed = false
            for (tap in tapPlans(labelBounds, urlFieldBounds)) {
                tap()
                device.waitForIdle()
                // Park the cursor at the end and wipe any leftovers, then type the link.
                device.executeShellCommand("input keyevent 123 " + "67 ".repeat(140) + "112 ".repeat(40))
                device.executeShellCommand("input text $url")
                device.waitForIdle()
                if (waitForUrlText(url)) {
                    typed = true
                    break
                }
            }
            // Unverified typing is not fatal: exact-match queries can miss URL text
            // that is demonstrably on screen (the 11:47 run threw here while the dump
            // showed the URL inside the URL field), so let the submit gate decide.

            // Submit. ENTER on the focused field triggers its Done action, which adds
            // the playlist. Raw taps on the captured "Add" coordinates and a fresh
            // accessibility click are the fallbacks.
            // Success is the channel list appearing (the "All channels" heading above the
            // rail), never "Add playlist" going away: the navigation's playlists pane has
            // an "Add playlist" row with the very same text, so that selector outlives
            // the form. The 07:13 run failed here with the playlist already loaded.
            device.pressKeyCode(KEYCODE_ENTER)
            if (!device.wait(Until.hasObject(By.textStartsWith("All channels")), 10_000) && addBounds != null) {
                device.executeShellCommand("input tap ${addBounds.centerX()} ${addBounds.centerY()}")
            }
            if (!device.wait(Until.hasObject(By.textStartsWith("All channels")), 10_000)) {
                device.findObject(By.text("Add"))?.click()
            }
            check(device.wait(Until.hasObject(By.textStartsWith("All channels")), 30_000)) {
                (if (typed) "Playlist did not load" else "Typing was never verified and the channel list never appeared") +
                    ". On screen: " + visibleText()
            }
        } finally {
            imes.forEach { device.executeShellCommand("ime enable $it") }
        }
    }

    /**
     * Ways to put input focus on the URL field, most reliable first: a raw tap on
     * the captured field bounds, a fixed offset below the label (proven to land on
     * the field), then an accessibility click on whatever editable node the tree
     * still exposes.
     */
    private fun MacrobenchmarkScope.tapPlans(labelBounds: Rect?, urlFieldBounds: Rect?): List<() -> Unit> {
        val plans = mutableListOf<() -> Unit>()
        urlFieldBounds?.let { b -> plans += { device.executeShellCommand("input tap ${b.centerX()} ${b.centerY()}") } }
        labelBounds?.let { b -> plans += { device.executeShellCommand("input tap ${b.centerX()} ${b.bottom + 40}") } }
        plans += {
            device.findObjects(By.clazz("android.widget.EditText"))
                .maxByOrNull { it.visibleBounds.bottom }?.click()
        }
        return plans
    }

    /** Briefly polls for the URL text: the accessibility tree lags a moment behind typing. */
    private fun MacrobenchmarkScope.waitForUrlText(url: String): Boolean {
        repeat(8) {
            if (urlFieldHasText(url)) return true
            Thread.sleep(500)
        }
        return urlFieldHasText(url)
    }

    /**
     * True when a node showing exactly [url] sits below the "Playlist link" label, i.e. inside
     * the URL field. Deliberately uses the one query mechanism that reliably exposes
     * Compose text on this emulator — a textStartsWith("") scan compared client-side:
     * the exact selector (By.text with the 120-char URL) returned no matches even while
     * the very same scan showed the URL in the field (11:47 run).
     */
    private fun MacrobenchmarkScope.urlFieldHasText(url: String): Boolean {
        val label = device.findObjects(By.textStartsWith("")).firstOrNull { it.text == "Playlist link" }
            ?: return false
        val labelTop = label.visibleBounds.top
        return device.findObjects(By.textStartsWith(""))
            .any { it.visibleBounds.top > labelTop && it.text?.trim() == url }
    }

    // On this screen UiAutomator only reliably surfaces the static texts ("Add playlist",
    // "Name", "Playlist link", "Add"), so include the class names in the dump to make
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
