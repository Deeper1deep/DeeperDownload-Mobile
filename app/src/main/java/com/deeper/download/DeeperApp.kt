package com.deeper.download

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import com.deeper.download.browser.ProtectionManager
import com.deeper.download.core.RequestContext
import com.deeper.download.core.VolatileRequestContextProvider
import com.deeper.download.core.YouTubeExtractionCache
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStore
import com.deeper.download.core.NetworkGate
import com.deeper.download.core.RecoveryPolicy
import com.deeper.download.core.ServiceNeed
import com.deeper.download.core.networkGate
import com.deeper.download.core.torrentRecoveryNeed
import com.deeper.download.core.torrentServiceNeed
import com.deeper.download.platform.TorrentService
import com.deeper.download.engine.Http
import com.deeper.download.engine.NewPipeYouTubeSource
import com.deeper.download.engine.YouTubeKeyResolver
import com.deeper.download.engine.fetchBounded
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import com.deeper.download.platform.DownloadEngine
import com.deeper.download.platform.DownloadRecovery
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

    /** The WebView's User-Agent, once the browser exists; downloads send the same one. Kept as a mirror of [requestContextProvider]'s snapshot for call sites that only need the UA. */
    @Volatile var webUserAgent: String? = null

    /** The live browser request context (active page, UA, incognito flag), updated by the browser view model on the main thread. */
    val requestContextProvider = VolatileRequestContextProvider()

    lateinit var settings: SettingsRepository
        private set
    lateinit var notifier: Notifier
        private set
    lateinit var engine: DownloadEngine
        private set
    lateinit var torrentEngine: com.deeper.download.torrent.TorrentEngine
        private set
    /** The single view of the network that every part of the app uses. */
    lateinit var network: NetworkMonitor
        private set
    lateinit var httpClient: OkHttpClient
        private set
    /** Reads video pages with yt-dlp (Python starts on first use). */
    val videoSites: com.deeper.download.engine.VideoSiteSource by lazy { com.deeper.download.platform.YtDlpSource(this) }
    lateinit var protection: ProtectionManager
        private set
    lateinit var diagnostics: com.deeper.download.platform.Diagnostics
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** True while any screen of the app is visible; the floating bubble only shows when it is false. */
    val inForeground = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** Set by the browser view model: releases background tab WebViews on system memory pressure. */
    @Volatile var tabMemoryHandler: ((Int) -> Unit)? = null

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        tabMemoryHandler?.invoke(level)
    }

    /** After an app update, drop the web view cache once so pages never show stale content (for example old ad rules). */
    private fun clearBrowserCacheAfterUpdate() {
        runCatching {
            val prefs = getSharedPreferences("app_state", MODE_PRIVATE)
            val last = prefs.getLong("last_version_code", -1L)
            val now = if (android.os.Build.VERSION.SDK_INT >= 28) {
                packageManager.getPackageInfo(packageName, 0).longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0).versionCode.toLong()
            }
            if (last != -1L && last != now) {
                android.os.Handler(mainLooper).post {
                    runCatching {
                        val view = android.webkit.WebView(this)
                        view.clearCache(true)
                        // Saved site data (storage that sites keep, where ad code can survive an update). Cookies and logins stay.
                        android.webkit.WebStorage.getInstance().deleteAllData()
                        view.destroy()
                    }
                }
                // The ad lists are downloaded again and the blocker is rebuilt at this start.
                prefs.edit().putBoolean(com.deeper.download.browser.ProtectionManager.K_RESET_PENDING, true).apply()
            }
            prefs.edit().putLong("last_version_code", now).apply()
        }
    }

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityStarted(activity: android.app.Activity) { started++; inForeground.value = true }
            override fun onActivityStopped(activity: android.app.Activity) { started = (started - 1).coerceAtLeast(0); inForeground.value = started > 0 }
            override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: android.os.Bundle?) = Unit
            override fun onActivityResumed(activity: android.app.Activity) = Unit
            override fun onActivityPaused(activity: android.app.Activity) = Unit
            override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: android.os.Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        })
        settings = SettingsRepository(this)
        clearBrowserCacheAfterUpdate()
        applyTheme(settings.settings.value.theme)
        // The local diagnostics log (private, never sent anywhere); the
        // crash recorder is installed before anything else can fail.
        diagnostics = com.deeper.download.platform.Diagnostics(this)
        diagnostics.installCrashHandler()
        notifier = Notifier(this)
        // The real mobile User-Agent of the installed WebView provider; downloads and the browser share it.
        runCatching { android.webkit.WebSettings.getDefaultUserAgent(this) }
            .getOrNull()?.takeIf { it.isNotBlank() }?.let { Http.userAgent = it }
        webUserAgent = Http.userAgent
        // One shared client: its network interceptor applies the browser's
        // request context per hop (Referer/Origin/UA) and the browser's
        // cookies per hop URL, HTTPS only — see RequestContextInterceptor.
        httpClient = Http.newClient(requestContextProvider, Http.WebViewCookieSource())
        protection = ProtectionManager(this, httpClient, appScope)
        // Remote WebView debugging only in debuggable builds.
        android.webkit.WebView.setWebContentsDebuggingEnabled(
            applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0,
        )
        protection.start()
        com.deeper.download.browser.PrivateSession.sweepLeftovers()
        val partDir = File(getExternalFilesDir(null) ?: filesDir, "progress")
        // The extraction cache and source behind the engine's key
        // resolver: a 403/410 on a paired download re-extracts fresh
        // (cache bypassed via forget) and re-matches the stored
        // quality key. This source is used ONLY for key resolution;
        // the sheet and Add-Link flows keep their own sources.
        val youTubeCache = YouTubeExtractionCache()
        val youTubeSource = NewPipeYouTubeSource(httpClient, requestContextProvider, youTubeCache)
        network = NetworkMonitor(this)
        engine = DownloadEngine(
            settings = settings,
            saver = FileSaver(this),
            network = network,
            notifier = notifier,
            store = DownloadStore(File(filesDir, "downloads.json")),
            metaDir = partDir,
            startService = { DownloadService.start(this) },
            // Context is re-derived on every start/resume from the stored
            // referer plus the live UA snapshot, so a restart or a desktop
            // toggle cannot replay a stale frozen header map. A download started
            // in a private tab is marked private and gets no normal-profile cookies.
            contextFor = { item: DownloadItem ->
                RequestContext(
                    pageUrl = item.referer,
                    userAgent = requestContextProvider.current?.userAgent ?: webUserAgent,
                    incognito = item.isPrivate,
                )
            },
            wake = ScheduleAlarm(this)::arm,
            client = httpClient,
            // Playlist entries are added as pages; their file is picked when they start.
            resolvePage = { pageUrl, isPrivate ->
                com.deeper.download.engine.LinkAnalyzer(
                    httpClient,
                    com.deeper.download.engine.NewPipeYouTubeSource(httpClient, requestContextProvider),
                    videoSites = videoSites,
                ).analyze(
                    pageUrl,
                    if (isPrivate) RequestContext(pageUrl = null, userAgent = null, incognito = true) else null,
                ).candidates.firstOrNull()
            },
            mergeTempDir = File(cacheDir, "merge_tmp"),
        )
        // Fresh key resolution for paired downloads (see
        // DownloadEngine.youTubeKeyResolver): one bounded extraction,
        // cache bypassed, key matched against the rebuilt quality
        // list. A missing key fails the download as `quality_gone`.
        engine.youTubeKeyResolver = { page, key ->
            YouTubeKeyResolver.resolveKey(
                pageUrl = page,
                key = key,
                fetch = { url -> youTubeSource.fetchBounded(url) },
                forget = { url -> youTubeCache.forget(url) },
            ).let { resolved -> resolved.videoUrl to resolved.audioUrl }
        }
        // Torrents: the engine is cheap to build (the native library loads
        // only inside start(), on its own thread, and a failure lands in
        // its startError flow instead of crashing the app).
        torrentEngine = com.deeper.download.torrent.TorrentEngine(
            workRoot = File(getExternalFilesDir(null) ?: filesDir, "torrent-work"),
            store = com.deeper.download.torrent.TorrentStore(File(filesDir, "torrent-data")),
            exporter = com.deeper.download.torrent.TorrentExporter(this),
            scope = appScope,
            connectionsLimit = if (getSystemService(android.app.ActivityManager::class.java).isLowRamDevice) {
                com.deeper.download.torrent.TorrentEngine.LOW_MEMORY_CONNECTIONS_LIMIT
            } else {
                com.deeper.download.torrent.TorrentEngine.CONNECTIONS_LIMIT
            },
        )
        // The network rule is in place before any torrent is restored, then follows every change.
        torrentEngine.setNetworkGate(currentGate())
        torrentEngine.start()
        appScope.launch {
            combine(network.online, network.linkState, settings.settings) { _, _, _ -> currentGate() }
                .distinctUntilChanged()
                .collect { torrentEngine.setNetworkGate(it) }
        }
        // The torrent service runs while torrents have work. Android may refuse a start from the
        // background, so it is asked again whenever the app comes to the front.
        appScope.launch {
            combine(torrentEngine.items.map { torrentServiceNeed(it) }.distinctUntilChanged(), inForeground) { need, _ -> need }
                .collect { if (it == ServiceNeed.ACTIVE) TorrentService.start(this@DeeperApp) }
        }
        // While work is unfinished, keep one WorkManager job scheduled as a safety net for process
        // death (see DownloadRecovery); it is cancelled when nothing is left to do.
        appScope.launch {
            // An empty list that is merely still loading must not cancel the scheduled work.
            torrentEngine.awaitLoaded()
            combine(engine.items, engine.clockWaiting, torrentEngine.items) { items, waiting, torrents ->
                RecoveryPolicy.combine(RecoveryPolicy.need(items, waiting), torrentRecoveryNeed(torrents))
            }
                .distinctUntilChanged()
                .collect { runCatching { DownloadRecovery.apply(this@DeeperApp, it) } }
        }
    }

    private fun currentGate(): NetworkGate {
        val link = network.linkState.value
        return networkGate(network.online.value, link.onWifi, link.metered, settings.settings.value.wifiOnly)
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
