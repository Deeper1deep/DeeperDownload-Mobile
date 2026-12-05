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
    }

    @Test
    fun manifestRejectsMissingFields() {
        assertNull(parseReleaseManifest("""{"versionName":"1.0","versionCode":1}"""))
        assertNull(parseReleaseManifest("not json"))
        assertNull(parseReleaseManifest("""{"versionName":"1.0","versionCode":"24","apkUrl":"u","sha256":"s","sizeBytes":1}"""))
    }

    @Test
    fun decisions() {
        val m = parseReleaseManifest(manifestJson)!!
        assertEquals(UpdateDecision.UPDATE_AVAILABLE, decideUpdate(23, m))
        assertEquals(UpdateDecision.UP_TO_DATE, decideUpdate(24, m))
        assertEquals(UpdateDecision.UP_TO_DATE, decideUpdate(25, m))
        assertEquals(UpdateDecision.FORCED, decideUpdate(19, m)) // below the minimum of 20
        assertEquals(UpdateDecision.UPDATE_AVAILABLE, decideUpdate(20, m))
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
