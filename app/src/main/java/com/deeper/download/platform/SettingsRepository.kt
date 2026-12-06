package com.deeper.download.platform

import android.content.Context
import com.deeper.download.core.ChunkPlan
import com.deeper.download.core.DEFAULT_ACCENT_ID
import com.deeper.download.core.DownloadSchedule
import com.deeper.download.core.ScheduleDay
import com.deeper.download.core.isAccentId
import com.deeper.download.core.scheduleDaysFromMask
import com.deeper.download.core.scheduleDaysToMask
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** How web pages are requested by default: the mobile or the desktop version of a site. Stored only for now; the browser reads it in a later change. */
enum class BrowserMode { MOBILE, DESKTOP }

data class AppSettings(
    /** The last app versionCode the user has seen (0 = never recorded, i.e. a first install). Drives the What's New dialog. */
    val lastSeenVersionCode: Int = 0,
    val connections: Int = ChunkPlan.DEFAULT_CONNECTIONS,
    /** 0 means unlimited. */
    val maxConcurrent: Int = 3,
    /** 0 means unlimited. */
    val globalSpeedLimitBps: Long = 0,
    val folderPerType: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** A preset id from core/AccentColors, or DEFAULT_ACCENT_ID for the palette's own primary. */
    val accentId: String = DEFAULT_ACCENT_ID,
    val browserMode: BrowserMode = BrowserMode.MOBILE,
    /** Privacy toggles (stored now; the cookie one is applied by the browser in a later step). */
    val blockThirdPartyCookies: Boolean = false,
    val doNotTrack: Boolean = false,
    val blockCosmeticAds: Boolean = true,
    /** Show the floating progress bubble over other apps while downloads run (needs the overlay permission). */
    val floatingBubble: Boolean = false,
    /** Stored only for now; the download engine reads it in a later change. */
    val wifiOnly: Boolean = false,
    /** The document-tree URI of a custom save folder, or "" for the default. Stored only for now; the engine reads it in a later change. */
    val saveFolderUri: String = "",
    /** True once the first-run intro was finished or skipped. */
    val onboardingDone: Boolean = false,
    /** True once the system notification-permission prompt has been shown. */
    val notificationAsked: Boolean = false,
    /** Epoch millis of the last completed update-manifest check attempt (0 = never). Drives the 12-hour throttle. */
    val lastUpdateCheckMillis: Long = 0,
    /** The manifest versionCode whose update banner the user dismissed (0 = none). A newer version shows the banner again. */
    val dismissedUpdateVersionCode: Int = 0,
    /**
     * The global download schedule, or null for none (downloads may always start). Its own wifiOnly
     * flag is not stored or used: the engine applies the app-wide [wifiOnly] setting instead.
     */
    val schedule: DownloadSchedule? = null,
    /** New tabs opened by pages (target=_blank / window.open) load in the background instead of taking focus. */
    val openTabsInBackground: Boolean = false,
)

