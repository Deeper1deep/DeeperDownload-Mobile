package com.deeper.download.core

import com.deeper.download.update.UpdateCore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCoreTest {
    private val sha = "a".repeat(64)
    private val sha2 = "b".repeat(64)

    @Test fun parsesTheManifestTheReleaseWorkflowWrites() {
        val info = UpdateCore.parse(
            """{"versionName":"0.3.0","versionCode":3,"apkUrl":"https://github.com/x/y/releases/download/v0.3.0/a.apk","sha256":"${sha.uppercase()}","sizeBytes":123,"signingCertSha256":"$sha2"}""",
        )!!
        assertEquals("0.3.0", info.versionName)
        assertEquals(3L, info.versionCode)
        assertEquals(1, info.assets.size)
        assertNull(info.assets[0].abi)
        assertEquals(sha, info.assets[0].sha256)
        assertEquals(sha2, info.signingCertSha256)
        assertNull(info.notes)
    }

    @Test fun rejectsInsecureOrUnverifiableAssets() {
        val http = UpdateCore.parse("""{"versionName":"1","versionCode":1,"apkUrl":"http://x/a.apk","sha256":"$sha"}""")!!
        assertTrue(http.assets.isEmpty())
        val noSha = UpdateCore.parse("""{"versionName":"1","versionCode":1,"apkUrl":"https://x/a.apk","sha256":"abc"}""")!!
        assertTrue(noSha.assets.isEmpty())
        assertNull(UpdateCore.parse("not json"))
        assertNull(UpdateCore.parse("""{"versionCode":1}"""))
    }

    @Test fun picksAssetByDeviceAbiThenUniversal() {
        val info = UpdateCore.parse(
            """{"versionName":"2","versionCode":2,"releaseNotes":"Fixes",
               "assets":[{"abi":"armeabi-v7a","apkUrl":"https://x/32.apk","sha256":"$sha"},{"abi":"arm64-v8a","apkUrl":"https://x/64.apk","sha256":"$sha2"}]}""",
        )!!
        assertEquals("Fixes", info.notes)
        assertEquals("https://x/64.apk", UpdateCore.pickAsset(info, listOf("arm64-v8a", "armeabi-v7a"))!!.url)
        assertEquals("https://x/32.apk", UpdateCore.pickAsset(info, listOf("armeabi-v7a"))!!.url)
        assertNull(UpdateCore.pickAsset(info, listOf("x86_64")))
        val universal = UpdateCore.parse("""{"versionName":"2","versionCode":2,"apkUrl":"https://x/u.apk","sha256":"$sha"}""")!!
        assertNotNull(UpdateCore.pickAsset(universal, listOf("x86_64")))
    }

    @Test fun versionAndArchitectureHelpers() {
        val info = UpdateCore.parse("""{"versionName":"2","versionCode":5,"apkUrl":"https://x/u.apk","sha256":"$sha"}""")!!
        assertTrue(UpdateCore.isNewer(info, 4))
        assertFalse(UpdateCore.isNewer(info, 5))
        assertEquals("ARM64", UpdateCore.archLabel(listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals("ARM32", UpdateCore.archLabel(listOf("armeabi-v7a")))
        assertNull(UpdateCore.archLabel(listOf("x86_64")))
        assertNull(UpdateCore.normalizeSha256("zz"))
    }
}
