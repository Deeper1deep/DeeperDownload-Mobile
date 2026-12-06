package com.deeper.download.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The design tokens for the Deeper Premium UI: spacing, radii, icon sizes,
 * hairlines, tints and motion. Dimensions and opacities only — colours always
 * come from [Deeper.colors], never from literals here, so accents and the
 * light/dark palettes keep working. New UI should read these instead of
 * inventing its own dp values; [MinTouch] lives in Kit.kt and is reused, not
 * redefined here.
 */
object DeeperTokens {
    /** The smallest gap: icon-to-label spacing inside a chip or row. */
    val Space2: Dp = 2.dp

    /** Tight gap: between a value and its caption. */
    val Space4: Dp = 4.dp

    /** Compact gap: inside a progress row or a chip label. */
    val Space6: Dp = 6.dp

    /** Default gap between small elements in a row or column. */
    val Space8: Dp = 8.dp

    /** Gap between related controls, and banner/card inner padding. */
    val Space12: Dp = 12.dp

    /** The page padding and the standard gap between stacked sections. */
    val Space16: Dp = 16.dp

    /** Gap between distinct card groups on a screen. */
    val Space20: Dp = 20.dp

    /** Sheet and dialog horizontal padding. */
    val Space24: Dp = 24.dp

    /** Large vertical gap: between a hero element and what follows it. */
    val Space32: Dp = 32.dp

    /** The largest gap: empty-state and onboarding breathing room. */
    val Space40: Dp = 40.dp

    /** Small radius: badges and the smallest chips. Maps between MaterialTheme.shapes.extraSmall (6dp) and small (10dp). */
    val RadiusSmall: Dp = 8.dp

    /** Medium radius: text fields and banners. Between MaterialTheme.shapes.small (10dp) and medium (14dp). */
    val RadiusMedium: Dp = 12.dp

    /** Large radius: cards and panels. Equal to MaterialTheme.shapes.large (18dp), which Panel already uses. */
    val RadiusLarge: Dp = 18.dp

    /** Extra-large radius: sheets and hero surfaces. Equal to MaterialTheme.shapes.extraLarge (24dp). */
    val RadiusXLarge: Dp = 24.dp

    /** Fully round: pills, chips and circular badges. A Shape so it can be passed wherever a shape is expected. */
    val RadiusFull: Shape = CircleShape

    /** Small icon: inside chips and inline with small text. */
    val IconSmall: Dp = 16.dp

    /** Medium icon: banners, rows and trailing controls. */
    val IconMedium: Dp = 20.dp

    /** Large icon: leading row icons and toolbar actions. */
    val IconLarge: Dp = 24.dp

    /** Extra-large icon: empty states and the onboarding hero. */
    val IconXLarge: Dp = 32.dp

    /** The one hairline width: card borders and dividers. Never thicker for decoration. */
    val Hairline: Dp = 1.dp

    /** Soft tint: banner backgrounds and the faintest state fills. */
    const val TintSoft: Float = 0.08f

    /** Medium tint: status-chip fills and pressed-state overlays. */
    const val TintMedium: Float = 0.14f

    /** Strong tint: banner borders and the most visible state fills. */
    const val TintStrong: Float = 0.20f

    /** Scrim opacity: the dimming behind sheets and dialogs. */
    const val Scrim: Float = 0.56f

    /** A quick state change: chip selection and colour shifts. */
    val Fast = tween<Float>(durationMillis = 150, easing = FastOutSlowInEasing)

    /** The default transition: sheet content and visibility changes. */
    val Medium = tween<Float>(durationMillis = 250, easing = FastOutSlowInEasing)

    /** A slow, deliberate transition: hero and onboarding motion. */
    val Slow = tween<Float>(durationMillis = 350, easing = FastOutSlowInEasing)

    /** The standard spring: small interactive movement that settles almost without overshoot. */
    val StandardSpring = spring<Float>(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)

    /** A gentle spring: larger elements easing into place with no bounce. */
    val GentleSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow)

    /** Progress animation: download bars ease to the new value instead of jumping. */
    val ProgressTween = tween<Float>(durationMillis = 250, easing = FastOutSlowInEasing)
}

/**
 * Elevation is deliberately flat: cards are separated by colour and a hairline
 * border (see Panel), never by shadows. Both values are 0.dp on purpose, so a
 * later change to add depth has exactly one place to make it.
 */
object DeeperElevation {
    /** Card elevation: none — hairline borders do the separation. */
    val Card: Dp = 0.dp

    /** Sheet elevation: none — the scrim and the sheet's own surface separate it. */
    val Sheet: Dp = 0.dp
}
