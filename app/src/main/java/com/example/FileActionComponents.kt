package com.example

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.core.content.FileProvider
import com.example.ui.theme.CG
import com.example.ui.theme.CoveArabic
import com.example.ui.theme.CoveColors
import com.example.ui.theme.CoveRimTarget
import com.example.ui.theme.liquidGlass
import com.example.ui.theme.specularRim
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ============================================================================
//  1. Apple iOS 27 / macOS 27 Solid Opaque Pull-Down Context Menu (Cove Rim + Palette)
// ============================================================================

private data class MenuAnchorPlacement(
    val pivotX: Float,
    val pivotY: Float
)

private class AppleMenuPositionProvider(
    private val verticalMarginPx: Int,
    private val horizontalMarginPx: Int,
    private val anchorGapPx: Int,
    private val onPlacementCalculated: (MenuAnchorPlacement) -> Unit
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val x = when {
            anchorBounds.left + popupContentSize.width <= windowSize.width - horizontalMarginPx ->
                anchorBounds.left.coerceAtLeast(horizontalMarginPx)
            else ->
                (anchorBounds.right - popupContentSize.width).coerceAtLeast(horizontalMarginPx)
        }

        val spaceBelow = windowSize.height - anchorBounds.bottom - verticalMarginPx
        val spaceAbove = anchorBounds.top - verticalMarginPx
        val openAbove = spaceBelow < popupContentSize.height && spaceAbove > spaceBelow

        val y = if (openAbove) {
            (anchorBounds.top - popupContentSize.height - anchorGapPx).coerceAtLeast(verticalMarginPx)
        } else {
            (anchorBounds.bottom + anchorGapPx).coerceAtMost(
                (windowSize.height - popupContentSize.height - verticalMarginPx).coerceAtLeast(verticalMarginPx)
            )
        }

        val anchorCenterX = (anchorBounds.left + anchorBounds.right) / 2f
        val pivotX = ((anchorCenterX - x) / popupContentSize.width.coerceAtLeast(1)).coerceIn(0.10f, 0.90f)
        val pivotY = if (openAbove) 1f else 0f
        onPlacementCalculated(MenuAnchorPlacement(pivotX = pivotX, pivotY = pivotY))

        return IntOffset(x, y)
    }
}

