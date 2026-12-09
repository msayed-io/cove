package com.example.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ThemeMode(val key: String, val labelAr: String) {
    SYSTEM("system", "تلقائي"),
    DARK("dark", "داكن OLED"),
    LIGHT("light", "فاتح");

    companion object {
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

enum class DefaultDownloadFormat(val key: String, val labelAr: String) {
    VIDEO("video", "فيديو MP4"),
    AUDIO("audio", "صوت M4A");

    companion object {
        fun fromKey(key: String?): DefaultDownloadFormat = entries.firstOrNull { it.key == key } ?: VIDEO
    }
}

enum class VideoQualityPref(val key: String, val labelAr: String, val shortLabel: String, val maxHeight: Int?) {
    BEST("best", "أعلى جودة متاحة (4K/HD)", "الأعلى", null),
    Q1080("1080p", "دقة عالية 1080p FHD", "1080p", 1080),
    Q720("720p", "دقة متوازنة 720p HD", "720p", 720),
    Q480("480p", "توفير البيانات 480p SD", "480p", 480);

    companion object {
        fun fromKey(key: String?): VideoQualityPref = entries.firstOrNull { it.key == key } ?: BEST
    }
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val reducedGlassTransparency: Boolean = false,
    val defaultFormat: DefaultDownloadFormat = DefaultDownloadFormat.VIDEO,
    val videoQuality: VideoQualityPref = VideoQualityPref.BEST,
    val wifiOnlyDownloads: Boolean = false,
    val embedAudioArtwork: Boolean = true,
    val saveCompanionThumbnails: Boolean = true,
    val saveSearchHistory: Boolean = true
)

/**
 * Thread-safe reactive persistence store for Cove user preferences.
 * Reads synchronously at launch so ThemeMode renders with zero flicker.
 */
object AppSettingsStore {
    private const val PREFS_NAME = "cove_app_settings"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_REDUCED_TRANSPARENCY = "reduced_glass_transparency"
    private const val KEY_DEFAULT_FORMAT = "default_format"
    private const val KEY_VIDEO_QUALITY = "video_quality"
    private const val KEY_WIFI_ONLY = "wifi_only_downloads"
    private const val KEY_EMBED_AUDIO_ARTWORK = "embed_audio_artwork"
    private const val KEY_SAVE_THUMBNAILS = "save_companion_thumbnails"
    private const val KEY_SAVE_SEARCH_HISTORY = "save_search_history"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    val current: AppSettings
        get() = _settings.value

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            _settings.value = readFromPrefs(sp)
        }
    }

    private fun ensurePrefs(context: Context?): SharedPreferences? {
        if (prefs == null && context != null) {
            init(context)
        }
        return prefs
    }

    private fun readFromPrefs(sp: SharedPreferences): AppSettings = AppSettings(
        themeMode = ThemeMode.fromKey(sp.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.key)),
        reducedGlassTransparency = sp.getBoolean(KEY_REDUCED_TRANSPARENCY, false),
        defaultFormat = DefaultDownloadFormat.fromKey(sp.getString(KEY_DEFAULT_FORMAT, DefaultDownloadFormat.VIDEO.key)),
        videoQuality = VideoQualityPref.fromKey(sp.getString(KEY_VIDEO_QUALITY, VideoQualityPref.BEST.key)),
        wifiOnlyDownloads = sp.getBoolean(KEY_WIFI_ONLY, false),
        embedAudioArtwork = sp.getBoolean(KEY_EMBED_AUDIO_ARTWORK, true),
        saveCompanionThumbnails = sp.getBoolean(KEY_SAVE_THUMBNAILS, true),
        saveSearchHistory = sp.getBoolean(KEY_SAVE_SEARCH_HISTORY, true)
    )

    fun setThemeMode(context: Context?, mode: ThemeMode) {
        updateState(context, { it.copy(themeMode = mode) }) {
            putString(KEY_THEME_MODE, mode.key)
        }
    }

    fun setReducedGlassTransparency(context: Context?, enabled: Boolean) {
        updateState(context, { it.copy(reducedGlassTransparency = enabled) }) {
            putBoolean(KEY_REDUCED_TRANSPARENCY, enabled)
        }
    }

    fun setDefaultFormat(context: Context?, format: DefaultDownloadFormat) {
        updateState(context, { it.copy(defaultFormat = format) }) {
            putString(KEY_DEFAULT_FORMAT, format.key)
        }
    }

    fun setVideoQuality(context: Context?, quality: VideoQualityPref) {
        updateState(context, { it.copy(videoQuality = quality) }) {
            putString(KEY_VIDEO_QUALITY, quality.key)
        }
    }

    fun setWifiOnlyDownloads(context: Context?, enabled: Boolean) {
        updateState(context, { it.copy(wifiOnlyDownloads = enabled) }) {
            putBoolean(KEY_WIFI_ONLY, enabled)
        }
    }

    fun setEmbedAudioArtwork(context: Context?, enabled: Boolean) {
        updateState(context, { it.copy(embedAudioArtwork = enabled) }) {
            putBoolean(KEY_EMBED_AUDIO_ARTWORK, enabled)
        }
    }

    fun setSaveCompanionThumbnails(context: Context?, enabled: Boolean) {
        updateState(context, { it.copy(saveCompanionThumbnails = enabled) }) {
            putBoolean(KEY_SAVE_THUMBNAILS, enabled)
        }
    }

    fun setSaveSearchHistory(context: Context?, enabled: Boolean) {
        updateState(context, { it.copy(saveSearchHistory = enabled) }) {
            putBoolean(KEY_SAVE_SEARCH_HISTORY, enabled)
        }
    }

    private inline fun updateState(
        context: Context?,
        crossinline transform: (AppSettings) -> AppSettings,
        crossinline persist: SharedPreferences.Editor.() -> Unit
    ) {
        val sp = ensurePrefs(context)
        _settings.update { transform(it) }
        sp?.edit()?.apply {
            persist()
            apply()
        }
    }
}
