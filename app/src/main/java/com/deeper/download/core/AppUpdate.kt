package com.deeper.download.core

import java.io.File
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest

/**
 * One release entry of the update manifest (see
 * docs/YTDLP_AND_UPDATE_WIRING.md for where the manifest lives and its
 * exact format).
 */
data class ReleaseManifest(
    val versionName: String,
    val versionCode: Int,
    val apkUrl: String,
    /** Lowercase hex SHA-256 of the APK file. */
    val sha256: String,
    val sizeBytes: Long,
    val notes: String = "",
    /** Installs older than this must update (the update is forced). */
    val minVersionCode: Int = 0,
    /** ISO-8601 date string, kept as text. */
    val publishedAt: String = "",
    /**
     * SHA-256 of the release signing certificate, as published by release
     * CI (see docs/YTDLP_AND_UPDATE_WIRING.md). Parsed for display and
     * record-keeping only: installation is never gated on it, because
     * Android's installer already enforces same-signer updates and a
     * debug build is signed with a different (debug) certificate.
     */
    val signingCertSha256: String = "",
)

/** Parses one release manifest document; null when a required field is missing or of the wrong type. */
fun parseReleaseManifest(text: String): ReleaseManifest? {
    val root = MiniJson.parseObject(text) ?: return null
    val name = root.jstr("versionName") ?: return null
    val code = root.jlong("versionCode") ?: return null
    val url = root.jstr("apkUrl") ?: return null
    val sha = root.jstr("sha256") ?: return null
    val size = root.jlong("sizeBytes") ?: return null
    return ReleaseManifest(
        versionName = name,
        versionCode = code.toInt(),
        apkUrl = url,
        sha256 = sha.trim().lowercase(),
        sizeBytes = size,
        notes = root.jstr("notes") ?: "",
        minVersionCode = root.jlong("minVersionCode")?.toInt() ?: 0,
        publishedAt = root.jstr("publishedAt") ?: "",
        signingCertSha256 = root.jstr("signingCertSha256")?.trim()?.lowercase() ?: "",
    )
}

/** What the update check concludes for one installed version. */
enum class UpdateDecision { UPDATE_AVAILABLE, UP_TO_DATE, FORCED }

/**
 * Compares the installed version code with the manifest: nothing newer
 * means UP_TO_DATE; a newer release while the install is below the
 * manifest's minimum means FORCED; any other newer release is a normal
 * UPDATE_AVAILABLE.
 */
fun decideUpdate(installedVersionCode: Int, manifest: ReleaseManifest): UpdateDecision = when {
    manifest.versionCode <= installedVersionCode -> UpdateDecision.UP_TO_DATE
    installedVersionCode < manifest.minVersionCode -> UpdateDecision.FORCED
    else -> UpdateDecision.UPDATE_AVAILABLE
}

/** Streams [input] through SHA-256 and returns the lowercase hex digest. The stream is not closed. */
fun sha256Hex(input: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        if (n > 0) digest.update(buffer, 0, n)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/**
 * Verifies a downloaded file against the manifest's expected SHA-256:
 * the file is streamed (never loaded whole), and the digests are
 * compared in constant time. A truncated or altered file simply fails.
 */
fun verifySha256(input: InputStream, expectedHex: String): Boolean {
    val expected = expectedHex.trim().lowercase()
    if (expected.length != 64 || expected.any { it !in '0'..'9' && it !in 'a'..'f' }) return false
    val actual = sha256Hex(input)
    return MessageDigest.isEqual(actual.toByteArray(Charsets.US_ASCII), expected.toByteArray(Charsets.US_ASCII))
}

/** Normalizes a certificate fingerprint for comparison: no colons or spaces, uppercase hex. */
fun normalizeFingerprint(fingerprint: String): String =
    fingerprint.replace(":", "").replace(" ", "").trim().uppercase()

/**
 * Checks an APK's signing-certificate SHA-256 fingerprint against the
 * installed app's: both are normalized (formatting, case and colons do
 * not matter) and must be full 64-hex-digit fingerprints that match
 * exactly. Anything malformed does not match.
 */
fun certFingerprintsMatch(installedFingerprint: String, apkFingerprint: String): Boolean {
    val a = normalizeFingerprint(installedFingerprint)
    val b = normalizeFingerprint(apkFingerprint)
    if (a.length != 64 || b.length != 64) return false
    if (a.any { it !in '0'..'9' && it !in 'A'..'F' } || b.any { it !in '0'..'9' && it !in 'A'..'F' }) return false
    return MessageDigest.isEqual(a.toByteArray(Charsets.US_ASCII), b.toByteArray(Charsets.US_ASCII))
}

/** How often the automatic (app-start) update check may run: once per 12 hours. Manual checks bypass it. */
const val UPDATE_CHECK_INTERVAL_MILLIS: Long = 12L * 60 * 60 * 1000

/**
 * Whether an automatic check is due. No previous check means due; a
 * check exactly [intervalMillis] ago is due (the boundary belongs to
 * "due"); a clock that moved backwards also means due, since the stored
 * time can no longer be trusted. A non-positive interval means always due.
 */
fun shouldCheckUpdate(lastCheckMillis: Long?, nowMillis: Long, intervalMillis: Long = UPDATE_CHECK_INTERVAL_MILLIS): Boolean {
    if (intervalMillis <= 0L) return true
    if (lastCheckMillis == null) return true
    if (nowMillis < lastCheckMillis) return true
    return nowMillis - lastCheckMillis >= intervalMillis
}

/** The only hosts an update APK may be downloaded from. Exact matches only: subdomains do not count. */
val UPDATE_APK_HOSTS: Set<String> = setOf(
    "github.com",
    "objects.githubusercontent.com",
    "release-assets.githubusercontent.com",
)

/** Whether [host] is one of [UPDATE_APK_HOSTS] (case-insensitive, exact match). */
fun isAllowedUpdateHost(host: String?): Boolean {
    if (host.isNullOrBlank()) return false
    return host.trim().lowercase() in UPDATE_APK_HOSTS
}

/**
 * Whether [url] may be used to download an update APK: HTTPS only, on
 * one of [UPDATE_APK_HOSTS]. Plain HTTP, any other host, and malformed
 * URLs are all rejected. The same rule is applied to the final URL
 * after redirects by the downloader.
 */
fun isAllowedUpdateUrl(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    if (uri.scheme?.lowercase() != "https") return false
    return isAllowedUpdateHost(uri.host)
}

/**
 * Whether a manifest carries enough to verify a download: a positive
 * expected size and a full 64-hex-digit SHA-256. Parsing stays
 * tolerant (a short or empty hash still parses); this is the gate
 * that runs before any download or install is attempted.
 */
fun manifestIsVerifiable(manifest: ReleaseManifest): Boolean {
    if (manifest.sizeBytes <= 0L) return false
    val sha = manifest.sha256.trim().lowercase()
    return sha.length == 64 && sha.all { it in '0'..'9' || it in 'a'..'f' }
}

/**
 * Verifies a downloaded APK file against the manifest: the on-disk
 * size must equal [ReleaseManifest.sizeBytes] exactly, and the whole
 * file's SHA-256 must match [ReleaseManifest.sha256]. Anything else —
 * including an unverifiable manifest — fails. The file is streamed,
 * never loaded whole.
 */
fun verifyApkFile(file: File, manifest: ReleaseManifest): Boolean {
    if (!manifestIsVerifiable(manifest)) return false
    if (!file.isFile || file.length() != manifest.sizeBytes) return false
    return runCatching { file.inputStream().use { verifySha256(it, manifest.sha256) } }.getOrDefault(false)
}
