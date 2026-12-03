package com.deeper.download.core

/**
 * The first-run onboarding model: three short pages, shown once.
 * Pure logic — the screen renders [OnboardingPage]s and asks here what
 * to do; the flag itself lives in the settings store.
 */
enum class OnboardingPage { ABOUT, PERMISSIONS, PRIVACY }

val ONBOARDING_PAGES: List<OnboardingPage> = OnboardingPage.entries

/** The intro is shown only until the stored flag says it was completed or skipped. */
fun shouldShowOnboarding(onboardingDone: Boolean): Boolean = !onboardingDone

fun isLastOnboardingPage(index: Int): Boolean = index >= ONBOARDING_PAGES.lastIndex

/** The page after [index], or null when [index] is the last page (the flow ends). */
fun nextOnboardingPage(index: Int): Int? =
    if (isLastOnboardingPage(index)) null else index + 1

/** Clamps a restored page index into range (the page count may shrink between versions). */
fun clampOnboardingPage(index: Int): Int = index.coerceIn(0, ONBOARDING_PAGES.lastIndex)
