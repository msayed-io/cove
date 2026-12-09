package com.example

import android.content.Intent
import android.graphics.Insets
import android.view.WindowInsets
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class MainActivityInsetsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `status bar insets reach inner backdrop ComposeView across CobaltHome and MyFilesScreen`() {
        val statusBarTopPx = 96
        val simulatedWindowInsets = WindowInsets.Builder()
            .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, statusBarTopPx, 0, 0))
            .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 72))
            .build()

        // Advance past the 2s SplashScreen so MainScreen and its inner ComposeView mount.
        composeRule.mainClock.advanceTimeBy(2500L)
        composeRule.waitForIdle()

        composeRule.runOnUiThread {
            composeRule.activity.window.decorView.dispatchApplyWindowInsets(simulatedWindowInsets)
        }
        composeRule.waitForIdle()

        val coveNode = composeRule.onNodeWithText("Cove").assertIsDisplayed().fetchSemanticsNode()
        assertTrue(
            "CobaltTopBar must sit below status bar (${statusBarTopPx}px), actual y=${coveNode.positionInWindow.y}",
            coveNode.positionInWindow.y >= statusBarTopPx
        )

        // Switch to Downloads tab (ScreenTab.HISTORY) via onNewIntent and confirm status bar inset holds there too.
        composeRule.runOnUiThread {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
                .callActivityOnNewIntent(
                    composeRule.activity,
                    Intent(composeRule.activity, MainActivity::class.java).apply {
                        putExtra("tab", "HISTORY")
                    }
                )
        }
        composeRule.mainClock.advanceTimeBy(1000L)
        composeRule.waitForIdle()

        val historyTitleNode = composeRule.onNodeWithText("التنزيلات").assertIsDisplayed().fetchSemanticsNode()
        assertTrue(
            "History title must sit below status bar (${statusBarTopPx}px), actual y=${historyTitleNode.positionInWindow.y}",
            historyTitleNode.positionInWindow.y >= statusBarTopPx
        )
    }
}
