package com.deeper.download.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SitePermissionsTest {
    private val video = "android.webkit.resource.VIDEO_CAPTURE"
    private val audio = "android.webkit.resource.AUDIO_CAPTURE"

    @Test fun onlyCameraAndMicAreSupported() {
        val r = SitePermissionPolicy.supportedIn(arrayOf(audio, "android.webkit.resource.PROTECTED_MEDIA_ID", video, "android.webkit.resource.MIDI_SYSEX"))
        assertEquals(listOf(SiteResource.CAMERA, SiteResource.MICROPHONE), r)
        assertTrue(SitePermissionPolicy.supportedIn(arrayOf("android.webkit.resource.PROTECTED_MEDIA_ID")).isEmpty())
    }

    @Test fun nothingIsRememberedByDefault() {
        val s = SitePermissionStore(null)
        assertNull(SitePermissionPolicy.remembered(s, "a.com", listOf(SiteResource.CAMERA)))
    }

    @Test fun rememberedAllowNeedsEveryResource() {
        val s = SitePermissionStore(null)
        s.set("a.com", SiteResource.CAMERA, SiteDecision.ALLOW)
        assertEquals(SiteDecision.ALLOW, SitePermissionPolicy.remembered(s, "a.com", listOf(SiteResource.CAMERA)))
        assertNull(SitePermissionPolicy.remembered(s, "a.com", listOf(SiteResource.CAMERA, SiteResource.MICROPHONE)))
    }

    @Test fun oneDenyDeniesTheWholeRequest() {
        val s = SitePermissionStore(null)
        s.set("a.com", SiteResource.CAMERA, SiteDecision.ALLOW)
        s.set("a.com", SiteResource.MICROPHONE, SiteDecision.DENY)
        assertEquals(SiteDecision.DENY, SitePermissionPolicy.remembered(s, "a.com", listOf(SiteResource.CAMERA, SiteResource.MICROPHONE)))
    }

    @Test fun revokeAndClear() {
        val s = SitePermissionStore(null)
        s.set("a.com", SiteResource.CAMERA, SiteDecision.ALLOW)
        s.set("a.com", SiteResource.LOCATION, SiteDecision.DENY)
        s.set("b.com", SiteResource.MICROPHONE, SiteDecision.ALLOW)
        s.clear("a.com", SiteResource.CAMERA)
        assertNull(s.get("a.com", SiteResource.CAMERA))
        assertEquals(SiteDecision.DENY, s.get("a.com", SiteResource.LOCATION))
        s.clearSite("a.com")
        assertEquals(listOf("b.com"), s.sites().map { it.first })
        s.clearAll()
        assertTrue(s.sites().isEmpty())
    }

    @Test fun hostIsNormalisedAndJsonRoundTrips() {
        val s = SitePermissionStore(null)
        s.set("WWW.Example.com", SiteResource.CAMERA, SiteDecision.ALLOW)
        assertEquals(SiteDecision.ALLOW, s.get("example.com", SiteResource.CAMERA))
        val back = SitePermissionStore.parse(s.toJson())
        assertEquals(SiteDecision.ALLOW, back["example.com"]?.get(SiteResource.CAMERA))
        assertTrue(SitePermissionStore.parse("{broken").isEmpty())
    }

    @Test fun androidPermissionsAreNeverSkipped() {
        val none = { _: String -> false }
        assertEquals(listOf("android.permission.CAMERA"), SitePermissionPolicy.missingAndroidPermissions(listOf(SiteResource.CAMERA), none))
        assertTrue(SitePermissionPolicy.missingAndroidPermissions(listOf(SiteResource.CAMERA), { true }).isEmpty())
        assertTrue(SitePermissionPolicy.usableAfterPrompt(listOf(SiteResource.CAMERA, SiteResource.MICROPHONE), { it.endsWith("RECORD_AUDIO") }) == listOf(SiteResource.MICROPHONE))
        // Coarse location alone is enough for the WebView.
        assertEquals(listOf(SiteResource.LOCATION), SitePermissionPolicy.usableAfterPrompt(listOf(SiteResource.LOCATION), { it.endsWith("COARSE_LOCATION") }))
    }

    @Test fun fileChooserMimeTypes() {
        assertTrue(FileChooserSpec.mimeTypes(null).isEmpty())
        assertTrue(FileChooserSpec.mimeTypes(arrayOf("")).isEmpty())
        assertEquals(listOf("image/*", "application/pdf"), FileChooserSpec.mimeTypes(arrayOf("image/*, .pdf")))
        assertEquals(listOf("video/mp4"), FileChooserSpec.mimeTypes(arrayOf("VIDEO/MP4", ".unknownext")))
        assertEquals(emptyList<String>(), FileChooserSpec.mimeTypes(arrayOf(".unknownext")))
    }
}
