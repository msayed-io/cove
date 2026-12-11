package com.example

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.example.data.LocalAudioConversionManager
import com.example.data.LocalConversionState
import com.example.data.LocalConversionStatus
import com.example.ui.theme.CoveArabic
import com.example.ui.theme.CoveColors
import com.example.ui.theme.CoveProgressiveTopBlur
import com.example.ui.theme.CoveRimTarget
import com.example.ui.theme.GlassMaterial
import com.example.ui.theme.glass
import com.example.ui.theme.liquidGlass
import com.example.ui.theme.progressiveBlurBackdrop
import com.example.ui.theme.rememberProgressiveBlurBackdrop
import com.example.ui.theme.specularRim
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun MyFilesScreen(
    downloads: List<DownloadItem>,
    hasPermissionState: Boolean,
    onRequestPermission: () -> Unit,
    fileSearchQuery: String,
    onFileSearchQueryChange: (String) -> Unit,
    selectedFileTab: String,
    onSelectedFileTabChange: (String) -> Unit,
    viewModel: DownloadViewModel,
    context: Context,
    onOpenGallery: (DownloadItem) -> Unit
) {
    val colors = CoveColors
    val density = LocalDensity.current
    val statusBars = WindowInsets.statusBars
    val activeConversions by LocalAudioConversionManager.conversions.collectAsState()
    var activeConvertSheetItem by remember { mutableStateOf<DownloadItem?>(null) }

    val startOrOpenConversion: (DownloadItem) -> Unit = { targetItem ->
        LocalAudioConversionManager.startOrAttach(context, targetItem)
        activeConvertSheetItem = targetItem
    }

    val filteredDownloads = remember(downloads, selectedFileTab, fileSearchQuery) {
        downloads.filter { item ->
            val kind = downloadedMediaKind(item)
            val matchesCategory = when (selectedFileTab) {
                "فيديو" -> kind == DownloadedMediaKind.VIDEO
                "صوت" -> kind == DownloadedMediaKind.AUDIO
                "صور" -> kind == DownloadedMediaKind.IMAGE
                else -> true
            }
            val matchesSearch = item.title.contains(fileSearchQuery, ignoreCase = true)
            matchesCategory && matchesSearch
        }
    }

    val downloadingList = remember(filteredDownloads) {
        filteredDownloads.filter { item ->
            val isCompleted = item.progress == 1f || item.statusText.contains("بنجاح")
            !isCompleted
        }
    }

    val completedList = remember(filteredDownloads) {
        filteredDownloads.filter { item ->
            item.progress == 1f || item.statusText.contains("بنجاح")
        }
    }

    val historyListState = rememberLazyListState()
    val historyBackdrop = rememberProgressiveBlurBackdrop()
    val historyInvalidationKey: () -> Any = {
        (historyListState.firstVisibleItemIndex.toLong() shl 32) or
            (historyListState.firstVisibleItemScrollOffset.toLong() and 0xFFFFFFFFL) xor
            filteredDownloads.size.toLong()
    }

    val isHistoryScrolled by remember {
        derivedStateOf {
            historyListState.firstVisibleItemIndex > 0 ||
                historyListState.firstVisibleItemScrollOffset > 12
        }
    }

    // Track measured height of the Search Bar + Category Pills block so the LazyColumn spacer matches exactly.
    var controlsHeightPx by remember {
        mutableIntStateOf(with(density) { 98.dp.roundToPx() })
    }
    val controlsHeightDp = with(density) { controlsHeightPx.toDp() }
    val pinnedGapDp = 8.dp
    val pinnedGapPx = with(density) { pinnedGapDp.roundToPx() }
    val controlsSpacerIndex = if (hasPermissionState) 2 else 3

    val isPinned by remember(controlsSpacerIndex, pinnedGapPx) {
        derivedStateOf {
            val statusTopPx = statusBars.getTop(density)
            val pinnedTopPx = statusTopPx + pinnedGapPx
            val spacerInfo = historyListState.layoutInfo.visibleItemsInfo.firstOrNull {
                it.key == "history_controls_spacer"
            }
            when {
                spacerInfo != null -> spacerInfo.offset <= pinnedTopPx
                else -> historyListState.firstVisibleItemIndex > controlsSpacerIndex
            }
        }
    }

    // Shadow & blur seamlessly shift from the top edge down to beneath the Category Pills when pinned,
    // and return back to the top when scrolling back up.
    val blurExtraTopOffset by animateDpAsState(
        targetValue = if (isPinned) pinnedGapDp + controlsHeightDp else 0.dp,
        animationSpec = tween(durationMillis = 200),
        label = "HistoryBlurOffset"
    )
    val underCategoriesShadowAlpha by animateFloatAsState(
        targetValue = if (isPinned) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "UnderCategoriesShadowAlpha"
    )

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = historyListState,
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0f)
                .progressiveBlurBackdrop(historyBackdrop, historyInvalidationKey)
                .windowInsetsPadding(
                    WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
                )
                .background(Color.Transparent),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp,
                end = 16.dp,
                bottom = 140.dp,
                top = 4.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "history_top_status_spacer") {
                Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            }

            item(key = "history_title") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.title_history),
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.textPrimary
                    )
                    Text(
                        text = "إدارة وسائطك والتحكم بها من مكان واحد",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
            }

            if (!hasPermissionState) {
                item(key = "history_permission") {
                    Box(modifier = Modifier.padding(horizontal = 4.dp)) {
                        CobaltPermissionCard(onRequest = onRequestPermission)
                    }
                }
            }

            // Placeholder matching exact height of the sticky Search + Category Pills bar
            item(key = "history_controls_spacer") {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(controlsHeightDp)
                )
            }

            if (filteredDownloads.isEmpty()) {
                item(key = "history_empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyHistoryCard()
                    }
                }
            } else {
                if (downloadingList.isNotEmpty()) {
                    item(key = "header_downloading") {
                        Text(
                            text = "جاري تنزيلها الآن (${downloadingList.size})",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = colors.accentGlow,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    items(downloadingList, key = { "downloading_${it.id}" }) { item ->
                        DownloadHistoryItemCard(
                            item = item,
                            context = context,
                            downloadViewModel = viewModel,
                            onOpenGallery = onOpenGallery,
                            activeConversion = activeConversions[item.id],
                            onConvertToAudio = { startOrOpenConversion(item) }
                        )
                    }
                }

                if (completedList.isNotEmpty()) {
                    item(key = "header_completed") {
                        Text(
                            text = "الملفات المكتملة (${completedList.size})",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = colors.textPrimary,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    items(completedList, key = { "completed_${it.id}" }) { item ->
                        DownloadHistoryItemCard(
                            item = item,
                            context = context,
                            downloadViewModel = viewModel,
                            onOpenGallery = onOpenGallery,
                            activeConversion = activeConversions[item.id],
                            onConvertToAudio = { startOrOpenConversion(item) }
                        )
                    }
                }
            }
        }

        // Progressive Blur & Shadow Layer (moves smoothly beneath Category Pills when pinned, back to top when unpinned)
        CoveProgressiveTopBlur(
            backdropLayer = historyBackdrop,
            invalidationKey = historyInvalidationKey,
            visible = isHistoryScrolled,
            extraTopOffset = blurExtraTopOffset,
            edgeTailHeight = if (isPinned) 44.dp else 56.dp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .zIndex(1f)
        )

        // Sticky Search Bar + Category Filter Pills Overlay (pins cleanly at top on scroll)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .zIndex(2f)
                .offset {
                    val statusTopPx = statusBars.getTop(density)
                    val pinnedTopPx = statusTopPx + pinnedGapPx
                    val spacerInfo = historyListState.layoutInfo.visibleItemsInfo.firstOrNull {
                        it.key == "history_controls_spacer"
                    }
                    val naturalY = when {
                        spacerInfo != null -> spacerInfo.offset
                        historyListState.firstVisibleItemIndex > controlsSpacerIndex -> Int.MIN_VALUE / 2
                        else -> pinnedTopPx + 1000
                    }
                    IntOffset(0, maxOf(pinnedTopPx, naturalY))
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { size ->
                        if (size.height > 0 && size.height != controlsHeightPx) {
                            controlsHeightPx = size.height
                        }
                    }
                    .windowInsetsPadding(
                        WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
                    )
                    .padding(horizontal = 16.dp)
            ) {
                // Search Bar Capsule
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .specularRim(
                            target = CoveRimTarget.HISTORY_SEARCH_CAPSULE,
                            capsule = true,
                            radius = 24.dp
                        )
                        .liquidGlass(
                            fillColor = if (isPinned) colors.searchBarFocused else colors.elevated,
                            washAlpha = if (isPinned) 0.94f else 1f,
                            radius = 24.dp,
                            capsule = true,
                            borderColor = colors.borderStandard,
                            borderWidth = if (colors.isDark) 0.5.dp else 0.8.dp,
                            rimLightAlpha = 0f,
                            pressFeedback = false,
                            disableNativeRim = true
                        )
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    BasicTextField(
                        value = fileSearchQuery,
                        onValueChange = onFileSearchQueryChange,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("history_search_input"),
                        textStyle = TextStyle(
                            color = colors.textPrimary,
                            fontSize = 14.sp,
                            fontFamily = CoveArabic
                        ),
                        cursorBrush = SolidColor(colors.accentGlow),
                        singleLine = true,
                        decorationBox = { innerTextField ->
                            if (fileSearchQuery.isEmpty()) {
                                Text(
                                    text = "البحث في ملفاتك المحملة...",
                                    color = colors.textMuted,
                                    fontSize = 14.sp,
                                    fontFamily = CoveArabic
                                )
                            }
                            innerTextField()
                        }
                    )
                    if (fileSearchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onFileSearchQueryChange("") },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "مسح البحث",
                                tint = colors.textPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Category Filter Pills
                val fileCategories = remember {
                    listOf(
                        "الكل" to Icons.Rounded.Category,
                        "فيديو" to Icons.Rounded.PlayCircle,
                        "صوت" to Icons.Rounded.MusicNote,
                        "صور" to Icons.Rounded.Image
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    fileCategories.forEach { (catName, icon) ->
                        val isSelected = selectedFileTab == catName
                        Box(
                            modifier = Modifier
                                .specularRim(
                                    target = CoveRimTarget.HISTORY_FILTER_PILL,
                                    capsule = true,
                                    radius = 20.dp
                                )
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isSelected -> colors.accentPrimary
                                        isPinned -> colors.elevated.copy(alpha = 0.94f)
                                        else -> colors.elevated
                                    }
                                )
                                .then(
                                    if (!isSelected && (!colors.isDark || isPinned)) {
                                        Modifier.border(0.8.dp, colors.borderStandard, RoundedCornerShape(20.dp))
                                    } else Modifier
                                )
                                .clickable { onSelectedFileTabChange(catName) }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (isSelected) colors.onAccentPrimary else colors.textPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = catName,
                                    color = if (isSelected) colors.onAccentPrimary else colors.textPrimary,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                        }
                    }
                }
            }

            // Soft downward shadow directly beneath the Category Pills when pinned
            if (underCategoriesShadowAlpha > 0.01f) {
                val shadowColor = if (colors.isDark) Color.Black else Color(0xFF0F172A)
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(18.dp)
                        .drawBehind {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to shadowColor.copy(alpha = (if (colors.isDark) 0.42f else 0.10f) * underCategoriesShadowAlpha),
                                        0.5f to shadowColor.copy(alpha = (if (colors.isDark) 0.16f else 0.04f) * underCategoriesShadowAlpha),
                                        1.0f to Color.Transparent
                                    )
                                )
                            )
                        }
                )
            }
        }

        val sheetItem = activeConvertSheetItem
        val sheetConversionState = sheetItem?.let { activeConversions[it.id] }
        if (sheetItem != null && sheetConversionState != null) {
            ConvertToAudioBottomSheet(
                conversionState = sheetConversionState,
                onDismiss = { activeConvertSheetItem = null },
                onRetry = {
                    LocalAudioConversionManager.clearFinishedState(sheetItem.id)
                    LocalAudioConversionManager.startOrAttach(context, sheetItem)
                },
                onOpenConvertedAudio = { outputPath ->
                    activeConvertSheetItem = null
                    val createdAudio = downloads.firstOrNull { it.localUri == outputPath }
                    if (createdAudio != null) {
                        onOpenGallery(createdAudio)
                    } else {
                        onSelectedFileTabChange("صوت")
                    }
                }
            )
        }
    }
}

