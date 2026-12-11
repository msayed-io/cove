package com.example

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.download.DownloadFormat
import androidx.compose.ui.zIndex
import com.example.ui.theme.CG
import com.example.ui.theme.CobaltAtmosphericBackground
import com.example.ui.theme.CoveColors
import com.example.ui.theme.CoveProgressiveTopBlur
import com.example.ui.theme.GlassMaterial
import com.example.ui.theme.glass
import com.example.ui.theme.pressClickEffect
import com.example.ui.theme.progressiveBlurBackdrop
import com.example.ui.theme.rememberProgressiveBlurBackdrop
import com.example.ui.theme.CoveArabic
import com.example.ui.theme.CoveBrand
import com.example.ui.theme.CoveRimTarget
import com.example.ui.theme.ArabicHeaviest
import com.example.ui.theme.glassSurface
import com.example.ui.theme.liquidGlass
import com.example.ui.theme.GlassMath
import com.example.ui.theme.specularRim

// ============================================================================
// Cove — Cobalt Glass Home (S3)
// يطابق المرجع (Image_2_(3).html + الصورة) حرفيًا، ويعيد استخدام منطق التطبيق
// القائم (ViewModels) دون كتابة منطق تنزيل/فحص جديد.
// التخطيط: عمود قابل للتمرير بارتفاع أدنى = المساحة المتاحة، وتوزيع
// SpaceBetween بين الكتل الخمس (4.1)، والدوك طبقة ثابتة (لا تتمرر).
// ============================================================================

enum class QuickMode { UHD, MP3 }

