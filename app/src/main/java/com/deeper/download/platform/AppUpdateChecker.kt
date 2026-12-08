package com.deeper.download.platform

import android.content.Context
import com.deeper.download.core.ReleaseManifest
import com.deeper.download.core.isAllowedUpdateHost
import com.deeper.download.core.isAllowedUpdateUrl
import com.deeper.download.core.manifestIsVerifiable
import com.deeper.download.core.parseReleaseManifest
import com.deeper.download.core.verifyApkFile
import com.deeper.download.engine.Http
import com.deeper.download.engine.executeCancellable
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/** Where the update manifest lives: the release workflow of DeeperDownload-Updates publishes `latest.json`. */
const val UPDATE_MANIFEST_URL = "https://raw.githubusercontent.com/Deeper1deep/DeeperDownload-Updates/main/latest.json"

/** The only host the manifest itself may be fetched from (initial URL and final URL after redirects). */
const val UPDATE_MANIFEST_HOST = "raw.githubusercontent.com"

/** Short timeouts for update traffic: 10s to connect, 15s for a stalled read or write. */
const val UPDATE_CONNECT_TIMEOUT_SECONDS: Long = 10
const val UPDATE_READ_TIMEOUT_SECONDS: Long = 15

/**
 * A bare OkHttp client for update traffic only: no browser request
 * context and no WebView cookies, so no session data ever reaches the
 * update hosts. Distinct from the shared client in DeeperApp.
 */
fun newUpdateHttpClient(): OkHttpClient = Http.newClient().newBuilder()
    .connectTimeout(UPDATE_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    .readTimeout(UPDATE_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    .writeTimeout(UPDATE_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    .build()

/** The downloaded APK inside the app's internal cache, shareable with the installer via the `updates` FileProvider path. */
fun updateApkFile(context: Context): File = File(File(context.cacheDir, "updates"), "update.apk")

/** Deletes any previously downloaded update APK (stale or partial). Never throws. */
fun deleteUpdateApk(context: Context) {
    runCatching { updateApkFile(context).delete() }
}

/** The outcome of one APK download attempt. */
sealed interface ApkDownloadResult {
    /** The file was downloaded and verified against the manifest (size and SHA-256). */
    data class Downloaded(val file: File) : ApkDownloadResult

    /** The download failed (network, HTTP error, host rule, or size bound); any partial file was deleted. */
    data object Failed : ApkDownloadResult

    /** The download was cancelled by the user; any partial file was deleted. */
    data object Cancelled : ApkDownloadResult

    /** The file was downloaded but failed size/hash verification; it was deleted. */
    data object VerificationFailed : ApkDownloadResult
}

/**
 * Fetches the update manifest and downloads update APKs. Every failure
 * is a plain null/Failed result — never a crash, never an exception
 * escaping to the UI — because "no update information" is a normal
 * outcome (offline, timeout, bad JSON).
 */
class AppUpdateChecker(private val client: OkHttpClient) {

    private companion object {
        const val MAX_MANIFEST_BYTES = 256L * 1024
    }

    /**
     * Fetches and parses the manifest, or null when anything is wrong:
     * offline, timeout, HTTP error, a redirect away from the manifest
     * host, or a document without the required fields. No cookies are
     * sent: the client is the bare update client.
     */
    suspend fun fetchManifest(): ReleaseManifest? {
        val request = Request.Builder().url(UPDATE_MANIFEST_URL).get().build()
        return try {
            client.newCall(request).executeCancellable { response ->
                if (!response.isSuccessful) return@executeCancellable null
                val finalUrl = response.request.url
                if (finalUrl.scheme != "https" || finalUrl.host != UPDATE_MANIFEST_HOST) return@executeCancellable null
                // A manifest is a few hundred bytes; never read an unbounded answer into memory.
                parseReleaseManifest(response.peekBody(MAX_MANIFEST_BYTES).string())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Downloads [manifest]'s APK to [destFile] with progress reports of
     * (bytes received, expected total). Nothing is downloaded when the
     * manifest is unverifiable or its URL is not allow-listed. Redirects
     * are followed only within allow-listed hosts (checked on the final
     * URL); downloading stops the moment more bytes arrive than the
     * manifest promises. The file is verified (size and SHA-256) before
     * success is reported; any failure or cancellation deletes the
     * partial file. Resume is not supported: a fresh download after a
     * failure or cancel is always safe.
     */
    suspend fun downloadApk(
        manifest: ReleaseManifest,
        destFile: File,
        onProgress: (receivedBytes: Long, totalBytes: Long) -> Unit,
    ): ApkDownloadResult {
        if (!manifestIsVerifiable(manifest) || !isAllowedUpdateUrl(manifest.apkUrl)) return ApkDownloadResult.Failed
        val request = Request.Builder().url(manifest.apkUrl).get().build()
        val call = client.newCall(request)
        return try {
            call.executeCancellable { response ->
                downloadBody(response, manifest, destFile, onProgress) { call.isCanceled() }
            }
        } catch (e: CancellationException) {
            runCatching { destFile.delete() }
            ApkDownloadResult.Cancelled
        } catch (e: Exception) {
            runCatching { destFile.delete() }
            ApkDownloadResult.Failed
        }
    }

    /**
     * Streams one response body to [destFile] on the I/O thread the
     * caller already provides (see `executeCancellable`), so this is a
     * plain blocking function, not a suspend one. A cancelled call
     * closes the socket mid-read: that surfaces as an I/O failure
     * here, and [isCancelled] tells it apart from a real failure so
     * cancellation is reported as [ApkDownloadResult.Cancelled].
     */
    private fun downloadBody(
        response: okhttp3.Response,
        manifest: ReleaseManifest,
        destFile: File,
        onProgress: (Long, Long) -> Unit,
        isCancelled: () -> Boolean,
    ): ApkDownloadResult {
        if (!response.isSuccessful) return ApkDownloadResult.Failed
        val finalUrl = response.request.url
        if (finalUrl.scheme != "https" || !isAllowedUpdateHost(finalUrl.host)) return ApkDownloadResult.Failed
        val body = response.body ?: return ApkDownloadResult.Failed
        runCatching { destFile.parentFile?.mkdirs() }.getOrNull()
        var received = 0L
        var exceeded = false
        try {
            body.byteStream().use { input ->
                FileOutputStream(destFile).use { output ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        received += n
                        onProgress(received, manifest.sizeBytes)
                        if (received > manifest.sizeBytes) {
                            exceeded = true
                            break
                        }
                    }
                    output.flush()
                }
            }
        } catch (e: CancellationException) {
            runCatching { destFile.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { destFile.delete() }
            if (isCancelled()) throw CancellationException("cancelled")
            return ApkDownloadResult.Failed
        }
        if (exceeded) {
            runCatching { destFile.delete() }
            return ApkDownloadResult.Failed
        }
        if (!verifyApkFile(destFile, manifest)) {
            runCatching { destFile.delete() }
            return ApkDownloadResult.VerificationFailed
        }
        return ApkDownloadResult.Downloaded(destFile)
    }
}
