package com.example.status

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.example.CoveConfirmActionDialog
import com.example.DownloadItem
import com.example.SettingsGlassGroupCard
import com.example.SettingsSwitchRow
import com.example.hasStoragePermission
import com.example.rememberMediaThumbnail
import com.example.ui.theme.CoveArabic
import com.example.ui.theme.CoveColors
import com.example.ui.theme.CoveProgressiveTopBlur
import com.example.ui.theme.CoveRimTarget
import com.example.ui.theme.GlassMaterial
import com.example.ui.theme.glass
import com.example.ui.theme.liquidGlass
import com.example.ui.theme.pressClickEffect
import com.example.ui.theme.progressiveBlurBackdrop
import com.example.ui.theme.rememberProgressiveBlurBackdrop
import com.example.ui.theme.specularRim
import java.io.File
import java.util.Locale

@Composable
internal fun WhatsAppStatusScreen(
    hasPermissionState: Boolean,
    onRequestPermission: () -> Unit,
    onBack: () -> Unit,
    onOpenGallery: (List<DownloadItem>, DownloadItem) -> Unit,
    statusViewModel: WhatsAppStatusViewModel = viewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = CoveColors
    val uiState by statusViewModel.uiState.collectAsState()
    var showSaveAllConfirm by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        statusViewModel.onSafTreePicked(uri)
    }

    val launchSafPicker = {
        val initialUri = WhatsAppStatusLocator.buildInitialPickerUri()
        safLauncher.launch(initialUri)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(
                context,
                "تم تفعيل الحفظ التلقائي، لكن الإشعارات متوقفة حتى تمنح إذن الإشعارات.",
                Toast.LENGTH_LONG
            ).show()
        }
        statusViewModel.setAutoSaveEnabled(true)
    }

    val onToggleAutoSave: (Boolean) -> Unit = { enable ->
        if (!enable) {
            statusViewModel.setAutoSaveEnabled(false)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                statusViewModel.setAutoSaveEnabled(true)
            } else {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            statusViewModel.setAutoSaveEnabled(true)
        }
    }

    LaunchedEffect(Unit) {
        StatusAutoSaveWorker.triggerImmediateIfEnabled(context)
        statusViewModel.refreshStatuses(
            hasPermission = hasStoragePermission(context),
            triggerAutoSave = false
        )
    }

    LaunchedEffect(hasPermissionState) {
        statusViewModel.refreshStatuses(
            hasPermission = hasPermissionState,
            triggerAutoSave = false
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    statusViewModel.refreshStatuses(
                        hasPermission = hasStoragePermission(context),
                        triggerAutoSave = false
                    )
                }
                Lifecycle.Event.ON_STOP -> {
                    statusViewModel.stopWatching()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            statusViewModel.stopWatching()
        }
    }

    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            statusViewModel.consumeError()
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            statusViewModel.consumeStatusMessage()
        }
    }

    val gridState = rememberLazyGridState()
    val backdrop = rememberProgressiveBlurBackdrop()
    val displayedItems = uiState.filteredItems
    val invalidationKey: () -> Any = {
        (gridState.firstVisibleItemIndex.toLong() shl 32) or
            (gridState.firstVisibleItemScrollOffset.toLong() and 0xFFFFFFFFL) xor
            displayedItems.size.toLong() xor
            uiState.selectedTab.ordinal.toLong()
    }
    val isScrolled by remember {
        derivedStateOf {
            gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 12
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = 112.dp),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0f)
                .progressiveBlurBackdrop(backdrop, invalidationKey)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .navigationBarsPadding(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 4.dp,
                bottom = 36.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "wa_status_top_spacer", span = { GridItemSpan(maxLineSpan) }) {
                Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            }

            item(key = "wa_status_header", span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "رجوع",
                                onClick = onBack
                            )
                            .testTag("wa_status_back_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .specularRim(
                                    target = CoveRimTarget.GALLERY_ROUND_BUTTON,
                                    capsule = true,
                                    radius = 21.dp
                                )
                                .liquidGlass(
                                    fillColor = colors.elevated,
                                    washAlpha = colors.glassCapsuleAlpha,
                                    capsule = true,
                                    radius = 21.dp,
                                    borderColor = colors.borderStandard,
                                    borderWidth = if (colors.isDark) 0.dp else 0.8.dp,
                                    rimLightAlpha = 0f,
                                    pressFeedback = false,
                                    disableNativeRim = true
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "رجوع",
                                tint = colors.textPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ستوريات واتساب",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "احفظ الحالات قبل اختفائها بعد 24 ساعة",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (uiState.unsavedCount > 0) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !uiState.isSavingAll) {
                                    showSaveAllConfirm = true
                                }
                                .testTag("wa_status_save_all_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier
                                    .specularRim(
                                        target = CoveRimTarget.SETTINGS_CAPSULE,
                                        capsule = true,
                                        radius = 18.dp
                                    )
                                    .clip(CircleShape)
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(colors.accentPrimary, colors.accentPrimaryEnd)
                                        )
                                    )
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (uiState.isSavingAll) {
                                    CircularProgressIndicator(
                                        color = colors.onAccentPrimary,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(14.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.DoneAll,
                                        contentDescription = null,
                                        tint = colors.onAccentPrimary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                Text(
                                    text = "حفظ الكل (${uiState.unsavedCount})",
                                    color = colors.onAccentPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = CoveArabic
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable {
                                    statusViewModel.refreshStatuses(hasStoragePermission(context))
                                }
                                .testTag("wa_status_refresh_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .specularRim(
                                        target = CoveRimTarget.SETTINGS_ROUND_BUTTON,
                                        capsule = true,
                                        radius = 20.dp
                                    )
                                    .clip(CircleShape)
                                    .background(colors.surfaceSubtle)
                                    .border(0.6.dp, colors.borderStandard, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "تحديث الستوريات",
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Auto-Save Card inside the page itself
            item(key = "wa_status_auto_save_card", span = { GridItemSpan(maxLineSpan) }) {
                SettingsGlassGroupCard {
                    SettingsSwitchRow(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "حفظ تلقائي",
                        subtitle = "فحص كل 15 دقيقة وحفظ الحالات الجديدة تلقائياً دون استهلاك الشبكة",
                        checked = uiState.autoSaveEnabled,
                        onCheckedChange = onToggleAutoSave,
                        testTag = "wa_status_auto_save_switch"
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 0.5.dp,
                        color = colors.divider
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BatterySaver,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "بعض الأجهزة (مثل Xiaomi وOppo) قد تؤخّر الفحص الخلفي عند توفير البطارية، مع بقاء نافذة الـ 24 ساعة كافية غالباً.",
                            color = colors.textSecondary,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            fontFamily = CoveArabic,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 36.dp)
                                .clip(CircleShape)
                                .background(colors.surfaceSubtle)
                                .border(0.6.dp, colors.borderStandard, CircleShape)
                                .clickable {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                        )
                                    }.onFailure {
                                        Toast.makeText(
                                            context,
                                            "افتح إعدادات البطارية من النظام لاستثناء Cove",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "تحسين البطارية",
                                color = colors.accentGlow,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = CoveArabic
                            )
                        }
                    }
                }
            }

            // Access Card when direct reading is unavailable
            val needsAccess = uiState.source as? StatusSource.NeedsAccess
            if (needsAccess != null) {
                item(key = "wa_status_access_card", span = { GridItemSpan(maxLineSpan) }) {
                    StatusAccessCard(
                        reason = needsAccess.reason,
                        onRequestStoragePermission = onRequestPermission,
                        onChooseSafFolder = launchSafPicker
                    )
                }
            }

            // Filter Pills ("الكل" / "صور" / "فيديو")
            if (needsAccess == null) {
                item(key = "wa_status_filters", span = { GridItemSpan(maxLineSpan) }) {
                    val tabs = remember {
                        listOf(
                            StatusFilterTab.ALL to Icons.Rounded.PhotoLibrary,
                            StatusFilterTab.IMAGES to Icons.Rounded.Image,
                            StatusFilterTab.VIDEOS to Icons.Rounded.PlayCircle
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        tabs.forEach { (tab, icon) ->
                            val selected = uiState.selectedTab == tab
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 40.dp)
                                    .specularRim(
                                        target = CoveRimTarget.HISTORY_FILTER_PILL,
                                        capsule = true,
                                        radius = 20.dp
                                    )
                                    .clip(CircleShape)
                                    .background(if (selected) colors.accentPrimary else colors.elevated)
                                    .then(
                                        if (!selected) {
                                            Modifier.border(0.75.dp, colors.borderStandard, CircleShape)
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clickable { statusViewModel.selectTab(tab) }
                                    .testTag("wa_status_filter_${tab.name.lowercase()}")
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (selected) colors.onAccentPrimary else colors.textPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = tab.label,
                                        color = if (selected) colors.onAccentPrimary else colors.textPrimary,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                        fontFamily = CoveArabic
                                    )
                                }
                            }
                        }

                        if (uiState.source is StatusSource.Saf) {
                            Spacer(modifier = Modifier.weight(1f))
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 40.dp)
                                    .clip(CircleShape)
                                    .background(colors.surfaceSubtle)
                                    .border(0.6.dp, colors.borderStandard, CircleShape)
                                    .clickable(onClick = launchSafPicker)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "تغيير المجلد",
                                    color = colors.textSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = CoveArabic
                                )
                            }
                        }
                    }
                }
            }

            // Content states: Loading / Empty / Grid
            when {
                uiState.isLoading && displayedItems.isEmpty() -> {
                    item(key = "wa_status_loading", span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = colors.accentGlow)
                        }
                    }
                }
                needsAccess == null && displayedItems.isEmpty() -> {
                    item(key = "wa_status_empty", span = { GridItemSpan(maxLineSpan) }) {
                        StatusEmptyCard(
                            showSafButton = uiState.source is StatusSource.Empty,
                            onChooseSafFolder = launchSafPicker
                        )
                    }
                }
                needsAccess == null -> {
                    items(
                        items = displayedItems,
                        key = { it.key }
                    ) { item ->
                        val localPath = item.localFilePath ?: uiState.safCachedPaths[item.key]
                        if (localPath == null && item.safDocumentUri != null) {
                            LaunchedEffect(item.key) {
                                statusViewModel.ensureSafThumbnail(item)
                            }
                        }
                        StatusGridTile(
                            item = item,
                            thumbnailPath = localPath,
                            isSaving = uiState.savingIds.contains(item.id),
                            onOpen = {
                                statusViewModel.prepareGalleryLaunch(
                                    tappedItem = item,
                                    displayedItems = displayedItems,
                                    onReady = onOpenGallery
                                )
                            },
                            onSave = { statusViewModel.saveStatus(item) }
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

        if (showSaveAllConfirm) {
            CoveConfirmActionDialog(
                icon = Icons.Rounded.DoneAll,
                title = "حفظ جميع الستوريات؟",
                description = "سيتم حفظ ${uiState.unsavedCount} ستوري غير محفوظة داخل مجلدات Cove لتظهر في «ملفاتي».",
                confirmText = "حفظ الكل",
                isDestructive = false,
                onDismiss = { showSaveAllConfirm = false },
                onConfirm = { statusViewModel.saveAllUnsaved() }
            )
        }
    }
}

@Composable
private fun StatusAccessCard(
    reason: AccessReason,
    onRequestStoragePermission: () -> Unit,
    onChooseSafFolder: () -> Unit
) {
    val colors = CoveColors
    val isAndroid10Fallback = reason == AccessReason.ANDROID_10_FALLBACK
    val title = when (reason) {
        AccessReason.PERMISSION_REQUIRED -> "مطلوب إذن الوصول للملفات"
        AccessReason.ANDROID_10_FALLBACK -> "اختيار مجلد الحالات على أندرويد 10"
        AccessReason.FOLDER_UNAVAILABLE -> "تعذّر الوصول المباشر لمجلد الحالات"
    }
    val description = when (reason) {
        AccessReason.PERMISSION_REQUIRED ->
            "لعرض ستوريات واتساب وحفظها بنقرة واحدة، اسمح لـ Cove بالوصول إلى الملفات أو اختر مجلد .Statuses يدوياً."
        AccessReason.ANDROID_10_FALLBACK ->
            "رغم منح إذن التخزين، يمنع النظام القراءة المباشرة لمجلد .Statuses على هذا الجهاز. اضغط لاختيار المجلد مرة واحدة."
        AccessReason.FOLDER_UNAVAILABLE ->
            "تأكد من فتح واتساب ومشاهدة ستوري واحدة على الأقل، أو اختر مجلد .Statuses يدوياً."
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glass(GlassMaterial.REGULAR, RoundedCornerShape(30.dp))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(colors.badgeSoftBg)
                .border(0.75.dp, colors.badgeBorder, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.FolderOpen,
                contentDescription = null,
                tint = colors.accentGlow,
                modifier = Modifier.size(26.dp)
            )
        }

        Text(
            text = title,
            color = colors.textPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = CoveArabic,
            textAlign = TextAlign.Center
        )

        Text(
            text = description,
            color = colors.textSecondary,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            fontFamily = CoveArabic,
            textAlign = TextAlign.Center
        )

        if (isAndroid10Fallback || reason == AccessReason.FOLDER_UNAVAILABLE) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .specularRim(
                        target = CoveRimTarget.SETTINGS_CAPSULE,
                        capsule = true,
                        radius = 24.dp
                    )
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(colors.accentPrimary, colors.accentPrimaryEnd)))
                    .pressClickEffect(onChooseSafFolder)
                    .testTag("wa_status_saf_primary_btn"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "اختيار مجلد الحالات",
                    color = colors.onAccentPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = CoveArabic
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .specularRim(
                        target = CoveRimTarget.SETTINGS_CAPSULE,
                        capsule = true,
                        radius = 24.dp
                    )
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(colors.accentPrimary, colors.accentPrimaryEnd)))
                    .pressClickEffect(onRequestStoragePermission)
                    .testTag("wa_status_permission_btn"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "منح إذن التخزين",
                    color = colors.onAccentPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = CoveArabic
                )
            }

            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onChooseSafFolder)
                    .testTag("wa_status_saf_secondary_btn")
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "طريقة بديلة: اختيار المجلد",
                    color = colors.accentGlow,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = CoveArabic
                )
            }
        }
    }
}

