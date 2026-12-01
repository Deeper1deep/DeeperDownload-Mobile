package com.deeper.download.platform

import android.content.Context
import com.deeper.download.core.ChunkPlan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val connections: Int = ChunkPlan.DEFAULT_CONNECTIONS,
    /** 0 means unlimited. */
    val maxConcurrent: Int = 3,
    /** 0 means unlimited. */
    val globalSpeedLimitBps: Long = 0,
    val folderPerType: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
)

/** Small key-value store for user choices. Nothing here ever leaves the device. */
class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = state.asStateFlow()

    private fun read() = AppSettings(
        connections = prefs.getInt(K_CONNECTIONS, ChunkPlan.DEFAULT_CONNECTIONS)
            .takeIf { it in ChunkPlan.CONNECTION_OPTIONS } ?: ChunkPlan.DEFAULT_CONNECTIONS,
        maxConcurrent = prefs.getInt(K_CONCURRENT, 3).takeIf { it in CONCURRENT_OPTIONS } ?: 3,
        globalSpeedLimitBps = prefs.getLong(K_LIMIT, 0).coerceAtLeast(0),
        folderPerType = prefs.getBoolean(K_FOLDERS, false),
        theme = runCatching { ThemeMode.valueOf(prefs.getString(K_THEME, null) ?: "") }
            .getOrDefault(ThemeMode.SYSTEM),
    )

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(state.value)
        prefs.edit()
            .putInt(K_CONNECTIONS, next.connections)
            .putInt(K_CONCURRENT, next.maxConcurrent)
            .putLong(K_LIMIT, next.globalSpeedLimitBps)
            .putBoolean(K_FOLDERS, next.folderPerType)
            .putString(K_THEME, next.theme.name)
            .apply()
        state.value = next
    }

    companion object {
        val CONCURRENT_OPTIONS = listOf(1, 2, 3, 5, 0)

        /** Speed limit choices in bytes per second; 0 is unlimited. */
        val SPEED_LIMIT_OPTIONS = listOf(0L, 256L * 1024, 512L * 1024, 1024L * 1024, 2L * 1024 * 1024, 5L * 1024 * 1024)

        private const val K_CONNECTIONS = "connections"
        private const val K_CONCURRENT = "concurrent"
        private const val K_LIMIT = "speed_limit"
        private const val K_FOLDERS = "folder_per_type"
        private const val K_THEME = "theme"
    }
}
