package com.deeper.download

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import android.webkit.CookieManager
import com.deeper.download.browser.ProtectionManager
import com.deeper.download.core.RequestHeaders
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStore
import com.deeper.download.engine.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import com.deeper.download.platform.DownloadEngine
import com.deeper.download.platform.DownloadService
import com.deeper.download.platform.FileSaver
import com.deeper.download.platform.NetworkMonitor
import com.deeper.download.platform.Notifier
import com.deeper.download.platform.ScheduleAlarm
import com.deeper.download.platform.SettingsRepository
import com.deeper.download.platform.ThemeMode
import java.io.File

class DeeperApp : Application() {
    /** Set only by debug builds started with the `deeper.skip_home` extra (the emulator test), so it can use its own page. */
    @Volatile var skipHomePage = false

    /** The WebView's User-Agent, once the browser exists; downloads send the same one. */
    @Volatile var webUserAgent: String? = null

    lateinit var settings: SettingsRepository
        private set
    lateinit var notifier: Notifier
        private set
    lateinit var engine: DownloadEngine
        private set
    lateinit var torrentEngine: com.deeper.download.torrent.TorrentEngine
        private set
    lateinit var httpClient: OkHttpClient
        private set
    lateinit var protection: ProtectionManager
        private set
    lateinit var diagnostics: com.deeper.download.platform.Diagnostics
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        settings = SettingsRepository(this)
        applyTheme(settings.settings.value.theme)
        // The local diagnostics log (private, never sent anywhere); the
        // crash recorder is installed before anything else can fail.
        diagnostics = com.deeper.download.platform.Diagnostics(this)
        diagnostics.installCrashHandler()
        notifier = Notifier(this)
        // Sends the browser's cookies for each address the app requests, redirects included, and only to that address.
        httpClient = Http.newClient().newBuilder().addNetworkInterceptor { chain ->
            val request = chain.request()
            val cookie = if (request.header("Cookie") == null) {
                runCatching { CookieManager.getInstance().getCookie(request.url.toString()) }.getOrNull()
            } else {
                null
            }
            chain.proceed(if (cookie.isNullOrEmpty()) request else request.newBuilder().header("Cookie", cookie).build())
        }.build()
        protection = ProtectionManager(this, httpClient, appScope)
        protection.start()
        val partDir = File(getExternalFilesDir(null) ?: filesDir, "progress")
        engine = DownloadEngine(
            settings = settings,
            saver = FileSaver(this),
            network = NetworkMonitor(this),
            notifier = notifier,
            store = DownloadStore(File(filesDir, "downloads.json")),
            metaDir = partDir,
            startService = { DownloadService.start(this) },
            headersFor = { item: DownloadItem -> RequestHeaders.build(item.referer, webUserAgent) },
            wake = ScheduleAlarm(this)::arm,
            client = httpClient,
        )
        // Torrents: the engine is cheap to build (the native library loads
        // only inside start(), on its own thread, and a failure lands in
        // its startError flow instead of crashing the app).
        torrentEngine = com.deeper.download.torrent.TorrentEngine(
            workRoot = File(getExternalFilesDir(null) ?: filesDir, "torrent-work"),
            store = com.deeper.download.torrent.TorrentStore(File(filesDir, "torrent-data")),
            exporter = com.deeper.download.torrent.TorrentExporter(this),
            scope = appScope,
        )
        torrentEngine.start()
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