@Composable
internal fun AppleRegularFileMenu(
    expanded: Boolean,
    canModifyFile: Boolean,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onInfo: () -> Unit,
    onDelete: () -> Unit
) {
    val visibleState = remember { MutableTransitionState(false) }
    visibleState.targetState = expanded

    if (!visibleState.currentState && !visibleState.targetState) return

    val colors = CoveColors
    val isDark = colors.isDark
    val density = LocalDensity.current
    var anchorPlacement by remember { mutableStateOf(MenuAnchorPlacement(0.15f, 0f)) }

    val transition = rememberTransition(visibleState, label = "AppleMenuTransition")
    val scale by transition.animateFloat(
        transitionSpec = {
            if (targetState) {
                spring(dampingRatio = 0.78f, stiffness = 460f)
            } else {
                tween(durationMillis = 120)
            }
        },
        label = "AppleMenuScale"
    ) { target -> if (target) 1f else 0.72f }

    val alpha by transition.animateFloat(
        transitionSpec = { tween(durationMillis = if (targetState) 140 else 100) },
        label = "AppleMenuAlpha"
    ) { target -> if (target) 1f else 0f }

    val positionProvider = remember(density) {
        AppleMenuPositionProvider(
            verticalMarginPx = with(density) { 16.dp.roundToPx() },
            horizontalMarginPx = with(density) { 14.dp.roundToPx() },
            anchorGapPx = with(density) { 6.dp.roundToPx() },
            onPlacementCalculated = { placement ->
                if (anchorPlacement != placement) {
                    anchorPlacement = placement
                }
            }
        )
    }

    // 100% solid opaque ("مصمت") Cove surface + Specular Rim + compact Apple proportions
    val menuCornerRadius = 22.dp
    val menuShape = RoundedCornerShape(menuCornerRadius)
    val solidMenuColor = if (isDark) colors.surfaceSubtle.copy(alpha = 1f) else colors.elevated.copy(alpha = 1f)
    val destructiveRed = if (isDark) Color(0xFFFF5A5F) else colors.error

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(
            focusable = true,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Box(
            modifier = Modifier
                .padding(4.dp)
                .graphicsLayer {
                    this.scaleX = scale
                    this.scaleY = scale
                    this.alpha = alpha
                    this.transformOrigin = TransformOrigin(anchorPlacement.pivotX, anchorPlacement.pivotY)
                }
                .width(156.dp)
                .shadow(
                    elevation = 22.dp,
                    shape = menuShape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = if (isDark) 0.78f else 0.22f),
                    spotColor = Color.Black.copy(alpha = if (isDark) 0.85f else 0.26f)
                )
                .specularRim(
                    target = CoveRimTarget.FILE_ACTION_MENU,
                    radius = menuCornerRadius
                )
                .clip(menuShape)
                .background(solidMenuColor)
                .border(
                    width = if (isDark) 0.5.dp else 0.8.dp,
                    color = colors.borderStandard,
                    shape = menuShape
                )
                .padding(5.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (canModifyFile) {
                    // Group 1: File Actions (Rename & Share)
                    AppleMenuRow(
                        label = "تغيير الاسم",
                        icon = Icons.Rounded.DriveFileRenameOutline,
                        tint = colors.textPrimary,
                        testTag = "menu_action_rename",
                        onClick = {
                            onDismiss()
                            onRename()
                        }
                    )
                    AppleMenuRow(
                        label = "مشاركة",
                        icon = Icons.Rounded.IosShare,
                        tint = colors.textPrimary,
                        testTag = "menu_action_share",
                        onClick = {
                            onDismiss()
                            onShare()
                        }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        thickness = 0.5.dp,
                        color = colors.borderSubtle
                    )
                }

                // Group 2: File Info
                AppleMenuRow(
                    label = "معلومات",
                    icon = Icons.Rounded.Info,
                    tint = colors.textPrimary,
                    testTag = "menu_action_info",
                    onClick = {
                        onDismiss()
                        onInfo()
                    }
                )

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    thickness = 0.5.dp,
                    color = colors.borderSubtle
                )

                // Group 3: Destructive Action
                AppleMenuRow(
                    label = "حذف",
                    icon = Icons.Rounded.DeleteOutline,
                    tint = destructiveRed,
                    testTag = "menu_action_delete",
                    onClick = {
                        onDismiss()
                        onDelete()
                    }
                )
            }
        }
    }
}

