package com.example

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.HistoryToggleOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.AppSettingsStore
import com.example.ui.theme.CG
import com.example.ui.theme.CoveArabic
import com.example.ui.theme.CoveBrand
import com.example.ui.theme.CoveColors
import com.example.ui.theme.CoveProgressiveTopBlur
import com.example.ui.theme.CoveRimTarget
import com.example.ui.theme.GlassMaterial
import com.example.ui.theme.glass
import com.example.ui.theme.progressiveBlurBackdrop
import com.example.ui.theme.rememberProgressiveBlurBackdrop
import com.example.ui.theme.specularRim

@Composable
internal fun SettingsScreen(
    searchViewModel: SearchViewModel,
    onOpenWhatsAppStatuses: () -> Unit = {},
    settingsViewModel: SettingsViewModel = viewModel()
) {
    val context = LocalContext.current
    val colors = CoveColors
    val settings by AppSettingsStore.settings.collectAsState()
    val storageStats by settingsViewModel.storageStats.collectAsState()
    val extractorState by settingsViewModel.extractorState.collectAsState()
    val isClearingCache by settingsViewModel.isClearingCache.collectAsState()
    val searchHistory by searchViewModel.searchHistory.collectAsState()

    var showTermsSheet by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    var showClearCacheDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        settingsViewModel.refreshStorageAndCacheStats()
    }

    val listState = rememberLazyListState()
    val backdrop = rememberProgressiveBlurBackdrop()
    val invalidationKey: () -> Any = {
        (listState.firstVisibleItemIndex.toLong() shl 32) or
            (listState.firstVisibleItemScrollOffset.toLong() and 0xFFFFFFFFL) xor
            settings.hashCode().toLong()
    }
    val isScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 12
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0f)
                .progressiveBlurBackdrop(backdrop, invalidationKey)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .background(Color.Transparent),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 4.dp,
                bottom = 140.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "settings_status_spacer") {
                Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            }

            // Header matching MyFilesScreen
            item(key = "settings_header") {
                Text(
                    text = "الإعدادات",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp)
                )
            }

            // Live Storage & System Telemetry Hero Card
            item(key = "settings_storage_hero") {
                StorageHeroGlassCard(stats = storageStats)
            }

            // Privacy, Search & Storage Management Section
            item(key = "settings_privacy_storage_section") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        title = "الخصوصية والتخزين والنظام",
                        icon = Icons.Rounded.SdStorage
                    )
                    SettingsGlassGroupCard {
                        SettingsSwitchRow(
                            icon = Icons.Rounded.HistoryToggleOff,
                            title = "حفظ سجل البحث",
                            subtitle = "تذكر آخر عبارات البحث للوصول السريع لاحقاً",
                            checked = settings.saveSearchHistory,
                            onCheckedChange = { AppSettingsStore.setSaveSearchHistory(context, it) },
                            testTag = "settings_save_history_switch"
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = colors.divider
                        )

                        SettingsActionRow(
                            icon = Icons.Rounded.DeleteSweep,
                            title = "مسح سجل البحث",
                            subtitle = if (searchHistory.isEmpty()) "السجل فارغ حالياً" else "حذف ${searchHistory.size} عمليات بحث محفوظة",
                            trailingBadge = if (searchHistory.isEmpty()) "فارغ" else "مسح (${searchHistory.size})",
                            enabled = searchHistory.isNotEmpty(),
                            isDestructive = searchHistory.isNotEmpty(),
                            onClick = { showClearHistoryDialog = true },
                            testTag = "settings_clear_history_btn"
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = colors.divider
                        )

                        SettingsActionRow(
                            icon = Icons.Rounded.CleaningServices,
                            title = "تنظيف الذاكرة المؤقتة",
                            subtitle = "إزالة صور المعاينة والملفات المؤقتة دون المساس بتنزيلاتك",
                            trailingBadge = null,
                            enabled = !isClearingCache,
                            onClick = { showClearCacheDialog = true },
                            testTag = "settings_clear_cache_btn",
                            trailingSlot = {
                                if (isClearingCache) {
                                    CircularProgressIndicator(
                                        color = colors.accentGlow,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(20.dp)
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .specularRim(
                                                target = CoveRimTarget.SETTINGS_CAPSULE,
                                                capsule = true,
                                                radius = 16.dp
                                            )
                                            .clip(CircleShape)
                                            .background(colors.surfaceSubtle)
                                            .border(0.7.dp, colors.borderStandard, CircleShape)
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = formatStorageSize(storageStats.cacheBytes),
                                            color = colors.textPrimary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = CoveBrand
                                        )
                                    }
                                }
                            }
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = colors.divider
                        )

                        val extractorSubtitle = when (val st = extractorState) {
                            is ExtractorUpdateState.Updating -> "جاري الاتصال وجلب أحدث قواعد الاستخراج..."
                            is ExtractorUpdateState.Success -> st.message
                            is ExtractorUpdateState.Error -> st.message
                            is ExtractorUpdateState.Idle -> "تحديث تعريفات YouTube ووسائط المنصات الاجتماعية"
                        }
                        SettingsActionRow(
                            icon = Icons.Rounded.Bolt,
                            title = "تحديث محرك الاستخراج",
                            subtitle = extractorSubtitle,
                            trailingBadge = null,
                            enabled = extractorState !is ExtractorUpdateState.Updating,
                            onClick = { settingsViewModel.updateExtractorEngine() },
                            testTag = "settings_update_extractor_btn",
                            trailingSlot = {
                                if (extractorState is ExtractorUpdateState.Updating) {
                                    CircularProgressIndicator(
                                        color = colors.accentGlow,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(20.dp)
                                    )
                                } else {
                                    val pillText = when (extractorState) {
                                        is ExtractorUpdateState.Success -> "محدّث"
                                        is ExtractorUpdateState.Error -> "إعادة"
                                        else -> "فحص الآن"
                                    }
                                    Box(
                                        modifier = Modifier
                                            .specularRim(
                                                target = CoveRimTarget.SETTINGS_CAPSULE,
                                                capsule = true,
                                                radius = 16.dp
                                            )
                                            .clip(CircleShape)
                                            .background(colors.badgeSoftBg)
                                            .border(0.7.dp, colors.badgeBorder, CircleShape)
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = pillText,
                                            color = colors.accentGlow,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = CoveArabic
                                        )
                                    }
                                }
                            }
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = colors.divider
                        )

                        SettingsActionRow(
                            icon = Icons.Rounded.NotificationsActive,
                            title = "إشعارات التنزيل والنظام",
                            subtitle = "التحكم في صوت وتنبيهات شريط التقدم واكتمال الملفات",
                            trailingBadge = "فتح",
                            onClick = {
                                runCatching {
                                    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        }
                                    } else {
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                            data = android.net.Uri.parse("package:${context.packageName}")
                                        }
                                    }
                                    context.startActivity(intent)
                                }.onFailure {
                                    Toast.makeText(context, "تعذر فتح إعدادات النظام", Toast.LENGTH_SHORT).show()
                                }
                            },
                            testTag = "settings_notifications_btn"
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = colors.divider
                        )

                        SettingsActionRow(
                            icon = Icons.Rounded.PhotoLibrary,
                            title = "ستوريات واتساب",
                            subtitle = "عرض وحفظ الصور والفيديوهات المخزّنة على الجهاز",
                            trailingBadge = "فتح",
                            onClick = onOpenWhatsAppStatuses,
                            testTag = "settings_whatsapp_statuses_btn"
                        )
                    }
                }
            }

            // 4. Ethics & About Cove Section
            item(key = "settings_about_section") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        title = "الأمان والهوية",
                        icon = Icons.Rounded.Info
                    )
                    SettingsGlassGroupCard {
                        SettingsActionRow(
                            icon = Icons.Rounded.Shield,
                            title = "درع المحتوى الأخلاقي",
                            subtitle = "حماية تلقائية تحجب الأغاني والمحتوى الموسيقي أثناء البحث واللصق",
                            trailingBadge = null,
                            onClick = {
                                Toast.makeText(
                                    context,
                                    "درع الحماية الأخلاقية مفعّل لحمايتك أثناء الاستخدام",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            testTag = "settings_content_shield_row",
                            trailingSlot = {
                                Row(
                                    modifier = Modifier
                                        .specularRim(
                                            target = CoveRimTarget.SETTINGS_CAPSULE,
                                            capsule = true,
                                            radius = 16.dp
                                        )
                                        .clip(CircleShape)
                                        .background(colors.success.copy(alpha = 0.16f))
                                        .border(0.7.dp, colors.success.copy(alpha = 0.4f), CircleShape)
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.VerifiedUser,
                                        contentDescription = null,
                                        tint = colors.success,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "مفعّل",
                                        color = colors.success,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = CoveArabic
                                    )
                                }
                            }
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = colors.divider
                        )

                        SettingsActionRow(
                            icon = Icons.Rounded.Description,
                            title = "شروط الخدمة والخصوصية",
                            subtitle = "الاستخدام الشخصي واحترام حقوق الملكية الفكرية",
                            trailingBadge = "عرض",
                            onClick = { showTermsSheet = true },
                            testTag = "settings_terms_btn"
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = colors.divider
                        )

                        SettingsActionRow(
                            icon = Icons.Rounded.AutoAwesome,
                            title = "محرك Cove للوسائط",
                            subtitle = "NewPipe • yt-dlp • FFmpeg • Cobalt Glass",
                            trailingBadge = "v${BuildConfig.VERSION_NAME}",
                            onClick = {},
                            testTag = "settings_version_row"
                        )
                    }
                }
            }
        }

        CoveProgressiveTopBlur(
            backdropLayer = backdrop,
            invalidationKey = invalidationKey,
            visible = isScrolled,
            edgeTailHeight = 56.dp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .zIndex(1f)
        )

        if (showTermsSheet) {
            CobaltTermsSheet(onDismiss = { showTermsSheet = false })
        }

        if (showClearHistoryDialog) {
            CoveConfirmActionDialog(
                icon = Icons.Rounded.DeleteSweep,
                title = "مسح سجل البحث؟",
                description = "سيتم حذف جميع عبارات البحث المحفوظة (${searchHistory.size}) من جهازك بشكل نهائي.",
                confirmText = "مسح السجل",
                isDestructive = true,
                onDismiss = { showClearHistoryDialog = false },
                onConfirm = {
                    searchViewModel.clearSearchHistory()
                    Toast.makeText(context, "تم مسح سجل البحث", Toast.LENGTH_SHORT).show()
                }
            )
        }

        if (showClearCacheDialog) {
            CoveConfirmActionDialog(
                icon = Icons.Rounded.CleaningServices,
                title = "تنظيف الذاكرة المؤقتة؟",
                description = "سيتم حذف الملفات المؤقتة (${formatStorageSize(storageStats.cacheBytes)}) لتوفير المساحة دون التأثير على تنزيلاتك.",
                confirmText = "تنظيف الآن",
                isDestructive = false,
                onDismiss = { showClearCacheDialog = false },
                onConfirm = {
                    settingsViewModel.clearAppCache { msg ->
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            )
        }
    }
}

