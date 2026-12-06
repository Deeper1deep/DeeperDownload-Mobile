package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class AppUpdateTest {

    private val manifestJson = """
        {
          "versionName": "2.4.0",
          "versionCode": 24,
          "apkUrl": "https://github.com/example/DeeperDownload-Mobile-Updates/releases/download/v2.4.0/app-release.apk",
          "sha256": "BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD",
          "sizeBytes": 8388608,
          "notes": "Bug fixes and the new blocker manager.",
          "minVersionCode": 20,
          "publishedAt": "2026-12-01"
        }
    """.trimIndent()

    @Test
    fun manifestParses() {
        val m = parseReleaseManifest(manifestJson)!!
        assertEquals("2.4.0", m.versionName)
        assertEquals(24, m.versionCode)
        assertEquals(8_388_608L, m.sizeBytes)
        assertEquals(20, m.minVersionCode)
        assertEquals("2026-12-01", m.publishedAt)
        // The hash is normalized to lowercase.
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", m.sha256)

        val minimal = parseReleaseManifest(
            """{"versionName":"1.0","versionCode":1,"apkUrl":"https://x/a.apk","sha256":"ab","sizeBytes":10}""",
        )!!
        assertEquals("", minimal.notes)
        assertEquals(0, minimal.minVersionCode)
        // The signing-certificate fingerprint is optional and defaults to empty.
        assertEquals("", minimal.signingCertSha256)
    }

    @Test
    fun manifestParsesSigningCertSha256() {
        val withCert = parseReleaseManifest(
            """{"versionName":"1.0","versionCode":1,"apkUrl":"https://x/a.apk","sha256":"ab","sizeBytes":10,"signingCertSha256":"BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD"}""",
        )!!
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            withCert.signingCertSha256,
        )
    }

    @Test
    fun manifestRejectsMissingFields() {
        assertNull(parseReleaseManifest("""{"versionName":"1.0","versionCode":1}"""))
        assertNull(parseReleaseManifest("not json"))
        assertNull(parseReleaseManifest("""{"versionName":"1.0","versionCode":"24","apkUrl":"u","sha256":"s","sizeBytes":1}"""))
        // Every required field is required: each absence rejects the document.
        assertNull(parseReleaseManifest("""{"versionCode":1,"apkUrl":"u","sha256":"s","sizeBytes":1}"""))
        assertNull(parseReleaseManifest("""{"versionName":"1.0","apkUrl":"u","sha256":"s","sizeBytes":1}"""))
        assertNull(parseReleaseManifest("""{"versionName":"1.0","versionCode":1,"sha256":"s","sizeBytes":1}"""))
        assertNull(parseReleaseManifest("""{"versionName":"1.0","versionCode":1,"apkUrl":"u","sizeBytes":1}"""))
        assertNull(parseReleaseManifest("""{"versionName":"1.0","versionCode":1,"apkUrl":"u","sha256":"s"}"""))
        // An array or an empty document is not a manifest.
        assertNull(parseReleaseManifest("[]"))
        assertNull(parseReleaseManifest(""))
        // Unknown keys are ignored.
        assertEquals(
            1,
            parseReleaseManifest(
                """{"versionName":"1.0","versionCode":1,"apkUrl":"u","sha256":"s","sizeBytes":1,"futureField":true}""",
            )!!.versionCode,
        )
    }

    @Test
    fun decisions() {
        val m = parseReleaseManifest(manifestJson)!!
        assertEquals(UpdateDecision.UPDATE_AVAILABLE, decideUpdate(23, m))
        assertEquals(UpdateDecision.UP_TO_DATE, decideUpdate(24, m))
        assertEquals(UpdateDecision.UP_TO_DATE, decideUpdate(25, m))
        assertEquals(UpdateDecision.FORCED, decideUpdate(19, m)) // below the minimum of 20
        assertEquals(UpdateDecision.UPDATE_AVAILABLE, decideUpdate(20, m))
        // One below the minimum is forced; at the minimum it is a normal update.
        assertEquals(UpdateDecision.FORCED, decideUpdate(19, m))
        // Nothing newer wins over the minimum: an install at the manifest
        // version is up to date even when the minimum is above it.
        val older = m.copy(versionCode = 18, minVersionCode = 20)
        assertEquals(UpdateDecision.UP_TO_DATE, decideUpdate(18, older))
        assertEquals(UpdateDecision.UP_TO_DATE, decideUpdate(19, older))
    }

    @Test
    fun hostAllowList() {
        assertTrue(isAllowedUpdateUrl("https://github.com/Deeper1deep/DeeperDownload-Updates/releases/download/v1/a.apk"))
        assertTrue(isAllowedUpdateUrl("https://objects.githubusercontent.com/x/a.apk"))
        assertTrue(isAllowedUpdateUrl("https://release-assets.githubusercontent.com/x/a.apk"))
        // Uppercase scheme and host are still the same hosts.
        assertTrue(isAllowedUpdateUrl("HTTPS://GITHUB.COM/x/a.apk"))
        // Plain HTTP is rejected outright, even on an allowed host.
        assertFalse(isAllowedUpdateUrl("http://github.com/x/a.apk"))
        // Other hosts are rejected, including lookalikes and subdomains.
        assertFalse(isAllowedUpdateUrl("https://example.com/x/a.apk"))
        assertFalse(isAllowedUpdateUrl("https://github.com.evil.example/x/a.apk"))
        assertFalse(isAllowedUpdateUrl("https://evil.github.com/x/a.apk"))
        assertFalse(isAllowedUpdateUrl("https://sub.objects.githubusercontent.com/x/a.apk"))
        // Malformed URLs and missing hosts are rejected.
        assertFalse(isAllowedUpdateUrl("not a url"))
        assertFalse(isAllowedUpdateUrl(""))
        assertFalse(isAllowedUpdateUrl("https:///x/a.apk"))
        assertFalse(isAllowedUpdateUrl("ftp://github.com/x/a.apk"))
        // The host rule itself: exact, case-insensitive, blank is not allowed.
        assertTrue(isAllowedUpdateHost("github.com"))
        assertTrue(isAllowedUpdateHost("GitHub.COM"))
        assertFalse(isAllowedUpdateHost("evil.github.com"))
        assertFalse(isAllowedUpdateHost(null))
        assertFalse(isAllowedUpdateHost(""))
    }

    @Test
    fun manifestVerifiabilityGate() {
        val abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        val good = ReleaseManifest("1.0", 1, "https://github.com/x/a.apk", abc, 3)
        assertTrue(manifestIsVerifiable(good))
        // Uppercase hashes count as verifiable (they normalize to lowercase).
        assertTrue(manifestIsVerifiable(good.copy(sha256 = abc.uppercase())))
        assertFalse(manifestIsVerifiable(good.copy(sha256 = "")))
        assertFalse(manifestIsVerifiable(good.copy(sha256 = "ab")))
        assertFalse(manifestIsVerifiable(good.copy(sha256 = "z".repeat(64))))
        assertFalse(manifestIsVerifiable(good.copy(sizeBytes = 0)))
        assertFalse(manifestIsVerifiable(good.copy(sizeBytes = -1)))
    }

    @Test
    fun apkFileVerification() {
        val abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        val manifest = ReleaseManifest("1.0", 1, "https://github.com/x/a.apk", abc, 3)
        val file = java.io.File.createTempFile("update-test-", ".apk")
        try {
            file.writeBytes("abc".toByteArray())
            assertTrue(verifyApkFile(file, manifest))
            // Size mismatch: the bytes are right but the manifest expects more.
            assertFalse(verifyApkFile(file, manifest.copy(sizeBytes = 4)))
            assertFalse(verifyApkFile(file, manifest.copy(sizeBytes = 2)))
            // Hash mismatch: the size is right but the content is not.
            assertFalse(verifyApkFile(file, manifest.copy(sha256 = "0".repeat(64))))
            // A different file with the same size also fails the hash check.
            file.writeBytes("abd".toByteArray())
            assertFalse(verifyApkFile(file, manifest))
            // An unverifiable manifest never verifies a file.
            file.writeBytes("abc".toByteArray())
            assertFalse(verifyApkFile(file, manifest.copy(sha256 = "ab")))
            // A missing file never verifies.
            assertFalse(verifyApkFile(java.io.File(file.parentFile, "definitely-not-here-1.apk"), manifest))
        } finally {
            file.delete()
        }
    }

    @Test
    fun updateCheckThrottle() {
        val interval = UPDATE_CHECK_INTERVAL_MILLIS
        assertEquals(12L * 60 * 60 * 1000, interval)
        // Never checked: due.
        assertTrue(shouldCheckUpdate(null, 1_000L))
        // A recent check is skipped.
        assertFalse(shouldCheckUpdate(1_000L, 1_000L + interval - 1))
        assertFalse(shouldCheckUpdate(1_000L, 1_000L))
        // Exactly one interval later is due: the boundary belongs to "due".
        assertTrue(shouldCheckUpdate(1_000L, 1_000L + interval))
        // Older than the interval is due.
        assertTrue(shouldCheckUpdate(1_000L, 1_000L + interval + 1))
        // A clock that moved backwards means due.
        assertTrue(shouldCheckUpdate(2_000L, 1_000L))
        // A custom interval is honoured.
        assertFalse(shouldCheckUpdate(0L, 500L, 1_000L))
        assertTrue(shouldCheckUpdate(0L, 1_000L, 1_000L))
    }

    @Test
    fun sha256Verification() {
        val abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad" // SHA-256 of "abc"
        assertEquals(abc, sha256Hex(ByteArrayInputStream("abc".toByteArray())))
        assertTrue(verifySha256(ByteArrayInputStream("abc".toByteArray()), abc))
        assertTrue(verifySha256(ByteArrayInputStream("abc".toByteArray()), abc.uppercase()))
        // A wrong hash fails.
        assertFalse(verifySha256(ByteArrayInputStream("abc".toByteArray()), "0".repeat(64)))
        // A truncated file fails against the full file's hash.
        assertFalse(verifySha256(ByteArrayInputStream("ab".toByteArray()), abc))
        // A malformed expectation never passes.
        assertFalse(verifySha256(ByteArrayInputStream("abc".toByteArray()), "xyz"))
    }

    @Test
    fun certificateFingerprints() {
        val plain = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        val androidStyle = "BA:78:16:BF:8F:01:CF:EA:41:41:40:DE:5D:AE:22:23:B0:03:61:A3:96:17:7A:9C:B4:10:FF:61:F2:00:15:AD"
        assertTrue(certFingerprintsMatch(plain, androidStyle))
        assertTrue(certFingerprintsMatch(androidStyle, plain.uppercase()))
        assertFalse(certFingerprintsMatch(plain, "0".repeat(64)))
        assertFalse(certFingerprintsMatch(plain, "BA78")) // too short
        assertFalse(certFingerprintsMatch("", ""))
    }
}
