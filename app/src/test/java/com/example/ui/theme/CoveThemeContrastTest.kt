package com.example.ui.theme

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import com.example.DownloadViewModel
import com.example.MainScreen
import com.example.SearchViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class CoveThemeContrastTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun linearize(channel: Float): Double {
        return if (channel <= 0.03928f) {
            channel / 12.92
        } else {
            ((channel + 0.055) / 1.055).pow(2.4)
        }
    }

    private fun relativeLuminance(color: Color): Double {
        return 0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)
    }

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val l1 = relativeLuminance(foreground)
        val l2 = relativeLuminance(background)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun assertAllPairsMeetContrast(palette: CovePalette, label: String) {
        assertTrue(
            "$label: textPrimary on void contrast too low",
            contrastRatio(palette.textPrimary, palette.void) >= 7.0
        )
        assertTrue(
            "$label: textPrimary on elevated contrast too low",
            contrastRatio(palette.textPrimary, palette.elevated) >= 7.0
        )
        assertTrue(
            "$label: textPrimary on card contrast too low",
            contrastRatio(palette.textPrimary, palette.card) >= 7.0
        )
        assertTrue(
            "$label: textSecondary on void contrast too low",
            contrastRatio(palette.textSecondary, palette.void) >= 4.5
        )
        assertTrue(
            "$label: textSecondary on elevated contrast too low",
            contrastRatio(palette.textSecondary, palette.elevated) >= 4.5
        )
        assertTrue(
            "$label: onAccentPrimary on accentPrimary contrast too low",
            contrastRatio(palette.onAccentPrimary, palette.accentPrimary) >= 7.0
        )
        assertTrue(
            "$label: onAccentPrimary on accentPrimaryEnd contrast too low",
            contrastRatio(palette.onAccentPrimary, palette.accentPrimaryEnd) >= 7.0
        )
        assertTrue(
            "$label: secondaryButtonContent on secondaryButtonBg contrast too low",
            contrastRatio(palette.secondaryButtonContent, palette.secondaryButtonBg) >= 7.0
        )
        assertTrue(
            "$label: error on elevated contrast too low",
            contrastRatio(palette.error, palette.elevated) >= 4.5
        )
        assertTrue(
            "$label: error on void contrast too low",
            contrastRatio(palette.error, palette.void) >= 4.5
        )
        assertTrue(
            "$label: onError on error contrast too low",
            contrastRatio(palette.onError, palette.error) >= 4.5
        )
        assertTrue(
            "$label: success on elevated contrast too low",
            contrastRatio(palette.success, palette.elevated) >= 4.5
        )
    }

    @Test
    fun light_and_dark_palettes_meet_wcag_aa_contrast() {
        assertTrue(DarkCovePalette.isDark)
        assertFalse(LightCovePalette.isDark)
        assertAllPairsMeetContrast(DarkCovePalette, "DarkCovePalette")
        assertAllPairsMeetContrast(LightCovePalette, "LightCovePalette")
    }

    @Test
    fun share_started_cta_colors_never_blend_with_container_in_both_modes() {
        var darkAccent = Color.Unspecified
        var darkOnAccent = Color.Unspecified
        var lightAccent = Color.Unspecified
        var lightOnAccent = Color.Unspecified

        composeRule.setContent {
            CoveTheme(darkTheme = true) {
                darkAccent = CoveColors.accentPrimary
                darkOnAccent = CoveColors.onAccentPrimary
                Box(modifier = Modifier.background(CoveColors.accentPrimary).testTag("dark_icon")) {
                    Icon(Icons.Default.ArrowDownward, contentDescription = null, tint = CoveColors.onAccentPrimary)
                }
            }
            CoveTheme(darkTheme = false) {
                lightAccent = CoveColors.accentPrimary
                lightOnAccent = CoveColors.onAccentPrimary
                Row {
                    Button(
                        onClick = {},
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CoveColors.accentPrimary,
                            contentColor = CoveColors.onAccentPrimary
                        )
                    ) {
                        Text("عرض", color = CoveColors.onAccentPrimary)
                    }
                }
            }
        }

        composeRule.onNodeWithTag("dark_icon").assertIsDisplayed()
        composeRule.onNodeWithText("عرض").assertIsDisplayed()
        assertTrue(contrastRatio(darkOnAccent, darkAccent) >= 12.0)
        assertTrue(contrastRatio(lightOnAccent, lightAccent) >= 12.0)
        assertEquals(Color(0xFF000000), darkOnAccent)
        assertEquals(Color(0xFFFFFFFF), lightOnAccent)
    }

    @Test
    fun main_screen_composes_cleanly_in_light_mode() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val downloadViewModel = DownloadViewModel(app)
        val searchViewModel = SearchViewModel(app)
        val viewModelStore = ViewModelStore()
        val viewModelStoreOwner = object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = viewModelStore
        }

        composeRule.setContent {
            CoveTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalViewModelStoreOwner provides viewModelStoreOwner
                ) {
                    MainScreen(viewModel = downloadViewModel, searchViewModel = searchViewModel)
                }
            }
        }

        composeRule.waitForIdle()
    }
}
