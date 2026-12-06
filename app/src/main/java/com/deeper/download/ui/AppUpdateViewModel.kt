package com.deeper.download.ui

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.deeper.download.core.ReleaseManifest
import com.deeper.download.core.UpdateDecision
import com.deeper.download.core.decideUpdate
import com.deeper.download.core.shouldCheckUpdate
import com.deeper.download.deeperApp
import com.deeper.download.platform.ApkDownloadResult
import com.deeper.download.platform.AppUpdateChecker
import com.deeper.download.platform.AppUpdateInstall
import com.deeper.download.platform.LinkState
import com.deeper.download.platform.NetworkMonitor
import com.deeper.download.platform.deleteUpdateApk
import com.deeper.download.platform.newUpdateHttpClient
import com.deeper.download.platform.updateApkFile
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/** Why the last download attempt failed, for the error wording. */
enum class UpdateDownloadError { NONE, DOWNLOAD, VERIFICATION }

/** Everything the update banner, dialogs and Settings rows need to render. */
data class UpdateState(
    val manifest: ReleaseManifest? = null,
    val decision: UpdateDecision? = null,
    val checking: Boolean = false,
    /** A manual check finished without usable update information. Automatic checks fail silently instead. */
    val manualCheckFailed: Boolean = false,
    val dismissedVersionCode: Int = 0,
    /** The update-confirmation dialog (non-forced flow) should be shown. */
    val showConfirm: Boolean = false,
    val downloading: Boolean = false,
    val receivedBytes: Long = 0L,
    val downloadError: UpdateDownloadError = UpdateDownloadError.NONE,
    /** A verified APK is waiting for the install-permission decision / installer launch. */
    val readyToInstallFile: File? = null,
    /** The unknown-sources dialog should be shown (install permission is missing). */
    val showInstallBlocked: Boolean = false,
    /** The user returned from Settings without granting install permission. */
    val installPermissionDenied: Boolean = false,
    val installedVersionCode: Int = 0,
    val installedVersionName: String = "",
) {
    /** True when an update exists and the user has not dismissed this version's banner. */
    val bannerVisible: Boolean
        get() = manifest != null && decision != null && decision != UpdateDecision.UP_TO_DATE &&
            decision != UpdateDecision.FORCED && manifest.versionCode != dismissedVersionCode

    /** True when the update must be installed before the app can be used. Dismissal never applies. */
    val forced: Boolean
        get() = manifest != null && decision == UpdateDecision.FORCED
}

/**
 * The single owner of update state, shared by AppRoot (banner, dialogs,
 * app-start check) and SettingsScreen (rows) through the Activity's
 * ViewModel store: both call `viewModel()` and get this same instance.
 * No download ever starts without the user tapping Update (or Retry in
 * the forced dialog, which is itself the explicit tap).
 */
class AppUpdateViewModel(app: Application) : AndroidViewModel(app) {
    private val settingsRepo = app.deeperApp.settings
    private val networkMonitor = NetworkMonitor(app)
    private val checker = AppUpdateChecker(newUpdateHttpClient())

    /** The current network, for the mobile-data warning in the confirmation dialog. */
    val linkState: StateFlow<LinkState> = networkMonitor.linkState

    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var downloadJob: Job? = null