@Composable
fun CobaltHome(
    viewModel: DownloadViewModel,
    searchViewModel: SearchViewModel,
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
    onShowStarted: (Boolean) -> Unit,
    onSearchQuery: (String) -> Unit,
) {
    val scrapingState by viewModel.scrapingState.collectAsState()
    val searchSuggestions by searchViewModel.suggestions.collectAsState()
    val suggestionsActive by searchViewModel.searchSuggestionsActive.collectAsState()
    val suggestionsLoading by searchViewModel.suggestionsLoading.collectAsState()
    val appSettings by com.example.data.AppSettingsStore.settings.collectAsState()
    var quickMode by remember(appSettings.defaultFormat) {
        mutableStateOf(
            if (appSettings.defaultFormat == com.example.data.DefaultDownloadFormat.AUDIO) QuickMode.MP3
            else QuickMode.UHD
        )
    }
    var pasteToast by remember { mutableStateOf(false) }
    var emptyToast by remember { mutableStateOf(false) }
    var showTerms by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    var searchFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboardManager.current

    // توست اللصق يختفي بعد ثانيتين (مطابق لسلوك HTML).
    LaunchedEffect(pasteToast) {
        if (pasteToast) {
            kotlinx.coroutines.delay(2000)
            pasteToast = false
        }
    }
    LaunchedEffect(emptyToast) {
        if (emptyToast) {
            kotlinx.coroutines.delay(2000)
            emptyToast = false
        }
    }

    val scrollState = rememberScrollState()
    val homeBackdrop = rememberProgressiveBlurBackdrop()
    val homeInvalidationKey: () -> Any = {
        scrollState.value.toLong() xor scrapingState.hashCode().toLong()
    }
    val isScrolled by remember { derivedStateOf { scrollState.value > 8 } }

    Box(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0f)
                .progressiveBlurBackdrop(homeBackdrop, homeInvalidationKey)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                    )
                )
                .navigationBarsPadding()
        ) {
            val availableHeight = maxHeight

            // المحتوى القابل للتمرير موزع بتناسق رأسي كامل داخل المساحة الآمنة
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp)
                    .padding(top = 12.dp, bottom = 104.dp)
                    .defaultMinSize(minHeight = (availableHeight - 116.dp).coerceAtLeast(0.dp)),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 1) الترويسة في أعلى الصفحة
                CobaltTopBar()

            // 2) منتصف الصفحة تمامًا: كتلة الهيرو (النص) وخانة البحث والنتائج
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 2) الهيرو (النصوص والعناوين)
                CobaltHero()
                Spacer(Modifier.height(18.dp))

                // 3) شريط البحث بتصميم الكبسولة الزجاجية
                CobaltSearchBar(
                    value = viewModel.inputUrl,
                    suggestions = searchSuggestions,
                    suggestionsActive = suggestionsActive,
                    suggestionsLoading = suggestionsLoading,
                    searchFocused = searchFocused,
                    onSearchFocusChanged = { searchFocused = it },
                    onValueChange = {
                        viewModel.setUrl(it)
                        val trimmed = it.trim()
                        if (trimmed.isNotEmpty() && isSupportedUrlInput(trimmed)) {
                            searchViewModel.onQueryChange("", fetchAutocomplete = false)
                        } else {
                            searchViewModel.onQueryChange(it)
                        }
                    },
                    onSuggestionClick = { suggestion ->
                        viewModel.setUrl(suggestion)
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                        onSearchQuery(suggestion)
                    },
                    onSearch = {
                        val q = viewModel.inputUrl.trim()
                        when {
                            q.isBlank() -> { emptyToast = true; runCatching { focusRequester.requestFocus() } }
                            else -> {
                                focusManager.clearFocus(force = true)
                                keyboardController?.hide()
                                if (isSupportedUrlInput(q)) {
                                    viewModel.fetchMedia()
                                } else {
                                    onSearchQuery(q)
                                }
                            }
                        }
                    },
                    onPaste = {
                        val clip = clipboard.getText()?.text.orEmpty()
                        if (clip.isNotBlank()) {
                            viewModel.setUrl(clip)
                            pasteToast = true
                            if (isSupportedUrlInput(clip.trim())) {
                                viewModel.fetchMedia()
                            }
                        }
                        runCatching { focusRequester.requestFocus() }
                    },
                    pasteToast = pasteToast,
                    emptyToast = emptyToast,
                    focusRequester = focusRequester,
                )
                Spacer(Modifier.height(16.dp))

                // D1: بطاقة إذن المجلد — تظهر فقط عند غياب الإذن
                if (!hasPermission) {
                    CobaltPermissionCard(onRequestPermission)
                    Spacer(Modifier.height(16.dp))
                }

                // D2/D3: بطاقة المعاينة / التحميل / الخطأ
                AnimatedVisibility(
                    visible = scrapingState is ScrapingState.Success || scrapingState is ScrapingState.Error || scrapingState is ScrapingState.Loading,
                    enter = fadeIn(tween(250)) + slideInVertically(tween(250)) { it / 2 },
                    exit = fadeOut(tween(200)) + slideOutVertically(tween(200)) { it / 2 },
                ) {
                    Column {
                        when (val s = scrapingState) {
                            is ScrapingState.Loading -> CobaltLoadingCard()
                            is ScrapingState.Success -> CobaltPreviewCard(
                                media = s.media,
                                defaultAudioOnly = quickMode == QuickMode.MP3,
                                onStartDownloads = { requests ->
                                    requests.forEach { r ->
                                        viewModel.downloadUrl(
                                            title = r.title,
                                            url = r.url,
                                            isVideo = r.isVideo,
                                            isAudioOnly = r.isAudioOnly,
                                            thumbnailUrl = r.thumbnailUrl,
                                            sourceUrl = r.sourceUrl
                                        )
                                    }
                                    onShowStarted(true)
                                }
                            )
                            is ScrapingState.Error -> CobaltErrorCard(s.message)
                            else -> {}
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }

            // 3) أسفل الصفحة: رابط الشروط فقط بعد حذف زر التنزيل السريع غير الضروري
            CobaltFootnote(onTerms = { showTerms = true })
            }
        }

        CoveProgressiveTopBlur(
            backdropLayer = homeBackdrop,
            invalidationKey = homeInvalidationKey,
            visible = isScrolled,
            edgeTailHeight = 56.dp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .zIndex(1f)
        )

        if (showTerms) CobaltTermsSheet(onDismiss = { showTerms = false })
    }
}

// ----------------------------------------------------------------------------
// الترويسة
// ----------------------------------------------------------------------------
@Composable
internal fun CobaltTopBar() {
    val colors = CoveColors
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        Text(
            text = "Cove",
            fontFamily = CoveBrand,
            fontWeight = FontWeight.SemiBold,
            fontSize = 18.sp,
            letterSpacing = (-0.025).sp,
            color = colors.textPrimary
        )
    }
}

