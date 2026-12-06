package com.deeper.download.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialLinksTest {
    @Test fun shareLinkIsFacebook() {
        assertTrue(SocialLinks.isFacebookUrl("https://www.facebook.com/share/v/19i3vb6FF6/"))
    }

    @Test fun mobileAndShortHostsAreFacebook() {
        assertTrue(SocialLinks.isFacebookUrl("https://m.facebook.com/watch/?v=1"))
        assertTrue(SocialLinks.isFacebookUrl("https://fb.watch/abc123/"))
        assertTrue(SocialLinks.isFacebookUrl("http://facebook.com/reel/1"))
        assertTrue(SocialLinks.isFacebookUrl("  https://web.facebook.com/x  "))
    }

    @Test fun lookAlikeHostsAreNotFacebook() {
        assertFalse(SocialLinks.isFacebookUrl("https://notfacebook.com/x"))
        assertFalse(SocialLinks.isFacebookUrl("https://facebook.com.evil.example/x"))
        assertFalse(SocialLinks.isFacebookUrl("https://example.com/?u=facebook.com"))
    }

    @Test fun otherSchemesAndGarbageAreNotFacebook() {
        assertFalse(SocialLinks.isFacebookUrl("ftp://facebook.com/x"))
        assertFalse(SocialLinks.isFacebookUrl("not a url"))
        assertFalse(SocialLinks.isFacebookUrl(""))
    }
}