@Composable
private fun AppleMenuRow(
    label: String,
    icon: ImageVector,
    tint: Color,
    testTag: String,
    onClick: () -> Unit
) {
    val colors = CoveColors
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isHovered by interactionSource.collectIsHoveredAsState()
    val highlightColor = when {
        isPressed -> colors.tabActiveBg
        isHovered -> colors.borderSubtle
        else -> Color.Transparent
    }
    // Full capsule pill (radius 18dp concentric with outer 22dp - 5dp padding = 17dp)
    val pillShape = CircleShape

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 36.dp)
            .clip(pillShape)
            .background(highlightColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .testTag(testTag)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(18.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(15.dp)
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = CoveArabic,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

// ============================================================================
//  2. Compact Capsule Rename Dialog (نافذة تغيير الاسم بحواف كبسولية ولمعة Cove)
// ============================================================================

@Composable
internal fun CompactRenameDialog(
    initialTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val colors = CoveColors
    var textValue by remember(initialTitle) {
        mutableStateOf(
            TextFieldValue(
                text = initialTitle,
                selection = TextRange(initialTitle.length)
            )
        )
    }
    var isFocused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val trimmed = textValue.text.trim()
    val canConfirm = trimmed.isNotEmpty()

    LaunchedEffect(Unit) {
        delay(80)
        runCatching { focusRequester.requestFocus() }
    }

    val dialogShape = RoundedCornerShape(CG.RadiusCard)

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .widthIn(max = 296.dp)
                .fillMaxWidth()
                .specularRim(
                    target = CoveRimTarget.FILE_ACTION_DIALOG,
                    radius = CG.RadiusCard
                )
                .clip(dialogShape)
                .background(colors.elevated.copy(alpha = 1f))
                .border(
                    width = if (colors.isDark) 0.5.dp else 0.8.dp,
                    color = colors.borderStandard,
                    shape = dialogShape
                )
                .padding(18.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "تغيير الاسم",
                    color = colors.textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = CoveArabic,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Full-capsule input matching Search Bar Capsule
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .specularRim(
                            target = CoveRimTarget.FILE_ACTION_CAPSULE,
                            capsule = true,
                            radius = 23.dp
                        )
                        .liquidGlass(
                            fillColor = if (isFocused) colors.searchBarFocused else colors.surfaceSubtle,
                            washAlpha = 1f,
                            radius = 23.dp,
                            capsule = true,
                            borderColor = if (isFocused) colors.accentGlow else colors.borderStandard,
                            borderWidth = if (colors.isDark) 0.dp else 0.8.dp,
                            rimLightAlpha = 0f,
                            pressFeedback = false,
                            disableNativeRim = true
                        )
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = textValue,
                        onValueChange = { textValue = it },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester)
                            .onFocusChanged { isFocused = it.isFocused }
                            .testTag("rename_title_input"),
                        textStyle = TextStyle(
                            color = colors.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            fontFamily = CoveArabic
                        ),
                        cursorBrush = SolidColor(colors.accentGlow),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (canConfirm) onConfirm(trimmed)
                            }
                        ),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (textValue.text.isEmpty()) {
                                    Text(
                                        text = "أدخل الاسم الجديد...",
                                        color = colors.textMuted,
                                        fontSize = 13.sp,
                                        fontFamily = CoveArabic
                                    )
                                }
                                inner()
                            }
                        }
                    )

                    if (textValue.text.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable { textValue = TextFieldValue("") },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "مسح النص",
                                tint = colors.textMuted,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Full-capsule action buttons matching CoveDock & Primary CTA pills
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                            .clickable(onClick = onDismiss)
                            .testTag("rename_cancel_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "إلغاء",
                            color = colors.secondaryButtonContent,
                            fontSize = 13.sp,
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
                            .background(
                                brush = if (canConfirm) {
                                    Brush.horizontalGradient(listOf(colors.accentPrimary, colors.accentPrimaryEnd))
                                } else {
                                    SolidColor(colors.surfaceSubtle)
                                }
                            )
                            .clickable(enabled = canConfirm) { onConfirm(trimmed) }
                            .testTag("rename_confirm_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "تعديل",
                            color = if (canConfirm) colors.onAccentPrimary else colors.textMuted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = CoveArabic
                        )
                    }
                }
            }
        }
    }
}

// ============================================================================
//  3. Media Info Bottom Sheet (البطاقة السفلية لمعلومات الملف)
// ============================================================================