private fun isSupportedUrlInput(text: String): Boolean {
    if (android.util.Patterns.WEB_URL.matcher(text).matches()) return true
    return Regex("https?://[\\w\\-]+(\\.[\\w\\-]+)+[/#?]?\\S*", RegexOption.IGNORE_CASE).containsMatchIn(text)
}

// ----------------------------------------------------------------------------
// الهيرو
// ----------------------------------------------------------------------------
@Composable
private fun CobaltHero() {
    val colors = CoveColors
    val heroBrush = Brush.horizontalGradient(
        listOf(colors.heroGradStart, colors.heroGradMid, colors.heroGradEnd)
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.hero_title_line_1),
            fontFamily = CoveArabic,
            fontWeight = ArabicHeaviest,
            fontSize = 30.sp,
            lineHeight = 37.5.sp,
            letterSpacing = (-0.025).sp,
            color = colors.textPrimary,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(R.string.hero_title_line_2),
            fontFamily = CoveArabic,
            fontWeight = ArabicHeaviest,
            fontSize = 30.sp,
            lineHeight = 37.5.sp,
            letterSpacing = (-0.025).sp,
            style = TextStyle(brush = heroBrush),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.hero_subtitle),
            fontFamily = CoveArabic,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 22.75.sp,
            color = colors.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp)
        )
    }
}

// ----------------------------------------------------------------------------
// شريط البحث
// ----------------------------------------------------------------------------
@Composable
private fun CobaltSearchBar(
    value: String,
    suggestions: List<String>,
    suggestionsActive: Boolean,
    suggestionsLoading: Boolean,
    searchFocused: Boolean,
    onSearchFocusChanged: (Boolean) -> Unit,
    onValueChange: (String) -> Unit,
    onSuggestionClick: (String) -> Unit,
    onSearch: () -> Unit,
    onPaste: () -> Unit,
    pasteToast: Boolean,
    emptyToast: Boolean,
    focusRequester: FocusRequester,
) {
    val colors = CoveColors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .specularRim(
                    target = CoveRimTarget.SEARCH_BAR_CAPSULE,
                    capsule = true,
                    radius = 30.dp
                )
                .glassSurface(
                    fillColor = if (searchFocused) colors.searchBarFocused else colors.searchBar,
                    tintAlpha = if (searchFocused) 1f else colors.glassCapsuleAlpha,
                    radius = 30.dp,
                    capsule = true,
                    borderColor = colors.borderStandard,
                    borderWidth = if (colors.isDark) 0.dp else 0.8.dp,
                    rimWidth = 0.dp,
                    disableNativeRim = true
                )
                .clip(CircleShape)
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // زر اللصق/النسخ (يمين في RTL — البارز)
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(colors.accentPrimary, colors.accentPrimaryEnd)))
                    .pressClickEffect(onPaste),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.ContentPaste,
                    contentDescription = "لصق",
                    tint = colors.onAccentPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
            // حقل الإدخال
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = colors.textPrimary, fontSize = 12.sp, fontFamily = CoveArabic),
                cursorBrush = SolidColor(colors.accentGlow),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .onFocusChanged { onSearchFocusChanged(it.isFocused) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(
                                text = stringResource(R.string.search_input_placeholder),
                                color = colors.textSecondary,
                                fontSize = 12.sp,
                                fontFamily = CoveArabic
                            )
                        }
                        inner()
                    }
                }
            )
            // زر البحث (يسار في RTL)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .pressClickEffect(onSearch),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "بحث",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        if (suggestionsActive) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .height(0.5.dp)
                    .background(colors.borderStandard)
            )
            SearchSuggestionsPanel(
                suggestions = suggestions,
                loading = suggestionsLoading,
                topCornerRadius = 30.dp,
                onSelect = onSuggestionClick
            )
        }

        // التوست
        Box(modifier = Modifier.fillMaxWidth().height(22.dp), contentAlignment = Alignment.TopCenter) {
            androidx.compose.animation.AnimatedVisibility(visible = pasteToast, enter = fadeIn(tween(300)), exit = fadeOut(tween(300))) {
                Text(
                    text = stringResource(R.string.paste_toast_success),
                    color = colors.accentGlow,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = CoveArabic
                )
            }
            androidx.compose.animation.AnimatedVisibility(visible = emptyToast, enter = fadeIn(tween(300)), exit = fadeOut(tween(300))) {
                Text(
                    text = "الصق رابطًا أولًا",
                    color = colors.accentGlow,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = CoveArabic
                )
            }
        }
    }
}

