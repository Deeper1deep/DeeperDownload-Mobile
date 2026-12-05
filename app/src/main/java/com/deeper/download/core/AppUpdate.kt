package com.deeper.download.core

import java.io.InputStream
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
