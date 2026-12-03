package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingPermissionTest {

    @Test
    fun onboardingPagesAndFlag() {
        assertEquals(3, ONBOARDING_PAGES.size)
        assertEquals(
            listOf(OnboardingPage.ABOUT, OnboardingPage.PERMISSIONS, OnboardingPage.PRIVACY),
            ONBOARDING_PAGES,
        )
        assertTrue(shouldShowOnboarding(onboardingDone = false))
        assertFalse(shouldShowOnboarding(onboardingDone = true))
        assertFalse(isLastOnboardingPage(0))
        assertTrue(isLastOnboardingPage(2))
        assertEquals(1, nextOnboardingPage(0))
        assertEquals(2, nextOnboardingPage(1))
        assertNull(nextOnboardingPage(2))
        assertEquals(0, clampOnboardingPage(-3))
        assertEquals(2, clampOnboardingPage(99))
    }

    @Test
    fun notificationDecisionMatrix() {
        // Old Android: no runtime permission exists.
        assertEquals(
            NotificationPermissionAction.NOT_NEEDED,
            notificationPermissionAction(sdkInt = 32, granted = false, askedBefore = false, canAskAgain = false),
        )
        // Already granted.
        assertEquals(
            NotificationPermissionAction.NOT_NEEDED,
            notificationPermissionAction(sdkInt = 34, granted = true, askedBefore = true, canAskAgain = false),
        )
        // First time: explain, then ask.
        assertEquals(
            NotificationPermissionAction.ASK_WITH_EXPLANATION,
            notificationPermissionAction(sdkInt = 33, granted = false, askedBefore = false, canAskAgain = false),
        )
        // Denied once, system still allows asking: banner that can ask again.
        assertEquals(
            NotificationPermissionAction.SHOW_DENIED_BANNER,
            notificationPermissionAction(sdkInt = 34, granted = false, askedBefore = true, canAskAgain = true),
        )
        // Denied for good: only settings can help.
        assertEquals(
            NotificationPermissionAction.SHOW_SETTINGS_BANNER,
            notificationPermissionAction(sdkInt = 34, granted = false, askedBefore = true, canAskAgain = false),
        )
    }
}