// ----------------------------------------------------------------------------
// البطاقة الزجاجية الكبرى
// ----------------------------------------------------------------------------

@Composable
private fun SegmentedPill(label: String, active: Boolean, onClick: () -> Unit) {
    val colors = CoveColors
    val modifier = if (active) {
        Modifier
            .clip(CircleShape)
            .background(Brush.horizontalGradient(listOf(colors.accentPrimary, colors.accentPrimaryEnd)))
            .pressClickEffect(onClick)
            .padding(horizontal = 20.dp, vertical = 6.dp)
    } else {
        Modifier
            .clip(CircleShape)
            .pressClickEffect(onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp)
    }
    Text(
        text = label,
        color = if (active) colors.onAccentPrimary else colors.textSecondary,
        fontSize = 12.sp,
        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
        fontFamily = CoveArabic,
        modifier = modifier
    )
}

private enum class FeatureBadge { LOCK, CHECK }


// ----------------------------------------------------------------------------
// تذييل الصفحة — رابط الشروط الخفيف
// ----------------------------------------------------------------------------
@Composable
private fun CobaltFootnote(onTerms: () -> Unit) {
    val colors = CoveColors
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
    ) {
        Text(
            text = stringResource(R.string.footnote_pre),
            color = colors.textSecondary,
            fontSize = 11.sp,
            lineHeight = 17.9.sp,
            fontFamily = CoveArabic
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = stringResource(R.string.footnote_terms_link),
            color = colors.accentGlow,
            fontSize = 11.sp,
            fontFamily = CoveArabic,
            modifier = Modifier.pressClickEffect(onTerms)
        )
        Text(text = ".", color = colors.textSecondary, fontSize = 11.sp, fontFamily = CoveArabic)
    }
}

// ----------------------------------------------------------------------------
// بطاقة إذن المجلد (D1)
// ----------------------------------------------------------------------------
@Composable
fun CobaltPermissionCard(onRequest: () -> Unit) {
    val colors = CoveColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlass(
                fillColor = colors.glassFill,
                washAlpha = colors.glassCardWashAlpha,
                capsule = true,
                radius = 28.dp,
                borderColor = colors.borderStandard,
                borderWidth = 0.8.dp,
                rimLightAlpha = 0f,
                pressFeedback = false
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(colors.badgeSoftBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.FolderOpen,
                contentDescription = null,
                tint = colors.accentGlow,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(14.dp))
        Text(
            text = stringResource(R.string.permission_title),
            color = colors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = CoveArabic,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .height(40.dp)
                .clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(colors.accentPrimary, colors.accentPrimaryEnd)))
                .pressClickEffect(onRequest)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.permission_btn),
                color = colors.onAccentPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = CoveArabic
            )
        }
    }
}

// ----------------------------------------------------------------------------
// بطاقات المعاينة / الخطأ / التحميل (Cobalt)
// ----------------------------------------------------------------------------
@Composable
private fun CobaltLoadingCard() {
    val colors = CoveColors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.cardAlpha)
            .border(1.dp, colors.borderStandard, RoundedCornerShape(20.dp))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = colors.accentPrimary)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.analyzing_link), color = colors.textSecondary, fontSize = 13.sp, fontFamily = CoveArabic)
        }
    }
}