/** Small key-value store for user choices. Nothing here ever leaves the device. */
class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = state.asStateFlow()

    private fun read() = AppSettings(
        lastSeenVersionCode = prefs.getInt(K_LAST_SEEN_VERSION, 0),
        connections = prefs.getInt(K_CONNECTIONS, ChunkPlan.DEFAULT_CONNECTIONS)
            .takeIf { it in ChunkPlan.CONNECTION_OPTIONS } ?: ChunkPlan.DEFAULT_CONNECTIONS,
        maxConcurrent = prefs.getInt(K_CONCURRENT, 3).takeIf { it in CONCURRENT_OPTIONS } ?: 3,
        globalSpeedLimitBps = prefs.getLong(K_LIMIT, 0).coerceAtLeast(0),
        folderPerType = prefs.getBoolean(K_FOLDERS, false),
        theme = runCatching { ThemeMode.valueOf(prefs.getString(K_THEME, null) ?: "") }
            .getOrDefault(ThemeMode.SYSTEM),
        accentId = prefs.getString(K_ACCENT, null)?.takeIf { isAccentId(it) } ?: DEFAULT_ACCENT_ID,
        browserMode = runCatching { BrowserMode.valueOf(prefs.getString(K_BROWSER_MODE, null) ?: "") }
            .getOrDefault(BrowserMode.MOBILE),
        blockThirdPartyCookies = prefs.getBoolean(K_BLOCK_3P_COOKIES, false),
        doNotTrack = prefs.getBoolean(K_DO_NOT_TRACK, false),
        blockCosmeticAds = prefs.getBoolean(K_BLOCK_COSMETIC, true),
        floatingBubble = prefs.getBoolean(K_FLOATING_BUBBLE, false),
        wifiOnly = prefs.getBoolean(K_WIFI_ONLY, false),
        saveFolderUri = prefs.getString(K_SAVE_FOLDER, null) ?: "",
        onboardingDone = prefs.getBoolean(K_ONBOARDING_DONE, false),
        notificationAsked = prefs.getBoolean(K_NOTIFICATION_ASKED, false),
        lastUpdateCheckMillis = prefs.getLong(K_LAST_UPDATE_CHECK, 0).coerceAtLeast(0),
        dismissedUpdateVersionCode = prefs.getInt(K_DISMISSED_UPDATE_VERSION, 0).coerceAtLeast(0),
        schedule = readSchedule(),
        openTabsInBackground = prefs.getBoolean(K_TABS_BACKGROUND, false),
    )

    private fun readSchedule(): DownloadSchedule? {
        val start = prefs.getInt(K_SCHEDULE_START, -1)
        if (start !in 0..1439) return null
        return DownloadSchedule(
            startMinutesOfDay = start,
            endMinutesOfDay = prefs.getInt(K_SCHEDULE_END, -1).takeIf { it in 0..1439 },
            days = scheduleDaysFromMask(prefs.getInt(K_SCHEDULE_DAYS, scheduleDaysToMask(ScheduleDay.entries.toSet()))),
        )
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(state.value)
        prefs.edit()
            .putInt(K_LAST_SEEN_VERSION, next.lastSeenVersionCode)
            .putInt(K_CONNECTIONS, next.connections)
            .putInt(K_CONCURRENT, next.maxConcurrent)
            .putLong(K_LIMIT, next.globalSpeedLimitBps)
            .putBoolean(K_FOLDERS, next.folderPerType)
            .putString(K_THEME, next.theme.name)
            .putString(K_ACCENT, next.accentId)
            .putString(K_BROWSER_MODE, next.browserMode.name)
            .putBoolean(K_BLOCK_3P_COOKIES, next.blockThirdPartyCookies)
            .putBoolean(K_DO_NOT_TRACK, next.doNotTrack)
            .putBoolean(K_BLOCK_COSMETIC, next.blockCosmeticAds)
            .putBoolean(K_FLOATING_BUBBLE, next.floatingBubble)
            .putBoolean(K_WIFI_ONLY, next.wifiOnly)
            .putString(K_SAVE_FOLDER, next.saveFolderUri)
            .putBoolean(K_ONBOARDING_DONE, next.onboardingDone)
            .putBoolean(K_NOTIFICATION_ASKED, next.notificationAsked)
            .putLong(K_LAST_UPDATE_CHECK, next.lastUpdateCheckMillis)
            .putInt(K_DISMISSED_UPDATE_VERSION, next.dismissedUpdateVersionCode)
            .putInt(K_SCHEDULE_START, next.schedule?.startMinutesOfDay ?: -1)
            .putInt(K_SCHEDULE_END, next.schedule?.endMinutesOfDay ?: -1)
            .putInt(K_SCHEDULE_DAYS, scheduleDaysToMask(next.schedule?.days ?: ScheduleDay.entries.toSet()))
            .putBoolean(K_TABS_BACKGROUND, next.openTabsInBackground)
            .apply()
        state.value = next
    }

    companion object {
        val CONCURRENT_OPTIONS = listOf(1, 2, 3, 5, 0)

        /** Speed limit choices in bytes per second; 0 is unlimited. */
        val SPEED_LIMIT_OPTIONS = listOf(0L, 256L * 1024, 512L * 1024, 1024L * 1024, 2L * 1024 * 1024, 5L * 1024 * 1024)

        private const val K_LAST_SEEN_VERSION = "last_seen_version"
        private const val K_CONNECTIONS = "connections"
        private const val K_CONCURRENT = "concurrent"
        private const val K_LIMIT = "speed_limit"
        private const val K_FOLDERS = "folder_per_type"
        private const val K_THEME = "theme"
        private const val K_ACCENT = "accent"
        private const val K_BROWSER_MODE = "browser_mode"
        private const val K_BLOCK_3P_COOKIES = "block_3p_cookies"
        private const val K_DO_NOT_TRACK = "do_not_track"
        private const val K_BLOCK_COSMETIC = "block_cosmetic_ads"
        private const val K_FLOATING_BUBBLE = "floating_bubble"
        private const val K_WIFI_ONLY = "wifi_only"
        private const val K_SAVE_FOLDER = "save_folder_uri"
        private const val K_ONBOARDING_DONE = "onboarding_done"
        private const val K_NOTIFICATION_ASKED = "notification_asked"
        private const val K_LAST_UPDATE_CHECK = "last_update_check_millis"
        private const val K_DISMISSED_UPDATE_VERSION = "dismissed_update_version"
        private const val K_SCHEDULE_START = "schedule_start"
        private const val K_SCHEDULE_END = "schedule_end"
        private const val K_SCHEDULE_DAYS = "schedule_days"
        private const val K_TABS_BACKGROUND = "tabs_open_background"
    }
}
