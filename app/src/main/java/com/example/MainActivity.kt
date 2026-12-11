package com.example

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.view.ViewCompat
import coil.compose.AsyncImage
import com.example.ui.theme.*
import com.example.domain.*
import com.liquidglass.ui.ExpandingLabelPillNavBar
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.regex.Pattern

fun hasStoragePermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
    } else {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }
}

class MainActivity : ComponentActivity() {
    private lateinit var downloadViewModel: DownloadViewModel
    private lateinit var searchViewModel: SearchViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }

        // Publish dynamic shortcuts for Direct Share Target integration
        publishShareShortcuts()
        com.example.data.AppSettingsStore.init(applicationContext)

        val rootComposeView = ComposeView(this).apply {
            consumeWindowInsets = false
            setContent {
                downloadViewModel = viewModel()
                searchViewModel = viewModel()
                val appSettings by com.example.data.AppSettingsStore.settings.collectAsState()
                val systemDark = isSystemInDarkTheme()
                val resolvedDarkTheme = when (appSettings.themeMode) {
                    com.example.data.ThemeMode.SYSTEM -> systemDark
                    com.example.data.ThemeMode.DARK -> true
                    com.example.data.ThemeMode.LIGHT -> false
                }
            
            var showSplash by remember { mutableStateOf(true) }
            
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(2000) // 2.0 seconds delay for splash
                showSplash = false
            }

            val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
            ) { _ -> }

            LaunchedEffect(Unit) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    permissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            
            // Handle initial intent
            LaunchedEffect(intent) {
                handleSharedIntent(intent)
            }

            CoveTheme(
                darkTheme = resolvedDarkTheme,
                reducedTransparency = appSettings.reducedGlassTransparency
            ) {
                // Enforce RTL layout direction for professional Arabic experience
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    AnimatedContent(
                        targetState = showSplash,
                        transitionSpec = {
                            fadeIn(animationSpec = tween(800, easing = LinearOutSlowInEasing)) togetherWith 
                            fadeOut(animationSpec = tween(800, easing = FastOutSlowInEasing))
                        },
                        label = "SplashTransition"
                    ) { isSplash ->
                        if (isSplash) {
                            SplashScreen()
                        } else {
                            Scaffold(
                                modifier = Modifier.fillMaxSize(),
                                containerColor = MaterialTheme.colorScheme.background,
                                contentWindowInsets = WindowInsets(0, 0, 0, 0)
                            ) { _ ->
                                MainScreen(
                                    viewModel = downloadViewModel,
                                    searchViewModel = searchViewModel,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            }
            }
        }
        setContentView(rootComposeView)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleSharedIntent(intent)
    }

    private fun handleSharedIntent(intent: Intent?) {
        if (intent?.getStringExtra("tab") == "HISTORY") {
            if (::downloadViewModel.isInitialized) {
                downloadViewModel.requestedTab = ScreenTab.HISTORY
            }
        }
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!sharedText.isNullOrEmpty()) {
                val url = extractUrl(sharedText)
                if (url != null) {
                    if (::downloadViewModel.isInitialized) {
                        downloadViewModel.setUrl(url)
                        downloadViewModel.fetchMedia()
                        Toast.makeText(this, getString(R.string.share_success_alert), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun extractUrl(text: String): String? {
        val urlRegex = "https?://[\\w\\-]+(\\.[\\w\\-]+)+[/#?]?.*"
        val pattern = Pattern.compile(urlRegex, Pattern.CASE_INSENSITIVE)
        val matcher = pattern.matcher(text)
        if (matcher.find()) {
            return matcher.group()
        }
        return null
    }

    private fun publishShareShortcuts() {
        try {
            val shortcutInfoList = listOf(
                ShortcutInfoCompat.Builder(this, "share_shortcut")
                    .setShortLabel("تحميل وسائط")
                    .setLongLabel("تحميل من إنستغرام وفيسبوك")
                    .setIcon(IconCompat.createWithResource(this, R.mipmap.ic_launcher))
                    .setCategories(setOf("com.example.category.TEXT_SHARE_TARGET"))
                    .setIntent(Intent(this, ShareActivity::class.java).apply {
                        action = Intent.ACTION_SEND
                        type = "text/plain"
                    })
                    .setLongLived(true)
                    .build()
            )
            ShortcutManagerCompat.addDynamicShortcuts(this, shortcutInfoList)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}

enum class ScreenTab {
    DOWNLOAD, HISTORY, SETTINGS, WHATSAPP_STATUS
}


private fun tabOrder(tab: ScreenTab): Int = when (tab) {
    ScreenTab.DOWNLOAD -> 0
    ScreenTab.HISTORY -> 1
    ScreenTab.SETTINGS -> 2
    ScreenTab.WHATSAPP_STATUS -> 3
}

private fun tabToNavIndex(tab: ScreenTab): Int = when (tab) {
    ScreenTab.SETTINGS, ScreenTab.WHATSAPP_STATUS -> 0
    ScreenTab.HISTORY -> 1
    ScreenTab.DOWNLOAD -> 2
}

private fun navIndexToTab(index: Int): ScreenTab = when (index) {
    0 -> ScreenTab.SETTINGS
    1 -> ScreenTab.HISTORY
    else -> ScreenTab.DOWNLOAD
}

@Composable
fun PopularSiteItem(
    name: String,
    color: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable { onClick() }
            .padding(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(color),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = name,
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = CoveColors.textPrimary
        )
    }
}


@OptIn(ExperimentalAnimationApi::class)
@Composable
fun MainScreen(viewModel: DownloadViewModel, searchViewModel: SearchViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val playerViewModel: PlayerViewModel = viewModel()
    
    var hasPermissionState by remember { mutableStateOf(hasStoragePermission(context)) }

    val requestPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        hasPermissionState = hasStoragePermission(context)
        com.example.api.NetworkModule.downloadRepository.scanDownloadedFiles()
    }

    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    hasPermissionState = hasStoragePermission(context)
                    com.example.api.NetworkModule.downloadRepository.scanDownloadedFiles()
                }
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE,
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    playerViewModel.persistCurrentPosition()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            playerViewModel.persistCurrentPosition()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val requestStoragePermission = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                try {
                    val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    context.startActivity(intent)
                } catch (ex: Exception) {
                    Toast.makeText(context, "لم نتمكن من فتح الإعدادات تلقائياً. يرجى تفعيلها يدوياً.", Toast.LENGTH_LONG).show()
                }
            }
        } else {
            requestPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    Manifest.permission.READ_EXTERNAL_STORAGE
                )
            )
        }
    }
    val scrapingState by viewModel.scrapingState.collectAsState()
    val downloads by viewModel.downloads.collectAsState()
    var currentTab by rememberSaveable { mutableStateOf(ScreenTab.DOWNLOAD) }
    var showDownloadStartedDialog by remember { mutableStateOf(false) }
    val showFullPlayer by playerViewModel.showFullPlayer.collectAsState()
    val currentPlayerMediaItem by playerViewModel.currentMediaItem.collectAsState()
    val currentPlaybackIsLocal = currentPlayerMediaItem?.localConfiguration?.uri?.scheme == "file"
    var localGalleryLaunch by remember { mutableStateOf<MediaGalleryLaunch?>(null) }
    var isLocalGalleryVisible by remember { mutableStateOf(false) }

    val searchQuery by searchViewModel.query.collectAsState()
    var fileSearchQuery by remember { mutableStateOf("") }
    var selectedFileTab by remember { mutableStateOf("الكل") }

    val searchResolveState by searchViewModel.resolveState.collectAsState()
    val isReadyForDownload = searchResolveState is StreamResolveState.Ready && (searchResolveState as StreamResolveState.Ready).forDownload

    LaunchedEffect(Unit) {
        playerViewModel.initController(context)
        com.example.status.StatusAutoSaveWorker.triggerImmediateIfEnabled(context)
    }

    LaunchedEffect(viewModel.requestedTab) {
        viewModel.requestedTab?.let {
            currentTab = it
            viewModel.requestedTab = null
        }
    }

    BackHandler(enabled = currentTab != ScreenTab.DOWNLOAD && !showFullPlayer && !isLocalGalleryVisible) {
        currentTab = if (currentTab == ScreenTab.WHATSAPP_STATUS) ScreenTab.SETTINGS else ScreenTab.DOWNLOAD
    }

    val colors = CoveColors
    val glassSampler = rememberCobaltGlassSampler()
    val parentComposition = rememberCompositionContext()
    val backdropViewState = remember { mutableStateOf<android.view.View?>(null) }

    CompositionLocalProvider(LocalGlassSampler provides glassSampler) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(colors.void)
        ) {
            // Sibling ComposeView backdrop so ExpandingLabelPillNavBar refracts live screen content
            AndroidView(
                factory = { ctx ->
                    ComposeView(ctx).apply {
                        consumeWindowInsets = false
                        layoutParams = android.view.ViewGroup.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                        setParentCompositionContext(parentComposition)
                        addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
                            override fun onViewAttachedToWindow(v: android.view.View) {
                                ViewCompat.requestApplyInsets(v)
                            }
                            override fun onViewDetachedFromWindow(v: android.view.View) = Unit
                        })
                        setContent {
                            val colors = CoveColors
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(colors.void)
                            ) {
                                com.example.ui.theme.CobaltAtmosphericBackground()

                                AnimatedContent(
                                    targetState = currentTab,
                                    transitionSpec = {
                                        val targetIndex = tabOrder(targetState)
                                        val currentIndex = tabOrder(initialState)
                                        if (targetIndex < currentIndex) {
                                            (slideInHorizontally { width -> -width } + fadeIn()) togetherWith
                                                    (slideOutHorizontally { width -> width } + fadeOut())
                                        } else {
                                            (slideInHorizontally { width -> width } + fadeIn()) togetherWith
                                                    (slideOutHorizontally { width -> -width } + fadeOut())
                                        }
                                    },
                                    label = "ScreenSwitch",
                                    modifier = Modifier.fillMaxSize()
                                ) { tab ->
                when (tab) {
                    ScreenTab.DOWNLOAD -> {
                        val isSearching by searchViewModel.isSearching.collectAsState()
                        if (isSearching) {
                            val searchListState = rememberLazyListState()
                            val searchBackdrop = rememberProgressiveBlurBackdrop()
                            val searchState by searchViewModel.state.collectAsState()
                            val searchInvalidationKey: () -> Any = {
                                (searchListState.firstVisibleItemIndex.toLong() shl 32) or
                                    (searchListState.firstVisibleItemScrollOffset.toLong() and 0xFFFFFFFFL) xor
                                    searchState.hashCode().toLong()
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .imePadding()
                            ) {
                                val focusManager = LocalFocusManager.current
                                val keyboardController = LocalSoftwareKeyboardController.current
                                val suggestionsActive by searchViewModel.searchSuggestionsActive.collectAsState()
                                val suggestionList by searchViewModel.suggestions.collectAsState()
                                val suggestionsLoading by searchViewModel.suggestionsLoading.collectAsState()

                                CoveProgressiveTopBlur(
                                    backdropLayer = searchBackdrop,
                                    invalidationKey = searchInvalidationKey,
                                    extraTopOffset = 10.dp,
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .zIndex(1f)
                                )

                                // 1. Search capsule and dropdown share one width and one Cove surface.
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .zIndex(2f) // Ensure header sits above status bar scrim & scrolling results
                                        .windowInsetsPadding(
                                            WindowInsets.safeDrawing.only(
                                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                                            )
                                        )
                                        .padding(top = 10.dp, start = 16.dp, end = 16.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    // Floating Exit Capsule Button
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .specularRim(
                                                target = CoveRimTarget.SEARCH_EXIT_CIRCLE,
                                                capsule = true,
                                                radius = 21.dp
                                            )
                                            .liquidGlass(
                                                fillColor = colors.searchBar,
                                                washAlpha = colors.glassCapsuleAlpha,
                                                capsule = true,
                                                radius = 21.dp,
                                                borderColor = colors.borderStandard,
                                                borderWidth = if (colors.isDark) 0.dp else 0.8.dp,
                                                rimLightAlpha = 0f,
                                                pressFeedback = true,
                                                disableNativeRim = true
                                            )
                                            .clickable { searchViewModel.setSearching(false) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "إغلاق البحث",
                                            tint = colors.textPrimary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }

                                    // The input and suggestions live in this same weighted column:
                                    // its width is exactly the input width, never the exit-button width.
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(42.dp)
                                                .specularRim(
                                                    target = CoveRimTarget.SEARCH_MODE_CAPSULE,
                                                    capsule = true,
                                                    radius = 21.dp
                                                )
                                                .liquidGlass(
                                                    fillColor = colors.searchBarFocused,
                                                    washAlpha = 1f,
                                                    radius = 21.dp,
                                                    capsule = true,
                                                    borderColor = colors.borderStandard,
                                                    borderWidth = if (colors.isDark) 0.dp else 0.8.dp,
                                                    rimLightAlpha = 0f,
                                                    pressFeedback = false,
                                                    disableNativeRim = true
                                                )
                                                .clip(CircleShape)
                                                .padding(horizontal = 16.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Search,
                                                contentDescription = null,
                                                tint = colors.accentGlow,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))

                                            val focusRequester = remember { FocusRequester() }
                                            LaunchedEffect(Unit) {
                                                if (searchQuery.isBlank()) {
                                                    focusRequester.requestFocus()
                                                } else {
                                                    focusManager.clearFocus(force = true)
                                                    keyboardController?.hide()
                                                }
                                            }

                                            BasicTextField(
                                                value = searchQuery,
                                                onValueChange = { searchViewModel.onQueryChange(it) },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .focusRequester(focusRequester),
                                                textStyle = TextStyle(
                                                    color = colors.textPrimary,
                                                    fontSize = 14.sp,
                                                    fontFamily = CoveArabic
                                                ),
                                                cursorBrush = SolidColor(colors.accentGlow),
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                                keyboardActions = KeyboardActions(onSearch = {
                                                    if (searchQuery.isNotBlank()) {
                                                        searchViewModel.performSearch(searchQuery)
                                                        focusManager.clearFocus(force = true)
                                                        keyboardController?.hide()
                                                    }
                                                }),
                                                decorationBox = { innerTextField ->
                                                    if (searchQuery.isEmpty()) {
                                                        Text(
                                                            text = "بحث أو أدخل عنوان...",
                                                            color = colors.textMuted,
                                                            fontSize = 14.sp,
                                                            fontFamily = CoveArabic
                                                        )
                                                    }
                                                    innerTextField()
                                                }
                                            )
                                            if (searchQuery.isNotEmpty()) {
                                                IconButton(
                                                    onClick = { searchViewModel.onQueryChange("", fetchAutocomplete = false) },
                                                    modifier = Modifier.size(24.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Close, "Clear", tint = colors.textPrimary, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                        if (suggestionsActive) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(horizontal = 14.dp),
                                                color = colors.borderStandard,
                                                thickness = 0.5.dp
                                            )
                                            SearchSuggestionsPanel(
                                                suggestions = suggestionList,
                                                loading = suggestionsLoading,
                                                topCornerRadius = 21.dp,
                                                onSelect = { suggestion ->
                                                    searchViewModel.performSearch(suggestion)
                                                    focusManager.clearFocus(force = true)
                                                    keyboardController?.hide()
                                                }
                                            )
                                        }
                                    }
                                }

                                // 2. Main Search Body Content (scrolls behind floating glass search header & progressive blur)
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .zIndex(0f)
                                        .progressiveBlurBackdrop(searchBackdrop, searchInvalidationKey)
                                ) {
                                    if (suggestionsActive) {
                                        // Suggestions are displayed inside the matching-width header surface above.
                                    } else if (searchState is SearchUiState.Idle && searchQuery.isEmpty()) {
                                        // Keep the current empty state while the search field is untouched.
                                    } else {
                                        SearchScreen(
                                            viewModel = viewModel,
                                            searchViewModel = searchViewModel,
                                            listState = searchListState,
                                            overlayHeader = true
                                        )
                                    }
                                }
                            }
                        } else {
                            CobaltHome(
                                viewModel = viewModel,
                                searchViewModel = searchViewModel,
                                hasPermission = hasPermissionState,
                                onRequestPermission = requestStoragePermission,
                                onShowStarted = { showDownloadStartedDialog = it },
                                onSearchQuery = { q ->
                                    searchViewModel.setSearching(true)
                                    searchViewModel.performSearch(q)
                                }
                            )
                        }
            }
            ScreenTab.HISTORY -> {
                        val openDownloadedGallery: (DownloadItem) -> Unit = { tappedItem ->
                            val galleryItems = downloads
                                .filter { candidate ->
                                    val isCompleted = candidate.progress == 1f || candidate.statusText.contains("بنجاح")
                                    val path = candidate.localUri
                                    isCompleted &&
                                        path != null &&
                                        downloadedMediaKind(candidate) != DownloadedMediaKind.UNKNOWN &&
                                        runCatching { File(path).isFile }.getOrDefault(false)
                                }
                                .sortedByDescending { it.timestamp }
                            if (galleryItems.any { it.id == tappedItem.id }) {
                                playerViewModel.setShowFullPlayer(false)
                                localGalleryLaunch = MediaGalleryLaunch(galleryItems, tappedItem.id)
                                isLocalGalleryVisible = true
                            }
                        }

                        MyFilesScreen(
                            downloads = downloads,
                            hasPermissionState = hasPermissionState,
                            onRequestPermission = requestStoragePermission,
                            fileSearchQuery = fileSearchQuery,
                            onFileSearchQueryChange = { fileSearchQuery = it },
                            selectedFileTab = selectedFileTab,
                            onSelectedFileTabChange = { selectedFileTab = it },
                            viewModel = viewModel,
                            context = context,
                            onOpenGallery = openDownloadedGallery
                        )
                    }
                    ScreenTab.SETTINGS -> {
                        SettingsScreen(
                            searchViewModel = searchViewModel,
                            onOpenWhatsAppStatuses = { currentTab = ScreenTab.WHATSAPP_STATUS }
                        )
                    }
                    ScreenTab.WHATSAPP_STATUS -> {
                        com.example.status.WhatsAppStatusScreen(
                            hasPermissionState = hasPermissionState,
                            onRequestPermission = requestStoragePermission,
                            onBack = { currentTab = ScreenTab.SETTINGS },
                            onOpenGallery = { galleryItems, tappedItem ->
                                if (galleryItems.any { it.id == tappedItem.id }) {
                                    playerViewModel.setShowFullPlayer(false)
                                    localGalleryLaunch = MediaGalleryLaunch(galleryItems, tappedItem.id)
                                    isLocalGalleryVisible = true
                                }
                            }
                        )
                    }
                }
            }
                        }
                    }
                    backdropViewState.value = this
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

        // Liquid-glass ExpandingLabelPillNavBar docked floating at the bottom (hidden when download window or status sub-screen is active)
        if (!isReadyForDownload && currentTab != ScreenTab.WHATSAPP_STATUS) {
            val navTabs = remember {
                listOf(
                    ExpandingLabelPillNavBar.TabItem(
                        id = "settings",
                        label = "الإعدادات",
                        icon = ExpandingLabelPillNavBar.IconType.SETTINGS
                    ),
                    ExpandingLabelPillNavBar.TabItem(
                        id = "downloads",
                        label = "التنزيلات",
                        icon = ExpandingLabelPillNavBar.IconType.LIBRARY
                    ),
                    ExpandingLabelPillNavBar.TabItem(
                        id = "search",
                        label = "بحث",
                        icon = ExpandingLabelPillNavBar.IconType.SEARCH
                    )
                )
            }
            val latestOnTabSelected by rememberUpdatedState<(ScreenTab) -> Unit> { currentTab = it }
            var lastSyncedTab by remember { mutableStateOf(currentTab) }
            var lastDarkState by remember { mutableStateOf<Boolean?>(null) }
            var lastBackdropView by remember { mutableStateOf<android.view.View?>(null) }
            var lastBackdropDark by remember { mutableStateOf<Boolean?>(null) }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                MiniPlayer(
                    viewModel = playerViewModel,
                    onClick = {
                        if (currentPlaybackIsLocal && localGalleryLaunch != null) {
                            isLocalGalleryVisible = true
                        } else {
                            playerViewModel.setShowFullPlayer(true)
                        }
                    }
                )

                AndroidView(
                    factory = { ctx ->
                        val initialIsDark = colors.isDark
                        val initialTheme = if (initialIsDark) {
                            ExpandingLabelPillNavBar.GlassTheme.dark()
                        } else {
                            ExpandingLabelPillNavBar.GlassTheme.light()
                        }
                        ExpandingLabelPillNavBar(ctx).apply {
                            layoutParams = android.view.ViewGroup.LayoutParams(
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                            configure(
                                tabs = navTabs,
                                mode = ExpandingLabelPillNavBar.BarMode.EXPANDING_LABEL,
                                theme = initialTheme,
                                initialIndex = tabToNavIndex(currentTab)
                            )
                            onTabSelectedListener = { index, _ ->
                                val nextTab = navIndexToTab(index)
                                lastSyncedTab = nextTab
                                latestOnTabSelected(nextTab)
                            }
                            lastDarkState = initialIsDark
                            lastSyncedTab = currentTab
                        }
                    },
                    update = { bar ->
                        val isDarkNow = colors.isDark
                        if (lastDarkState != isDarkNow) {
                            lastDarkState = isDarkNow
                            bar.setTheme(
                                if (isDarkNow) ExpandingLabelPillNavBar.GlassTheme.dark()
                                else ExpandingLabelPillNavBar.GlassTheme.light()
                            )
                        }
                        val source = backdropViewState.value
                        if (source != null && (lastBackdropView !== source || lastBackdropDark != isDarkNow)) {
                            lastBackdropView = source
                            lastBackdropDark = isDarkNow
                            bar.setBackdropSource(
                                sourceView = source,
                                captureScale = 0.5f,
                                frostBlurRadius = 2.4f,
                                glassOpacity = 0.18f,
                                fallbackBgColor = colors.void.toArgb()
                            )
                        }
                        if (lastSyncedTab != currentTab) {
                            lastSyncedTab = currentTab
                            bar.selectTab(
                                index = tabToNavIndex(currentTab),
                                animate = true
                            )
                        }
                    },
                    modifier = Modifier
                        .wrapContentSize()
                        .testTag("expanding_nav_bar")
                )
            }
        }

        if (showFullPlayer) {
            FullPlayerScreen(
                viewModel = playerViewModel,
                downloadViewModel = viewModel,
                onClose = { playerViewModel.setShowFullPlayer(false) }
            )
        }

        if (isLocalGalleryVisible) {
            localGalleryLaunch?.let { launch ->
                LocalMediaGalleryScreen(
                    items = launch.items,
                    initialItemId = launch.initialItemId,
                    playerViewModel = playerViewModel,
                    onClose = { isLocalGalleryVisible = false },
                    onCurrentItemChanged = { itemId ->
                        if (localGalleryLaunch?.initialItemId != itemId) {
                            localGalleryLaunch = launch.copy(initialItemId = itemId)
                        }
                    }
                )
            }
        }

        // Ultra-polished compact started download overlay with fully rounded edges
        if (showDownloadStartedDialog) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.scrimOverlay)
                    .clickable(enabled = true, onClick = {}, onClickLabel = null, role = null),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    shape = RoundedCornerShape(32.dp),
                    colors = CardDefaults.cardColors(containerColor = colors.elevated),
                    modifier = Modifier
                        .width(280.dp)
                        .padding(16.dp),
                    border = BorderStroke(1.dp, colors.borderStandard)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(colors.accentPrimary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.ArrowDownward,
                                contentDescription = null,
                                tint = colors.onAccentPrimary,
                                modifier = Modifier.size(32.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = "بدأ التنزيل!",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = colors.textPrimary,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(20.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    showDownloadStartedDialog = false
                                    currentTab = ScreenTab.HISTORY
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.accentPrimary,
                                    contentColor = colors.onAccentPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp),
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text(
                                    text = "عرض",
                                    color = colors.onAccentPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }

                            Button(
                                onClick = {
                                    showDownloadStartedDialog = false
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.secondaryButtonBg,
                                    contentColor = colors.secondaryButtonContent
                                ),
                                border = BorderStroke(0.5.dp, colors.borderStandard),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp),
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text(
                                    text = "ليس الآن",
                                    color = colors.secondaryButtonContent,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
}