@Composable
private fun CobaltErrorCard(message: String) {
    val colors = CoveColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.cardAlpha)
            .border(1.dp, colors.errorContainer, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(36.dp).clip(CircleShape).background(colors.errorContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = Icons.Default.Error, contentDescription = null, tint = colors.error, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(message, color = colors.error, fontSize = 13.sp, fontFamily = CoveArabic, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun CobaltPreviewCard(
    media: com.example.domain.ScrapedMedia,
    defaultAudioOnly: Boolean,
    onStartDownloads: (List<DownloadRequest>) -> Unit,
) {
    val colors = CoveColors
    val hasCarousel = media.items.size > 1
    var audioOnly by remember(media.sourceUrl, media.mediaUrl, media.isVideo, defaultAudioOnly) {
        mutableStateOf(media.isVideo && defaultAudioOnly)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CG.RadiusCard))
            .background(colors.cardAlpha)
            .border(1.dp, colors.borderStandard, RoundedCornerShape(CG.RadiusCard))
            .padding(20.dp)
            .testTag("cobalt_preview_card")
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val previewThumb = media.thumbnailUrl.ifBlank {
                if (!media.isVideo) media.mediaUrl else ""
            }
            if (previewThumb.isNotBlank()) {
                AsyncImage(
                    model = previewThumb,
                    contentDescription = media.title,
                    modifier = Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceSubtle),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (media.isVideo) Icons.Default.PlayArrow else Icons.Default.Image,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = media.title,
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = CoveArabic,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                val kindBadgeText = when {
                    hasCarousel -> "منشور متعدد (${media.items.size})"
                    media.isVideo -> stringResource(R.string.preview_video)
                    else -> stringResource(R.string.preview_image)
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.badgeSoftBg)
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = kindBadgeText,
                        color = colors.accentGlow,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = CoveArabic
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        if (hasCarousel) {
            var selectedUrls by remember(media.sourceUrl, media.items) {
                mutableStateOf(media.items.map { it.url }.toSet())
            }
            val selectAll = selectedUrls.size == media.items.size

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        selectedUrls = if (selectAll) emptySet() else media.items.map { it.url }.toSet()
                    }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (selectAll) colors.accentPrimary else Color.Transparent)
                        .border(1.5.dp, if (selectAll) colors.accentPrimary else colors.textSecondary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (selectAll) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = colors.onAccentPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "تحديد الكل (${selectedUrls.size}/${media.items.size})",
                    color = colors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = CoveArabic
                )
            }

            Spacer(Modifier.height(8.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                media.items.chunked(3).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { item ->
                            val isSelected = selectedUrls.contains(item.url)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.surfaceSubtle)
                                    .border(
                                        width = if (isSelected) 1.5.dp else 0.75.dp,
                                        color = if (isSelected) colors.accentPrimary else colors.borderStandard,
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                    .clickable {
                                        selectedUrls = if (isSelected) selectedUrls - item.url else selectedUrls + item.url
                                    }
                            ) {
                                val itemThumb = item.thumbnailUrl.ifBlank { if (!item.isVideo) item.url else "" }
                                if (itemThumb.isNotBlank()) {
                                    AsyncImage(
                                        model = itemThumb,
                                        contentDescription = item.title,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (item.isVideo) Icons.Default.PlayArrow else Icons.Default.Image,
                                            contentDescription = null,
                                            tint = colors.textSecondary,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .padding(6.dp)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(if (isSelected) colors.accentPrimary else Color.Black.copy(alpha = 0.45f))
                                        .border(1.2.dp, if (isSelected) colors.accentPrimary else Color.White.copy(alpha = 0.75f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = colors.onAccentPrimary,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                                if (item.isVideo) {
                                    Box(
                                        modifier = Modifier
                                            .padding(6.dp)
                                            .size(22.dp)
                                            .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                                            .align(Alignment.BottomStart),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                        val emptySpaces = 3 - rowItems.size
                        if (emptySpaces > 0) {
                            repeat(emptySpaces) { Spacer(modifier = Modifier.weight(1f)) }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            val hasSelection = selectedUrls.isNotEmpty()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(CircleShape)
                    .background(
                        if (hasSelection) Brush.horizontalGradient(listOf(colors.accentPrimary, colors.accentPrimaryEnd))
                        else Brush.horizontalGradient(listOf(colors.surfaceSubtle, colors.surfaceSubtle))
                    )
                    .then(
                        if (hasSelection) {
                            Modifier.pressClickEffect {
                                val originalLink = media.sourceUrl.ifBlank { media.mediaUrl }
                                val isCaptionNamed = com.example.data.InstagramTitle.isCaptionNamedSource(originalLink)
                                val requests = media.items
                                    .filter { selectedUrls.contains(it.url) }
                                    .map { item ->
                                        DownloadRequest(
                                            title = if (isCaptionNamed) item.title else media.title,
                                            url = item.url,
                                            isVideo = item.isVideo,
                                            isAudioOnly = false,
                                            thumbnailUrl = item.thumbnailUrl.ifBlank { media.thumbnailUrl },
                                            sourceUrl = originalLink
                                        )
                                    }
                                onStartDownloads(requests)
                            }
                        } else Modifier
                    )
                    .testTag("preview_download_button"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.btn_download),
                    color = if (hasSelection) colors.onAccentPrimary else colors.textMuted,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = CoveArabic
                )
            }
        } else if (media.isVideo) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.segTrack)
                    .border(1.dp, colors.borderSubtle, CircleShape)
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SegmentedPill(label = stringResource(R.string.preview_video), active = !audioOnly, onClick = { audioOnly = false })
                SegmentedPill(label = stringResource(R.string.download_audio_only), active = audioOnly, onClick = { audioOnly = true })
            }
            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(colors.accentPrimary, colors.accentPrimaryEnd)))
                    .pressClickEffect {
                        onStartDownloads(
                            listOf(
                                DownloadRequest(
                                    title = media.title,
                                    url = media.mediaUrl,
                                    isVideo = !audioOnly,
                                    isAudioOnly = audioOnly,
                                    thumbnailUrl = media.thumbnailUrl,
                                    sourceUrl = media.sourceUrl.ifBlank { media.mediaUrl }
                                )
                            )
                        )
                    }
                    .testTag("preview_download_button"),
                contentAlignment = Alignment.Center
            ) {
                Text(stringResource(R.string.btn_download), color = colors.onAccentPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFamily = CoveArabic)
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(colors.segTrack)
                    .border(1.dp, colors.borderSubtle, CircleShape)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Image,
                    contentDescription = null,
                    tint = colors.accentGlow,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "تحميل الصورة بدقة كاملة",
                    color = colors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = CoveArabic
                )
            }
            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(colors.accentPrimary, colors.accentPrimaryEnd)))
                    .pressClickEffect {
                        onStartDownloads(
                            listOf(
                                DownloadRequest(
                                    title = media.title,
                                    url = media.mediaUrl,
                                    isVideo = false,
                                    isAudioOnly = false,
                                    thumbnailUrl = media.thumbnailUrl.ifBlank { media.mediaUrl },
                                    sourceUrl = media.sourceUrl.ifBlank { media.mediaUrl }
                                )
                            )
                        )
                    }
                    .testTag("preview_download_button"),
                contentAlignment = Alignment.Center
            ) {
                Text(stringResource(R.string.download_image), color = colors.onAccentPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFamily = CoveArabic)
            }
        }
    }
}

// ----------------------------------------------------------------------------
// ورقة شروط الخدمة (D8)
// ----------------------------------------------------------------------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CobaltTermsSheet(onDismiss: () -> Unit) {
    val colors = CoveColors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.elevated,
        contentColor = colors.textPrimary,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 40.dp)) {
            Text(stringResource(R.string.dialog_terms_title), color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = CoveArabic)
            Spacer(Modifier.height(12.dp))
            Text(
                "يُستخدم التطبيق للتنزيل الشخصي فقط. أنت المسؤول عن احترام حقوق النشر وشروط المنصات التي تحمّل منها.",
                color = colors.textSecondary,
                fontSize = 14.sp,
                lineHeight = 22.sp,
                fontFamily = CoveArabic
            )
            Spacer(Modifier.height(20.dp))
            Box(
                modifier = Modifier.fillMaxWidth().height(50.dp)
                    .clip(CircleShape).background(colors.accentPrimary)
                    .pressClickEffect(onDismiss),
                contentAlignment = Alignment.Center
            ) {
                Text(stringResource(R.string.dialog_terms_close), color = colors.onAccentPrimary, fontWeight = FontWeight.Bold, fontFamily = CoveArabic)
            }
        }
    }
}

