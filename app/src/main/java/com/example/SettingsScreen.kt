package com.example

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.HistoryToggleOff
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.AppSettingsStore
import com.example.data.DefaultDownloadFormat
import com.example.data.ThemeMode
import com.example.data.VideoQualityPref
import com.example.ui.theme.CG
import com.example.ui.theme.CoveArabic
import com.example.ui.theme.CoveBrand
import com.example.ui.theme.CoveColors
import com.example.ui.theme.CoveProgressiveTopBlur
import com.example.ui.theme.CoveRimTarget
import com.example.ui.theme.GlassMaterial
import com.example.ui.theme.glass
import com.example.ui.theme.pressClickEffect
import com.example.ui.theme.progressiveBlurBackdrop
import com.example.ui.theme.rememberProgressiveBlurBackdrop
import com.example.ui.theme.specularRim

@Composable
internal fun SettingsScreen(
    searchViewModel: SearchViewModel,
    hasPermissionState: Boolean,
    onRequestPermission: () -> Unit,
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

            // Header matching MyFilesScreen with Cove Brand Pill
            item(key = "settings_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "الإعدادات",
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = colors.textPrimary
                        )
                        Text(
                            text = "تخصيص الهوية الزجاجية، محرك التنزيل، والخصوصية",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }

                    Spacer(Modifier.width(12.dp))

                    Box(
                        modifier = Modifier
                            .specularRim(
                                target = CoveRimTarget.SETTINGS_CAPSULE,
                                capsule = true,
                                radius = 16.dp
                            )
                            .clip(CircleShape)
                            .background(colors.badgeSoftBg)
                            .border(0.75.dp, colors.badgeBorder, CircleShape)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            color = colors.accentGlow,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = CoveBrand
                        )
                    }
                }
            }

            // Live Storage & System Telemetry Hero Card
            item(key = "settings_storage_hero") {
                StorageHeroGlassCard(
                    stats = storageStats,
                    hasPermission = hasPermissionState,
                    onRequestPermission = onRequestPermission
                )
            }

            // 1. Appearance & Liquid Glass Section
            item(key = "settings_appearance_section") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        title = "المظهر والهوية الزجاجية",
                        icon = Icons.Rounded.Palette
                    )
                    SettingsGlassGroupCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "الوضع اللوني للتطبيق",
                                    color = colors.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = CoveArabic
                                )
                                Text(
                                    text = "اختر بين الداكن OLED أو الفاتح البلوري أو متابعة النظام",
                                    color = colors.textSecondary,
                                    fontSize = 12.sp,
                                    fontFamily = CoveArabic
                                )
                            }

                            CoveSegmentedCapsuleBar(
                                options = listOf(
                                    ThemeMode.SYSTEM to ThemeMode.SYSTEM.labelAr,
                                    ThemeMode.DARK to ThemeMode.DARK.labelAr,
                                    ThemeMode.LIGHT to ThemeMode.LIGHT.labelAr
                                ),
                                selected = settings.themeMode,
                                onSelect = { mode -> AppSettingsStore.setThemeMode(context, mode) },
                                tagPrefix = "settings_theme_pill"
                            )
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = colors.divider
                        )

                        SettingsSwitchRow(
                            icon = Icons.Rounded.Contrast,
                            title = "تقليل شفافية الزجاج",
                            subtitle = "تعتيم الأسطح الزجاجية لوضوح أعلى وتباين أقوى للنصوص",
                            checked = settings.reducedGlassTransparency,
                            onCheckedChange = { AppSettingsStore.setReducedGlassTransparency(context, it) },
                            testTag = "settings_reduce_transparency_switch"
                        )
                    }
                }
            }

            // 2. Download Engine & Media Quality Section
            item(key = "settings_download_section") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        title = "محرك التنزيل وجودة الوسائط",
                        icon = Icons.Rounded.Tune
                    )
                    SettingsGlassGroupCard {
                        // Default Download Format Segmented Pill
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "النمط الافتراضي للتنزيل",
                                    color = colors.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = CoveArabic
                                )
                                Text(
                                    text = "يُحدد تلقائياً عند تحليل الروابط أو مشاركتها لسرعة البدء",
                                    color = colors.textSecondary,
                                    fontSize = 12.sp,
                                    fontFamily = CoveArabic
                                )
                            }

                            CoveSegmentedCapsuleBar(
                                options = listOf(
                                    DefaultDownloadFormat.VIDEO to DefaultDownloadFormat.VIDEO.labelAr,
                                    DefaultDownloadFormat.AUDIO to DefaultDownloadFormat.AUDIO.labelAr
                                ),
                                selected = settings.defaultFormat,
                                onSelect = { format -> AppSettingsStore.setDefaultFormat(context, format) },
                                tagPrefix = "settings_default_format"
                            )
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = colors.divider
                        )

                        // Video Quality Capsule Strip
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(colors.badgeSoftBg)
                                            .border(0.6.dp, colors.badgeBorder, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.HighQuality,
                                            contentDescription = null,
                                            tint = colors.accentGlow,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "سقف جودة الفيديو",
                                            color = colors.textPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = CoveArabic
                                        )
                                        Text(
                                            text = settings.videoQuality.labelAr,
                                            color = colors.textSecondary,
                                            fontSize = 12.sp,
                                            fontFamily = CoveArabic
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                VideoQualityPref.entries.forEach { quality ->
                                    val selected = settings.videoQuality == quality
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 40.dp)
                                            .specularRim(
                                                target = CoveRimTarget.SETTINGS_CAPSULE,
                                                capsule = true,
                                                radius = 20.dp
                                            )
                                            .clip(CircleShape)
                                            .background(
                                                brush = if (selected) {
                                                    Brush.horizontalGradient(
                                                        listOf(colors.accentPrimary, colors.accentPrimaryEnd)
                                                    )
                                                } else {
                                                    SolidColor(colors.surfaceSubtle)
                                                }
                                            )
                                            .border(
                                                width = if (colors.isDark) 0.5.dp else 0.75.dp,
                                                color = if (selected) colors.accentPrimary else colors.borderStandard,
                                                shape = CircleShape
                                            )
                                            .pressClickEffect { AppSettingsStore.setVideoQuality(context, quality) }
                                            .testTag("settings_quality_${quality.key}")
                                            .padding(horizontal = 16.dp, vertical = 9.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = quality.shortLabel,
                                            color = if (selected) colors.onAccentPrimary else colors.textPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            fontFamily = CoveArabic
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = colors.divider
                        )

                        SettingsSwitchRow(
                            icon = Icons.Rounded.Wifi,
                            title = "التنزيل عبر Wi-Fi فقط",
                            subtitle = "تأجيل التنزيلات الجديدة تلقائياً لحين الاتصال بشبكة غير محدودة",
                            checked = settings.wifiOnlyDownloads,
                            onCheckedChange = { AppSettingsStore.setWifiOnlyDownloads(context, it) },
                            testTag = "settings_wifi_only_switch"
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = colors.divider
                        )

                        SettingsSwitchRow(
                            icon = Icons.Rounded.Album,
                            title = "تضمين الغلاف داخل الصوت",
                            subtitle = "حفظ صورة الغلاف واسم القناة داخل ملفات M4A تلقائياً",
                            checked = settings.embedAudioArtwork,
                            onCheckedChange = { AppSettingsStore.setEmbedAudioArtwork(context, it) },
                            testTag = "settings_embed_cover_switch"
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = colors.divider
                        )

                        SettingsSwitchRow(
                            icon = Icons.Rounded.Image,
                            title = "حفظ الصور المصغرة للمعاينة",
                            subtitle = "تخزين معاينة خفيفة للفيديوهات لعرضها فوراً في مكتبتك",
                            checked = settings.saveCompanionThumbnails,
                            onCheckedChange = { AppSettingsStore.setSaveCompanionThumbnails(context, it) },
                            testTag = "settings_save_thumbs_switch"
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
                    }
                }
            }

            // 3. Privacy, Search & Storage Management Section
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
    stats: StorageStats,
    hasPermission: Boolean,
    onRequestPermission: () -> Unit
) {
    val colors = CoveColors
    val totalMedia = stats.totalMediaBytes.coerceAtLeast(1L)
    val videoFrac = if (stats.totalMediaBytes > 0L) (stats.videoBytes.toFloat() / totalMedia).coerceIn(0f, 1f) else 0f
    val audioFrac = if (stats.totalMediaBytes > 0L) (stats.audioBytes.toFloat() / totalMedia).coerceIn(0f, 1f) else 0f
    val imageFrac = if (stats.totalMediaBytes > 0L) (stats.imageBytes.toFloat() / totalMedia).coerceIn(0f, 1f) else 0f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glass(GlassMaterial.REGULAR, RoundedCornerShape(CG.RadiusCard))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(colors.badgeSoftBg)
                    .border(0.75.dp, colors.badgeBorder, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    tint = colors.accentGlow,
                    modifier = Modifier.size(21.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "مكتبة Cove والتخزين",
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = CoveArabic
                )
                val summaryLine = if (stats.isLoading) {
                    "جاري حساب المساحة المستخدمة..."
                } else {
                    "${stats.totalMediaCount} ملف • ${formatStorageSize(stats.totalMediaBytes)} مستخدمة"
                }
                Text(
                    text = summaryLine,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontFamily = CoveArabic
                )
            }

            if (stats.availableBytes > 0L) {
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
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "${formatStorageSize(stats.availableBytes)} متاح",
                        color = colors.textPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = CoveArabic
                    )
                }
            }
        }

        // Visual Proportional Storage Bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
                .background(colors.segTrack)
                .border(0.5.dp, colors.borderSubtle, CircleShape)
        ) {
            if (stats.totalMediaBytes > 0L) {
                Row(modifier = Modifier.fillMaxSize()) {
                    if (videoFrac > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(videoFrac)
                                .background(colors.accentPrimary)
                        )
                    }
                    if (audioFrac > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(audioFrac)
                                .background(colors.accentGlow)
                        )
                    }
                    if (imageFrac > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(imageFrac)
                                .background(colors.textSecondary)
                        )
                    }
                }
            }
        }

        // Media Category Capsules
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StorageMiniCapsule(
                icon = Icons.Rounded.PlayCircle,
                label = "فيديو",
                value = "${stats.videoCount} • ${formatStorageSize(stats.videoBytes)}",
                tint = colors.accentPrimary,
                modifier = Modifier.weight(1f)
            )
            StorageMiniCapsule(
                icon = Icons.Rounded.MusicNote,
                label = "صوت",
                value = "${stats.audioCount} • ${formatStorageSize(stats.audioBytes)}",
                tint = colors.accentGlow,
                modifier = Modifier.weight(1f)
            )
            StorageMiniCapsule(
                icon = Icons.Rounded.Image,
                label = "صور",
                value = "${stats.imageCount} • ${formatStorageSize(stats.imageBytes)}",
                tint = colors.textSecondary,
                modifier = Modifier.weight(1f)
            )
        }

        // Save Folder Path + Storage Permission Pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(colors.surfaceSubtle)
                .border(0.6.dp, colors.borderStandard, CircleShape)
                .then(
                    if (!hasPermission) Modifier.clickable(onClick = onRequestPermission) else Modifier
                )
                .testTag("settings_storage_permission_pill")
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = stats.savePath.ifBlank { "/storage/emulated/0/Cove" },
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    fontFamily = CoveBrand,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp)
                )
            }

            Box(
                modifier = Modifier
                    .specularRim(
                        target = CoveRimTarget.SETTINGS_CAPSULE,
                        capsule = true,
                        radius = 14.dp
                    )
                    .clip(CircleShape)
                    .background(
                        if (hasPermission) colors.success.copy(alpha = 0.16f)
                        else colors.accentPrimary
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (hasPermission) "إذن التخزين مفعّل" else "منح الإذن",
                    color = if (hasPermission) colors.success else colors.onAccentPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = CoveArabic
                )
            }
        }
    }
}

@Composable
private fun StorageMiniCapsule(
    icon: ImageVector,
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val colors = CoveColors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(colors.surfaceSubtle)
            .border(0.6.dp, colors.borderStandard, RoundedCornerShape(18.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                color = colors.textSecondary,
                fontSize = 11.sp,
                fontFamily = CoveArabic
            )
        }
        Text(
            text = value,
            color = colors.textPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = CoveArabic,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