@Composable
private fun StorageHeroGlassCard(
    stats: StorageStats
) {
    val colors = CoveColors
    val totalMedia = stats.totalMediaBytes.coerceAtLeast(1L)
    val videoFrac = if (stats.totalMediaBytes > 0L) (stats.videoBytes.toFloat() / totalMedia).coerceIn(0f, 1f) else 0f
    val audioFrac = if (stats.totalMediaBytes > 0L) (stats.audioBytes.toFloat() / totalMedia).coerceIn(0f, 1f) else 0f
    val imageFrac = if (stats.totalMediaBytes > 0L) (stats.imageBytes.toFloat() / totalMedia).coerceIn(0f, 1f) else 0f

    val videoColor = colors.accentPrimary
    val audioColor = colors.accentGlow
    val imageColor = colors.success

    val shape = RoundedCornerShape(CG.RadiusCard)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glass(GlassMaterial.REGULAR, shape)
            .clip(shape)
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            colors.bloomCenter.copy(alpha = if (colors.isDark) 0.16f else 0.14f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.15f, size.height * 0.1f),
                        radius = size.width * 0.78f
                    )
                )
            }
            .testTag("settings_storage_hero_card")
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Editorial Top Telemetry Row: Primary Metric + Architectural Radial Donut Gauge
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "مكتبة Cove والتخزين",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = CoveArabic
                )

                Text(
                    text = if (stats.isLoading) "..." else formatStorageSize(stats.totalMediaBytes),
                    color = colors.textPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = CoveBrand,
                    letterSpacing = (-0.5).sp,
                    maxLines = 1
                )

                val metaLine = buildString {
                    if (stats.isLoading) {
                        append("جاري تحليل ملفات المكتبة...")
                    } else {
                        append("${stats.totalMediaCount} ملف محفوظ")
                        if (stats.availableBytes > 0L) {
                            append("  •  متاح ${formatStorageSize(stats.availableBytes)}")
                        }
                    }
                }
                Text(
                    text = metaLine,
                    color = colors.textMuted,
                    fontSize = 11.sp,
                    fontFamily = CoveArabic,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Radial Donut Gauge
            Box(
                modifier = Modifier.size(66.dp),
                contentAlignment = Alignment.Center
            ) {
                val trackColor = colors.segTrack
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeWidth = 6.dp.toPx()
                    val diameter = size.minDimension - strokeWidth
                    val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)
                    val arcSize = Size(diameter, diameter)
                    val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)

                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = stroke
                    )

                    if (stats.totalMediaBytes > 0L) {
                        val gapAngle = if (listOf(videoFrac, audioFrac, imageFrac).count { it > 0.02f } > 1) 10f else 0f
                        var currentStart = -90f
                        val segments = listOf(
                            videoFrac to videoColor,
                            audioFrac to audioColor,
                            imageFrac to imageColor
                        ).filter { it.first > 0.02f }

                        val totalGap = gapAngle * segments.size
                        val usableDegrees = (360f - totalGap).coerceAtLeast(180f)
                        segments.forEach { (frac, segColor) ->
                            val sweep = (frac * usableDegrees).coerceAtLeast(8f)
                            drawArc(
                                color = segColor,
                                startAngle = currentStart,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = stroke
                            )
                            currentStart += sweep + gapAngle
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(colors.badgeSoftBg)
                        .border(0.6.dp, colors.badgeBorder, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = colors.accentGlow,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Precision Segmented Linear Bar with Luminous Gaps
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(colors.segTrack)
        ) {
            if (stats.totalMediaBytes > 0L) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    if (videoFrac > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(videoFrac)
                                .clip(CircleShape)
                                .background(videoColor)
                        )
                    }
                    if (audioFrac > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(audioFrac)
                                .clip(CircleShape)
                                .background(audioColor)
                        )
                    }
                    if (imageFrac > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(imageFrac)
                                .clip(CircleShape)
                                .background(imageColor)
                        )
                    }
                }
            }
        }

        // Unified Architectural 3-Column Breakdown Tray
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.surfaceSubtle.copy(alpha = if (colors.isDark) 0.58f else 0.72f))
                .border(0.5.dp, colors.borderSubtle, RoundedCornerShape(20.dp))
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StorageBreakdownColumn(
                label = "فيديو",
                sizeText = formatStorageSize(stats.videoBytes),
                countText = "${stats.videoCount} ملف",
                dotColor = videoColor,
                modifier = Modifier.weight(1f)
            )
            VerticalDivider(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(vertical = 4.dp),
                thickness = 0.5.dp,
                color = colors.borderSubtle
            )
            StorageBreakdownColumn(
                label = "صوت",
                sizeText = formatStorageSize(stats.audioBytes),
                countText = "${stats.audioCount} ملف",
                dotColor = audioColor,
                modifier = Modifier.weight(1f)
            )
            VerticalDivider(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(vertical = 4.dp),
                thickness = 0.5.dp,
                color = colors.borderSubtle
            )
            StorageBreakdownColumn(
                label = "صور",
                sizeText = formatStorageSize(stats.imageBytes),
                countText = "${stats.imageCount} ملف",
                dotColor = imageColor,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun StorageBreakdownColumn(
    label: String,
    sizeText: String,
    countText: String,
    dotColor: Color,
    modifier: Modifier = Modifier
) {
    val colors = CoveColors
    Column(
        modifier = modifier.padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                color = colors.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = CoveArabic
            )
        }
        Text(
            text = sizeText,
            color = colors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = CoveBrand,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = countText,
            color = colors.textMuted,
            fontSize = 10.sp,
            fontFamily = CoveArabic,
            maxLines = 1
        )
    }
}
