package com.deeper.download.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.deeper.download.engine.Io
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val checkedAt: Long) : UpdateState
    /** A newer version exists. [asset] is null when it has no package for this device's architecture. */
    data class Available(val info: UpdateInfo, val asset: UpdateAsset?) : UpdateState
    data class Downloading(val info: UpdateInfo, val asset: UpdateAsset, val progress: Float) : UpdateState
    data class WaitingVerification(val info: UpdateInfo, val asset: UpdateAsset) : UpdateState
    data class Verifying(val info: UpdateInfo, val asset: UpdateAsset) : UpdateState
    data class Verified(val info: UpdateInfo, val asset: UpdateAsset, val file: File) : UpdateState
    data class VerificationFailed(val info: UpdateInfo, val asset: UpdateAsset, val actual: String?) : UpdateState
    data class Failed(val offline: Boolean, val duringDownload: Boolean) : UpdateState
}

/**
 * Checks for a newer release, downloads it and verifies its SHA-256 before it can be installed.
 * It only talks to the network when the person taps "check" or "download".
 */
class UpdateManager(context: Context, private val client: OkHttpClient) {
    private val appContext = context.applicationContext
    private val dir = File(appContext.cacheDir, "updates")

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    val deviceAbis: List<String> get() = Build.SUPPORTED_ABIS.toList()

    val installedCode: Long
        get() = runCatching {
            val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        }.getOrDefault(0L)

    suspend fun check() {
        if (_state.value is UpdateState.Checking || _state.value is UpdateState.Downloading || _state.value is UpdateState.Verifying) return
        _state.value = UpdateState.Checking
        try {
            val text = withContext(Io.dispatcher) {
                client.newCall(Request.Builder().url(MANIFEST_URL).build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("http ${resp.code}")
                    val body = resp.body ?: throw IOException("empty")
                    if (body.contentLength() > 256 * 1024) throw IOException("too large")
                    body.string()
                }
            }
            val info = UpdateCore.parse(text) ?: throw IOException("bad manifest")
            _state.value = if (UpdateCore.isNewer(info, installedCode)) {
                UpdateState.Available(info, UpdateCore.pickAsset(info, deviceAbis))
            } else {
                UpdateState.UpToDate(System.currentTimeMillis())
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            _state.value = UpdateState.Idle
            throw e
        } catch (e: Exception) {
            _state.value = UpdateState.Failed(offline = e.isConnectivity(), duringDownload = false)
        }
    }

    suspend fun download() {
        val current = _state.value
        val (info, asset) = when (current) {
            is UpdateState.Available -> current.info to (current.asset ?: return)
            is UpdateState.VerificationFailed -> current.info to current.asset
            else -> return
        }
        _state.value = UpdateState.Downloading(info, asset, 0f)
        val target = File(dir, "DeeperDownload-${info.versionName.filter { it.isLetterOrDigit() || it == '.' || it == '-' }}.apk")
        try {
            withContext(Io.dispatcher) {
                dir.mkdirs()
                dir.listFiles()?.forEach { it.delete() }
                client.newCall(Request.Builder().url(asset.url).build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("http ${resp.code}")
                    val body = resp.body ?: throw IOException("empty")
                    val total = body.contentLength().takeIf { it > 0 } ?: asset.sizeBytes
                    var done = 0L
                    var lastReport = 0L
                    body.byteStream().use { input ->
                        target.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                val now = System.currentTimeMillis()
                                if (total > 0 && now - lastReport > 150) {
                                    lastReport = now
                                    _state.value = UpdateState.Downloading(info, asset, (done.toFloat() / total).coerceIn(0f, 1f))
                                }
                            }
                        }
                    }
                }
            }
            _state.value = UpdateState.WaitingVerification(info, asset)
            verify(info, asset, target)
        } catch (e: kotlinx.coroutines.CancellationException) {
            target.delete()
            _state.value = UpdateState.Available(info, asset)
            throw e
        } catch (e: Exception) {
            target.delete()
            _state.value = UpdateState.Failed(offline = e.isConnectivity(), duringDownload = true)
        }
    }

    private suspend fun verify(info: UpdateInfo, asset: UpdateAsset, file: File) {
        _state.value = UpdateState.Verifying(info, asset)
        val actual = withContext(Io.dispatcher) { runCatching { sha256Of(file) }.getOrNull() }
        if (actual != null && actual == asset.sha256) {
            _state.value = UpdateState.Verified(info, asset, file)
        } else {
            file.delete()
            _state.value = UpdateState.VerificationFailed(info, asset, actual)
        }
    }

    /** True when Android still needs the person to allow installs from Deeper. */
    fun needsInstallPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !appContext.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${appContext.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * The install intent, only for a package whose checksum was verified. The file is checked again right
     * before installing, so a file changed after verification is never handed to the installer.
     */
    suspend fun installIntent(): Intent? {
        val s = _state.value as? UpdateState.Verified ?: return null
        val again = withContext(Io.dispatcher) { runCatching { sha256Of(s.file) }.getOrNull() }
        if (again != s.asset.sha256) {
            s.file.delete()
            _state.value = UpdateState.VerificationFailed(s.info, s.asset, again)
            return null
        }
        val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.files", s.file)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun sha256Of(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun Exception.isConnectivity() =
        this is java.net.UnknownHostException || this is java.net.ConnectException || this is java.net.SocketTimeoutException

    companion object {
        const val MANIFEST_URL = "https://raw.githubusercontent.com/Deeper1deep/DeeperDownload-Updates/main/latest.json"
    }
}