@Composable
fun EmptyHistoryCard() {
    val colors = CoveColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.FolderZip,
            contentDescription = null,
            tint = colors.textMuted.copy(alpha = 0.6f),
            modifier = Modifier.size(64.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.empty_history),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.empty_history_desc),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
    }
}

@Composable
fun DownloadHistoryItemCard(
    item: DownloadItem,
    context: Context,
    downloadViewModel: DownloadViewModel,
    onOpenGallery: (DownloadItem) -> Unit,
    activeConversion: LocalConversionState? = null,
    onConvertToAudio: () -> Unit = {}
) {
    val colors = CoveColors
    val isCompleted = item.progress == 1f || item.statusText.contains("بنجاح")
    val isFailed = item.statusText.contains("فشل")
    val fileExistsOnDisk = remember(item.localUri, isCompleted) {
        item.localUri != null && File(item.localUri).exists()
    }

    var menuExpanded by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showInfoSheet by remember { mutableStateOf(false) }
    val mediaThumb = rememberMediaThumbnail(item.localUri)

    val fileSizeText = remember(item.localUri, isCompleted) {
        if (item.localUri != null) {
            val file = File(item.localUri)
            if (file.exists()) {
                val bytes = file.length()
                if (bytes > 0) {
                    val mb = bytes / (1024.0 * 1024.0)
                    if (mb >= 1.0) {
                        String.format(Locale.US, "%.1f MB", mb)
                    } else {
                        val kb = bytes / 1024.0
                        String.format(Locale.US, "%.1f KB", kb)
                    }
                } else "غير معروف"
            } else {
                if (isCompleted) "محذوف" else "جاري التحضير"
            }
        } else {
            "قيد التحميل"
        }
    }

    val mediaKind = remember(item.localUri, item.isVideo) { downloadedMediaKind(item) }
    val formatText = remember(item.localUri, item.isVideo) { downloadedMediaFormat(item) }
    val badgeColor = when (mediaKind) {
        DownloadedMediaKind.IMAGE -> colors.textSecondary
        DownloadedMediaKind.VIDEO, DownloadedMediaKind.AUDIO -> colors.accentGlow
        DownloadedMediaKind.UNKNOWN -> colors.textMuted
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .glass(GlassMaterial.REGULAR, RoundedCornerShape(16.dp))
            .clickable {
                val path = item.localUri
                if (isCompleted && path != null && File(path).isFile && mediaKind != DownloadedMediaKind.UNKNOWN) {
                    onOpenGallery(item)
                }
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(badgeColor.copy(alpha = 0.12f))
                        .border(0.5.dp, colors.borderStandard, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    val thumbModel = mediaThumb ?: item.thumbnailUrl
                    if (thumbModel != null) {
                        AsyncImage(
                            model = thumbModel,
                            contentDescription = item.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            error = painterResource(id = android.R.drawable.ic_media_play)
                        )
                    } else {
                        Icon(
                            imageVector = when (mediaKind) {
                                DownloadedMediaKind.VIDEO -> Icons.Rounded.PlayCircleOutline
                                DownloadedMediaKind.IMAGE -> Icons.Rounded.Image
                                DownloadedMediaKind.AUDIO -> Icons.Rounded.MusicNote
                                DownloadedMediaKind.UNKNOWN -> Icons.Rounded.Folder
                            },
                            contentDescription = null,
                            tint = badgeColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(2.dp)
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.65f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when (mediaKind) {
                                DownloadedMediaKind.VIDEO -> Icons.Rounded.PlayArrow
                                DownloadedMediaKind.IMAGE -> Icons.Rounded.Image
                                DownloadedMediaKind.AUDIO -> Icons.Rounded.MusicNote
                                DownloadedMediaKind.UNKNOWN -> Icons.Rounded.Folder
                            },
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(8.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(badgeColor.copy(alpha = 0.14f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = formatText,
                                color = badgeColor,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 9.sp)
                            )
                        }

                        val sdf = remember { SimpleDateFormat("yyyy/MM/dd", Locale.getDefault()) }
                        val formattedDate = remember(item.timestamp) { sdf.format(Date(item.timestamp)) }
                        val metaText = remember(fileSizeText, formattedDate, isCompleted) {
                            if (isCompleted) {
                                "$fileSizeText  •  $formattedDate"
                            } else {
                                fileSizeText
                            }
                        }
                        Text(
                            text = metaText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                if ((isCompleted && fileExistsOnDisk) || isFailed) {
                    Box {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { menuExpanded = true }
                                .testTag("download_item_more_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .specularRim(
                                        target = CoveRimTarget.FILE_ACTION_MORE_BUTTON,
                                        capsule = true,
                                        radius = 17.dp
                                    )
                                    .liquidGlass(
                                        fillColor = if (menuExpanded) colors.searchBarFocused else colors.surfaceSubtle,
                                        washAlpha = if (menuExpanded) 1f else 0.85f,
                                        capsule = true,
                                        radius = 17.dp,
                                        borderColor = colors.borderStandard,
                                        borderWidth = if (colors.isDark) 0.dp else 0.8.dp,
                                        rimLightAlpha = 0f,
                                        pressFeedback = false,
                                        disableNativeRim = true
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "المزيد",
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }

                        AppleRegularFileMenu(
                            expanded = menuExpanded,
                            canModifyFile = !isFailed && fileExistsOnDisk,
                            showConvertToAudio = !isFailed && fileExistsOnDisk && mediaKind == DownloadedMediaKind.VIDEO,
                            onDismiss = { menuExpanded = false },
                            onRename = { showRenameDialog = true },
                            onShare = { shareDownloadedFile(context, item, mediaKind) },
                            onConvertToAudio = onConvertToAudio,
                            onInfo = { showInfoSheet = true },
                            onDelete = {
                                if (isFailed) {
                                    downloadViewModel.deleteDownload(item.id)
                                } else {
                                    showDeleteConfirm = true
                                }
                            }
                        )
                    }
                }
            }

            val ongoingConversion = activeConversion?.status as? LocalConversionStatus.Converting
            if (ongoingConversion != null && isCompleted) {
                Spacer(modifier = Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.badgeSoftBg)
                        .clickable(onClick = onConvertToAudio)
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("card_converting_audio_strip")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = ongoingConversion.stageText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${(ongoingConversion.progress.coerceIn(0f, 1f) * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.accentGlow,
                            fontSize = 11.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(5.dp))
                    LinearProgressIndicator(
                        progress = { ongoingConversion.progress.coerceIn(0.02f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(CircleShape),
                        color = colors.accentGlow,
                        trackColor = colors.segTrack
                    )
                }
            }

            if ((item.isPaused || (item.progress >= 0f && item.progress < 1.0f)) && !isCompleted && !isFailed) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { item.progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape),
                    color = colors.accentGlow,
                    trackColor = colors.segTrack
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = buildString {
                            append(item.statusText)
                            val etaText = com.example.download.DownloadFormat.eta(item.etaSeconds)
                            if (etaText.isNotEmpty()) {
                                append(" • ")
                                append(etaText)
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = buildString {
                            append("${(item.progress.coerceIn(0f, 1f) * 100).toInt()}%")
                            val speedText = com.example.download.DownloadFormat.speed(item.speedBytesPerSec)
                            if (speedText.isNotEmpty()) {
                                append(" • ")
                                append(speedText)
                            }
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.accentGlow,
                        fontSize = 11.sp
                    )
                    if (!isFailed && item.statusText != "تم إلغاء التنزيل") {
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable {
                                    if (item.isPaused) downloadViewModel.resumeDownload(item.id)
                                    else downloadViewModel.pauseDownload(item.id)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (item.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = if (item.isPaused) "استئناف التنزيل" else "إيقاف التنزيل مؤقتاً",
                                tint = colors.accentGlow,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(2.dp))
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable { downloadViewModel.cancelDownload(item.id) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "إلغاء التنزيل",
                                tint = colors.error,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            } else if (item.progress == -1f && !isCompleted) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape),
                    color = colors.accentGlow,
                    trackColor = colors.segTrack
                )
            } else if (isFailed) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = item.statusText,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.error,
                    fontSize = 11.sp
                )
            }
        }
    }

    if (showRenameDialog) {
        CompactRenameDialog(
            initialTitle = item.title,
            onDismiss = { showRenameDialog = false },
            onConfirm = { newTitle ->
                downloadViewModel.renameDownload(item.id, newTitle) { success ->
                    if (!success) {
                        Toast.makeText(context, "تعذر تغيير اسم الملف", Toast.LENGTH_SHORT).show()
                    }
                }
                showRenameDialog = false
            }
        )
    }

    if (showInfoSheet) {
        MediaInfoBottomSheet(
            item = item,
            context = context,
            onDismiss = { showInfoSheet = false }
        )
    }

    if (showDeleteConfirm) {
        Dialog(
            onDismissRequest = { showDeleteConfirm = false }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 320.dp)
                    .specularRim(
                        target = CoveRimTarget.FILE_ACTION_DIALOG,
                        radius = 30.dp
                    )
                    .clip(RoundedCornerShape(30.dp))
                    .background(colors.elevated.copy(alpha = 1f))
                    .border(
                        width = if (colors.isDark) 0.5.dp else 0.8.dp,
                        color = colors.borderStandard,
                        shape = RoundedCornerShape(30.dp)
                    )
                    .padding(24.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEF4444).copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = "حذف الملف نهائياً؟",
                        color = colors.textPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = CoveArabic,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "سيؤدي هذا إلى حذف الملف من جهازك بشكل نهائي ولا يمكن التراجع عن هذا الإجراء.",
                        color = colors.textSecondary,
                        fontSize = 13.sp,
                        fontFamily = CoveArabic,
                        textAlign = TextAlign.Center,
                        lineHeight = 20.sp
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .specularRim(
                                    target = CoveRimTarget.FILE_ACTION_CAPSULE,
                                    capsule = true,
                                    radius = 22.dp
                                )
                                .clip(CircleShape)
                                .background(colors.secondaryButtonBg)
                                .border(
                                    width = if (colors.isDark) 0.5.dp else 0.8.dp,
                                    color = colors.borderStandard,
                                    shape = CircleShape
                                )
                                .clickable { showDeleteConfirm = false },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "إلغاء",
                                color = colors.secondaryButtonContent,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                fontFamily = CoveArabic
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .specularRim(
                                    target = CoveRimTarget.FILE_ACTION_CAPSULE,
                                    capsule = true,
                                    radius = 22.dp
                                )
                                .clip(CircleShape)
                                .background(Color(0xFFDC2626))
                                .clickable {
                                    downloadViewModel.deleteDownload(item.id)
                                    showDeleteConfirm = false
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "حذف",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = CoveArabic
                            )
                        }
                    }
                }
            }
        }
    }
}
