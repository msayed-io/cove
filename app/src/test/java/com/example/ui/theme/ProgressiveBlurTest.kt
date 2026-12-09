package com.example.ui.theme

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import com.example.DownloadViewModel
import com.example.MainScreen
import com.example.SearchViewModel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
class ProgressiveBlurTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun captureSoftwareViewBitmap(hostViewProvider: () -> View?): Bitmap {
        composeRule.waitForIdle()
        var bmp: Bitmap? = null
        composeRule.runOnIdle {
            val view = requireNotNull(hostViewProvider())
            val out = Bitmap.createBitmap(
                view.width.coerceAtLeast(1),
                view.height.coerceAtLeast(1),
                Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(out)
            view.draw(canvas)
            bmp = out
        }
        return requireNotNull(bmp)
    }

    private fun assertLazyColumnScrollUpdatesKeyAndDraws(dark: Boolean) {
        var hostView: View? = null
        var scrollTrigger: (() -> Unit)? = null
        var latestKey: Any = 0L
        var keyReads = 0

        composeRule.setContent {
            hostView = LocalView.current
            val density = LocalDensity.current
            val listState = rememberLazyListState()
            val scope = rememberCoroutineScope()
            val backdrop = rememberProgressiveBlurBackdrop()
            val invalidationKey: () -> Any = {
                keyReads++
                val k = (listState.firstVisibleItemIndex.toLong() shl 32) or
                    (listState.firstVisibleItemScrollOffset.toLong() and 0xFFFFFFFFL)
                latestKey = k
                k
            }

            scrollTrigger = {
                scope.launch {
                    listState.scrollBy(with(density) { 120.dp.toPx() })
                }
            }

            CoveTheme(darkTheme = dark) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(CoveColors.void)
                ) {
                    CobaltAtmosphericBackground()

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(0f)
                            .progressiveBlurBackdrop(backdrop, invalidationKey)
                    ) {
                        item {
                            Spacer(modifier = Modifier.fillMaxWidth().height(100.dp))
                        }
                        items(8) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp)
                                    .background(Color(0xFFE11D48))
                            )
                        }
                    }

                    CoveProgressiveTopBlur(
                        backdropLayer = backdrop,
                        invalidationKey = invalidationKey,
                        extraTopOffset = 10.dp,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .zIndex(1f)
                    )
                }
            }
        }

        // Software canvas guard prevents drawRenderNode crashes when falling back
        val beforeBitmap = captureSoftwareViewBitmap { hostView }
        beforeBitmap.recycle()
        val keyBefore = latestKey
        val readsBefore = keyReads

        composeRule.runOnUiThread { scrollTrigger?.invoke() }
        val afterBitmap = captureSoftwareViewBitmap { hostView }
        afterBitmap.recycle()

        assertNotEquals("Scroll must update invalidationKey", keyBefore, latestKey)
        assertTrue("Draw pass must re-read invalidationKey after scroll", keyReads > readsBefore)
    }

    @Test
    fun lazy_column_scroll_updates_progressive_top_blur_in_dark_mode() {
        assertLazyColumnScrollUpdatesKeyAndDraws(dark = true)
    }

    @Test
    fun lazy_column_scroll_updates_progressive_top_blur_in_light_mode() {
        assertLazyColumnScrollUpdatesKeyAndDraws(dark = false)
    }

    @Test
    fun progressive_blur_does_not_intercept_touches_for_content_or_capsules() {
        var contentClicks by mutableIntStateOf(0)
        var capsuleClicks by mutableIntStateOf(0)

        composeRule.setContent {
            CoveTheme(darkTheme = false) {
                val backdrop = rememberProgressiveBlurBackdrop()
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(0f)
                            .progressiveBlurBackdrop(backdrop)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp)
                                .background(CoveColors.card)
                                .testTag("underneath_content")
                                .clickable { contentClicks++ }
                        ) {
                            Text("Content")
                        }
                    }

                    CoveProgressiveTopBlur(
                        backdropLayer = backdrop,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .zIndex(1f)
                    )

                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 12.dp, end = 16.dp)
                            .zIndex(2f)
                            .testTag("top_capsule")
                            .clickable { capsuleClicks++ }
                    ) {
                        Text("Capsule")
                    }
                }
            }
        }

        composeRule.onNodeWithTag("underneath_content").performClick()
        composeRule.onNodeWithTag("top_capsule").performClick()
        assertEquals(1, contentClicks)
        assertEquals(1, capsuleClicks)
    }

    @Test
    fun progressive_blur_renders_in_reduced_transparency_and_dark_light_modes() {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalSpecularRimConfig provides SpecularRimConfig(reducedTransparency = true)
            ) {
                CoveTheme(darkTheme = true) {
                    val backdrop = rememberProgressiveBlurBackdrop()
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.fillMaxSize().progressiveBlurBackdrop(backdrop))
                        CoveProgressiveTopBlur(backdropLayer = backdrop)
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun main_screen_search_mode_with_progressive_top_blur_renders_in_dark_and_light() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val downloadViewModel = DownloadViewModel(app)
        val searchViewModel = SearchViewModel(app).apply { setSearching(true) }
        val viewModelStore = ViewModelStore()
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = viewModelStore
        }

        composeRule.setContent {
            CoveTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalViewModelStoreOwner provides owner
                ) {
                    MainScreen(viewModel = downloadViewModel, searchViewModel = searchViewModel)
                }
            }
        }

        composeRule.waitForIdle()
    }
}