    init {
        val context = app.applicationContext
        val (code, name) = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                info.versionCode
            }
            versionCode to (info.versionName ?: "")
        }.getOrDefault(0 to "")
        _state.update { it.copy(installedVersionCode = code, installedVersionName = name) }
        viewModelScope.launch {
            settingsRepo.settings.collect { settings ->
                _state.update { it.copy(dismissedVersionCode = settings.dismissedUpdateVersionCode) }
            }
        }
    }

    /**
     * Runs one manifest check. Automatic checks run at most once per
     * 12 hours (persisted last-check time); manual checks always fetch
     * and always record the attempt time. A failed automatic check is
     * silent; a failed manual check sets [UpdateState.manualCheckFailed]
     * so Settings can say so. Never throws.
     */
    fun check(manual: Boolean) {
        val current = _state.value
        if (current.checking) return
        if (!manual) {
            val lastCheck = settingsRepo.settings.value.lastUpdateCheckMillis.takeIf { it > 0 }
            if (!shouldCheckUpdate(lastCheck, System.currentTimeMillis())) return
        }
        _state.update { it.copy(checking = true, manualCheckFailed = false) }
        viewModelScope.launch {
            val manifest = runCatching { checker.fetchManifest() }.getOrNull()
            if (manifest != null) {
                val decision = decideUpdate(current.installedVersionCode, manifest)
                // A different manifest version invalidates any verified
                // APK already waiting: never install a stale file.
                val versionChanged = current.manifest != null && current.manifest.versionCode != manifest.versionCode
                if (versionChanged) deleteUpdateApk(getApplication())
                settingsRepo.update { it.copy(lastUpdateCheckMillis = System.currentTimeMillis()) }
                _state.update {
                    it.copy(
                        manifest = manifest,
                        decision = decision,
                        checking = false,
                        manualCheckFailed = false,
                        downloadError = UpdateDownloadError.NONE,
                        readyToInstallFile = if (versionChanged) null else it.readyToInstallFile,
                        showInstallBlocked = if (versionChanged) false else it.showInstallBlocked,
                        installPermissionDenied = if (versionChanged) false else it.installPermissionDenied,
                    )
                }
            } else {
                if (manual) {
                    settingsRepo.update { it.copy(lastUpdateCheckMillis = System.currentTimeMillis()) }
                }
                _state.update { it.copy(checking = false, manualCheckFailed = manual) }
            }
        }
    }

    /** Hides the banner for this version only; the Settings row stays visible and a newer version shows again. */
    fun dismissBanner() {
        val versionCode = _state.value.manifest?.versionCode ?: return
        settingsRepo.update { it.copy(dismissedUpdateVersionCode = versionCode) }
    }

    fun showConfirm() {
        _state.update { it.copy(showConfirm = true, downloadError = UpdateDownloadError.NONE) }
    }

    fun hideConfirm() {
        _state.update { it.copy(showConfirm = false) }
    }

    /**
     * Starts the APK download after the user's explicit tap. Any
     * previous partial file is deleted first; a fresh download is
     * always safe. Progress, cancellation and verification are handled
     * by [AppUpdateChecker]; on success the verified file waits in
     * [UpdateState.readyToInstallFile] for the install-permission step.
     */
    fun startDownload(context: Context) {
        val manifest = _state.value.manifest ?: return
        if (_state.value.downloading) return
        downloadJob?.cancel()
        _state.update {
            it.copy(
                showConfirm = false,
                downloading = true,
                receivedBytes = 0L,
                downloadError = UpdateDownloadError.NONE,
                readyToInstallFile = null,
                showInstallBlocked = false,
                installPermissionDenied = false,
            )
        }
        val destFile = updateApkFile(context.applicationContext)
        deleteUpdateApk(context.applicationContext)
        downloadJob = viewModelScope.launch {
            val result = checker.downloadApk(manifest, destFile) { received, _ ->
                _state.update { it.copy(receivedBytes = received) }
            }
            when (result) {
                is ApkDownloadResult.Downloaded -> _state.update {
                    it.copy(downloading = false, readyToInstallFile = result.file)
                }
                ApkDownloadResult.VerificationFailed -> _state.update {
                    it.copy(downloading = false, downloadError = UpdateDownloadError.VERIFICATION)
                }
                ApkDownloadResult.Failed -> _state.update {
                    it.copy(downloading = false, downloadError = UpdateDownloadError.DOWNLOAD)
                }
                ApkDownloadResult.Cancelled -> _state.update {
                    it.copy(downloading = false, receivedBytes = 0L)
                }
            }
        }
    }

    /** Cancels an in-progress download; the partial file is deleted by the checker. */
    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _state.update { it.copy(downloading = false, receivedBytes = 0L) }
    }

    /** The installer was launched: clear the waiting file. */
    fun clearReadyToInstall() {
        _state.update { it.copy(readyToInstallFile = null, showInstallBlocked = false, installPermissionDenied = false) }
    }

    /**
     * The Update button's entry point (banner and Settings): when a
     * verified APK is already waiting, go straight to the installer
     * instead of downloading again; otherwise show the confirmation
     * dialog, which is where the download is authorized.
     */
    fun onUpdateTapped() {
        if (_state.value.readyToInstallFile != null) {
            attemptInstall()
        } else {
            showConfirm()
        }
    }

    /**
     * Hands the verified APK to the system installer when installs are
     * allowed, or shows the unknown-sources dialog when they are not.
     * Launching uses the application context (with a new task), so the
     * call site never needs an Activity.
     */
    fun attemptInstall() {
        val file = _state.value.readyToInstallFile ?: return
        if (_state.value.downloading) return
        if (!AppUpdateInstall.canRequestInstalls(getApplication())) {
            showInstallBlocked()
            return
        }
        if (AppUpdateInstall.launchInstall(getApplication(), file)) {
            clearReadyToInstall()
        } else {
            // No installer activity could handle the intent: offer the
            // Settings screen as the next step rather than stranding the user.
            showInstallBlocked()
        }
    }

    /** Re-checks install permission after the user returns from Settings, and launches the installer when granted. */
    fun onReturnedFromInstallSettings() {
        val file = _state.value.readyToInstallFile ?: return
        if (AppUpdateInstall.canRequestInstalls(getApplication())) {
            _state.update { it.copy(showInstallBlocked = false, installPermissionDenied = false) }
            if (AppUpdateInstall.launchInstall(getApplication(), file)) {
                clearReadyToInstall()
            } else {
                showInstallBlocked()
            }
        } else {
            markInstallPermissionDenied()
        }
    }

    fun showInstallBlocked() {
        _state.update { it.copy(showInstallBlocked = true, installPermissionDenied = false) }
    }

    /** The user returned from Settings without the permission: keep the dialog, now with the denied wording and Retry. */
    fun markInstallPermissionDenied() {
        _state.update { it.copy(showInstallBlocked = true, installPermissionDenied = true) }
    }

    /**
     * Dismisses the unknown-sources dialog. The verified APK stays
     * waiting, so tapping Update again goes straight to the installer
     * (or back to this dialog) without re-downloading.
     */
    fun hideInstallBlocked() {
        _state.update { it.copy(showInstallBlocked = false, installPermissionDenied = false) }
    }
}