private data class LocalMediaDetails(
    val fileSizeText: String,
    val formattedDate: String,
    val durationText: String?,
    val dimensionsText: String?,
    val resolutionLabel: String?
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaInfoBottomSheet(
    item: DownloadItem,
    context: Context,
    onDismiss: () -> Unit
) {
    val colors = CoveColors
    val clipboard = LocalClipboardManager.current
    val mediaKind = remember(item.localUri, item.isVideo) { downloadedMediaKind(item) }
    val formatText = remember(item.localUri, item.isVideo) { downloadedMediaFormat(item) }
    var copiedRecently by remember { mutableStateOf(false) }

    LaunchedEffect(copiedRecently) {
        if (copiedRecently) {
            delay(1600)
            copiedRecently = false
        }
    }

    val details by produceState(
        initialValue = LocalMediaDetails(
            fileSizeText = formatFileSize(item.localUri),
            formattedDate = formatDownloadDateTime(item.timestamp),
            durationText = null,
            dimensionsText = null,
            resolutionLabel = null
        ),
        item.localUri,
        item.timestamp,
        mediaKind
    ) {
        value = withContext(Dispatchers.IO) {
            extractLocalMediaDetails(item, mediaKind)
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetShape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = sheetShape,
        containerColor = colors.elevated,
        contentColor = colors.textPrimary,
        scrimColor = colors.scrimOverlay,
        contentWindowInsets = { WindowInsets.navigationBars },
        dragHandle = {
            // Sleek interactive Apple-style top handle for smooth drag-down dismissal
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colors.textMuted.copy(alpha = 0.45f))
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 18.dp)
        ) {
            // 1. Top Header Bar: Physical LEFT = Exit Round Button, Physical RIGHT = "معلومات" Capsule
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Physical LEFT side: Circular Exit Button (48dp accessible target around 42dp Cove glass circle)
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onDismiss)
                            .testTag("info_sheet_close_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .specularRim(
                                    target = CoveRimTarget.FILE_ACTION_ROUND_BUTTON,
                                    capsule = true,
                                    radius = 21.dp
                                )
                                .liquidGlass(
                                    fillColor = colors.dock,
                                    washAlpha = colors.glassDockAlpha,
                                    capsule = true,
                                    radius = 21.dp,
                                    borderColor = colors.borderStandard,
                                    borderWidth = if (colors.isDark) 0.dp else 0.8.dp,
                                    rimLightAlpha = 0f,
                                    pressFeedback = true,
                                    disableNativeRim = true
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "إغلاق",
                                tint = colors.textPrimary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    // Physical RIGHT side: "معلومات" Capsule with Specular Rim + Cove Glass
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Row(
                            modifier = Modifier
                                .height(42.dp)
                                .specularRim(
                                    target = CoveRimTarget.FILE_ACTION_CAPSULE,
                                    capsule = true,
                                    radius = 21.dp
                                )
                                .liquidGlass(
                                    fillColor = colors.dock,
                                    washAlpha = colors.glassDockAlpha,
                                    capsule = true,
                                    radius = 21.dp,
                                    borderColor = colors.borderStandard,
                                    borderWidth = if (colors.isDark) 0.dp else 0.8.dp,
                                    rimLightAlpha = 0f,
                                    pressFeedback = false,
                                    disableNativeRim = true
                                )
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = colors.accentGlow,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "معلومات",
                                color = colors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = CoveArabic
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 2. Media Title & Type Capsule Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.badgeSoftBg)
                        .border(0.75.dp, colors.badgeBorder, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = mediaKind.label,
                        color = colors.accentGlow,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = CoveArabic
                    )
                }
                Text(
                    text = item.title,
                    color = colors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = CoveArabic,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 3. Exact Original Platform URL Read-Only Full-Capsule Field + Copy Icon Button at the Start
            val hasSourceUrl = item.mediaUrl.isNotBlank()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .specularRim(
                        target = CoveRimTarget.FILE_ACTION_CAPSULE,
                        capsule = true,
                        radius = 24.dp
                    )
                    .liquidGlass(
                        fillColor = colors.surfaceSubtle,
                        washAlpha = 1f,
                        capsule = true,
                        radius = 24.dp,
                        borderColor = colors.borderStandard,
                        borderWidth = if (colors.isDark) 0.dp else 0.8.dp,
                        rimLightAlpha = 0f,
                        pressFeedback = false,
                        disableNativeRim = true
                    )
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hasSourceUrl) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable {
                                clipboard.setText(AnnotatedString(item.mediaUrl))
                                copiedRecently = true
                                Toast.makeText(context, "تم نسخ الرابط", Toast.LENGTH_SHORT).show()
                            }
                            .testTag("info_copy_url_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .specularRim(
                                    target = CoveRimTarget.FILE_ACTION_ROUND_BUTTON,
                                    capsule = true,
                                    radius = 18.dp
                                )
                                .clip(CircleShape)
                                .background(
                                    if (copiedRecently) colors.success.copy(alpha = 0.20f)
                                    else colors.tabActiveBg
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (copiedRecently) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = "نسخ الرابط",
                                tint = if (copiedRecently) colors.success else colors.accentGlow,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            tint = colors.textMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = if (hasSourceUrl) item.mediaUrl else "الرابط الأصلي غير متوفر لهذا الملف",
                        color = if (hasSourceUrl) colors.textPrimary else colors.textMuted,
                        fontSize = 12.sp,
                        fontFamily = CoveArabic,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp)
                            .testTag("info_source_url_text")
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 4. Compact 2x2 Full-Capsule Metadata Grid (No Scrolling)
            val secondTileLabel = when (mediaKind) {
                DownloadedMediaKind.IMAGE -> "الأبعاد"
                else -> "المدة"
            }
            val secondTileValue = when (mediaKind) {
                DownloadedMediaKind.IMAGE -> details.dimensionsText ?: "غير متوفر"
                else -> details.durationText ?: "غير متوفر"
            }
            val secondTileIcon = when (mediaKind) {
                DownloadedMediaKind.IMAGE -> Icons.Rounded.PhotoSizeSelectLarge
                else -> Icons.Rounded.Schedule
            }

            val formatSummary = buildString {
                append(formatText)
                val quality = details.resolutionLabel
                if (!quality.isNullOrBlank()) {
                    append(" • ")
                    append(quality)
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InfoMetaTile(
                        icon = Icons.Rounded.CalendarToday,
                        label = "تاريخ التنزيل",
                        value = details.formattedDate,
                        modifier = Modifier.weight(1f)
                    )
                    InfoMetaTile(
                        icon = secondTileIcon,
                        label = secondTileLabel,
                        value = secondTileValue,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InfoMetaTile(
                        icon = Icons.Rounded.SdStorage,
                        label = "الحجم",
                        value = details.fileSizeText,
                        modifier = Modifier.weight(1f)
                    )
                    InfoMetaTile(
                        icon = Icons.Rounded.HighQuality,
                        label = "الصيغة",
                        value = formatSummary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoMetaTile(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val colors = CoveColors
    Column(
        modifier = modifier
            .clip(CircleShape)
            .background(colors.surfaceSubtle)
            .border(
                width = if (colors.isDark) 0.5.dp else 0.75.dp,
                color = colors.borderStandard,
                shape = CircleShape
            )
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.accentGlow,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                color = colors.textSecondary,
                fontSize = 11.sp,
                fontFamily = CoveArabic,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = value,
            color = colors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = CoveArabic,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// ============================================================================
//  4. Sharing & Media Metadata Helpers
// ============================================================================

internal fun shareDownloadedFile(
    context: Context,
    item: DownloadItem,
    mediaKind: DownloadedMediaKind
) {
    val path = item.localUri ?: return
    val file = File(path)
    if (!file.exists()) {
        Toast.makeText(context, "الملف غير موجود للمشاركة", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val contentUri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrElse { Uri.fromFile(file) }

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mediaKind.mimeType
            putExtra(Intent.EXTRA_STREAM, contentUri)
            clipData = ClipData.newRawUri(item.title, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "مشاركة الملف").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    } catch (e: Exception) {
        Toast.makeText(context, "فشلت مشاركة الملف", Toast.LENGTH_SHORT).show()
    }
}

private fun formatFileSize(localUri: String?): String {
    if (localUri.isNullOrBlank()) return "غير معروف"
    val file = File(localUri)
    if (!file.exists()) return "غير متوفر"
    val bytes = file.length()
    if (bytes <= 0L) return "غير معروف"
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) return String.format(Locale.US, "%.2f GB", gb)
    val mb = bytes / (1024.0 * 1024.0)
    if (mb >= 1.0) return String.format(Locale.US, "%.1f MB", mb)
    val kb = bytes / 1024.0
    return String.format(Locale.US, "%.1f KB", kb)
}

private fun formatDownloadDateTime(timestamp: Long): String {
    if (timestamp <= 0L) return "غير معروف"
    val sdf = SimpleDateFormat("yyyy/MM/dd • hh:mm a", Locale("ar"))
    return sdf.format(Date(timestamp))
}

private fun formatDurationMs(durationMs: Long): String {
    if (durationMs <= 0L) return "00:00"
    val totalSeconds = durationMs / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private fun extractLocalMediaDetails(
    item: DownloadItem,
    kind: DownloadedMediaKind
): LocalMediaDetails {
    val fileSize = formatFileSize(item.localUri)
    val formattedDate = formatDownloadDateTime(item.timestamp)
    val path = item.localUri ?: return LocalMediaDetails(fileSize, formattedDate, null, null, null)
    val file = File(path)
    if (!file.exists() || !file.isFile) {
        return LocalMediaDetails(fileSize, formattedDate, null, null, null)
    }

    var durationText: String? = null
    var dimensionsText: String? = null
    var resolutionLabel: String? = null

    if (kind == DownloadedMediaKind.IMAGE) {
        runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                dimensionsText = "${opts.outWidth} × ${opts.outHeight}"
            }
        }
    } else if (kind == DownloadedMediaKind.VIDEO || kind == DownloadedMediaKind.AUDIO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            if (durMs != null && durMs > 0L) {
                durationText = formatDurationMs(durMs)
            }
            if (kind == DownloadedMediaKind.VIDEO) {
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                if (width != null && height != null && width > 0 && height > 0) {
                    val shortSide = minOf(width, height)
                    resolutionLabel = "${shortSide}p"
                    dimensionsText = "$width × $height"
                }
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { retriever.release() }
        }
    }

    return LocalMediaDetails(
        fileSizeText = fileSize,
        formattedDate = formattedDate,
        durationText = durationText,
        dimensionsText = dimensionsText,
        resolutionLabel = resolutionLabel
    )
}