@Composable
private fun StatusEmptyCard(
    showSafButton: Boolean,
    onChooseSafFolder: () -> Unit
) {
    val colors = CoveColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glass(GlassMaterial.REGULAR, RoundedCornerShape(30.dp))
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(colors.badgeSoftBg)
                .border(0.75.dp, colors.badgeBorder, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.PhotoLibrary,
                contentDescription = null,
                tint = colors.accentGlow,
                modifier = Modifier.size(26.dp)
            )
        }

        Text(
            text = "لا توجد ستوريات الآن. افتح واتساب وشاهد الستوريات لتظهر هنا",
            color = colors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = CoveArabic,
            textAlign = TextAlign.Center,
            lineHeight = 22.sp
        )

        if (showSafButton) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onChooseSafFolder)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "طريقة بديلة: اختيار المجلد",
                    color = colors.accentGlow,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = CoveArabic
                )
            }
        }
    }
}

@Composable
internal fun StatusGridTile(
    item: WhatsAppStatusItem,
    thumbnailPath: String?,
    isSaving: Boolean,
    onOpen: () -> Unit,
    onSave: () -> Unit
) {
    val colors = CoveColors
    val mediaThumb = rememberMediaThumbnail(thumbnailPath)
    val tileShape = RoundedCornerShape(18.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.78f)
            .clip(tileShape)
            .background(colors.card)
            .border(0.75.dp, colors.borderStandard, tileShape)
            .clickable(onClick = onOpen)
            .testTag("wa_status_tile_${item.fileName}")
    ) {
        if (mediaThumb != null) {
            AsyncImage(
                model = mediaThumb,
                contentDescription = if (item.isVideo) "فيديو ستوري" else "صورة ستوري",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.surfaceSubtle),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (item.isVideo) Icons.Rounded.PlayCircle else Icons.Rounded.Image,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.size(30.dp)
                )
            }
        }

        // Subtle dark gradient scrim at bottom so badges stay readable over bright photos
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))
                    )
                )
        )

        // Video indicator + optional duration badge
        if (item.isVideo) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.68f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "فيديو",
                    tint = Color.White,
                    modifier = Modifier.size(12.dp)
                )
                val durText = item.durationMs?.let { formatShortDuration(it) }
                if (durText != null) {
                    Text(
                        text = durText,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = CoveArabic
                    )
                }
            }
        }

        // Corner Save Button (icon-only, 48dp accessible touch target, GalleryRoundButton aesthetic)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(48.dp)
                .clip(CircleShape)
                .clickable(
                    enabled = !isSaving && !item.isSaved,
                    role = Role.Button,
                    onClickLabel = if (item.isSaved) "تم الحفظ" else "حفظ الستوري",
                    onClick = onSave
                )
                .testTag("wa_status_save_btn_${item.fileName}"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .specularRim(
                        target = CoveRimTarget.GALLERY_ROUND_BUTTON,
                        capsule = true,
                        radius = 17.dp
                    )
                    .liquidGlass(
                        fillColor = if (item.isSaved) colors.success else Color(0xFF000000),
                        washAlpha = if (item.isSaved) 0.92f else 0.68f,
                        capsule = true,
                        radius = 17.dp,
                        borderColor = Color.White.copy(alpha = 0.22f),
                        borderWidth = 0.dp,
                        rimLightAlpha = 0f,
                        pressFeedback = false,
                        disableNativeRim = true
                    ),
                contentAlignment = Alignment.Center
            ) {
                when {
                    isSaving -> {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    item.isSaved -> {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "تم الحفظ",
                            tint = Color.White,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "حفظ الستوري",
                            tint = Color.White,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun formatShortDuration(durationMs: Long): String? {
    if (durationMs <= 0L) return null
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(1L)
    val mins = totalSeconds / 60L
    val secs = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}
