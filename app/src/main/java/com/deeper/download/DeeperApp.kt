package com.deeper.download

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import com.deeper.download.engine.DownloadStore
import com.deeper.download.platform.DownloadEngine
import com.deeper.download.platform.DownloadService
import com.deeper.download.platform.FileSaver
import com.deeper.download.platform.NetworkMonitor
import com.deeper.download.platform.Notifier
import com.deeper.download.platform.SettingsRepository
import com.deeper.download.platform.ThemeMode
import java.io.File

class DeeperApp : Application() {
    lateinit var settings: SettingsRepository
        private set
    lateinit var notifier: Notifier
        private set
    lateinit var engine: DownloadEngine
        private set

    override fun onCreate() {
        super.onCreate()
        settings = SettingsRepository(this)
        applyTheme(settings.settings.value.theme)
        notifier = Notifier(this)
        val partDir = File(getExternalFilesDir(null) ?: filesDir, "progress")
        engine = DownloadEngine(
            settings = settings,
            saver = FileSaver(this),
            network = NetworkMonitor(this),
            notifier = notifier,
            store = DownloadStore(File(filesDir, "downloads.json")),
            metaDir = partDir,
            startService = { DownloadService.start(this) },
        )
    }

    companion object {
        fun applyTheme(mode: ThemeMode) {
            AppCompatDelegate.setDefaultNightMode(
                when (mode) {
                    ThemeMode.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                    ThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                    ThemeMode.DARK -> AppCompatDelegate.MODE_NIGHT_YES
                },
            )
        }
    }
}

val Context.deeperApp: DeeperApp get() = applicationContext as DeeperApp
