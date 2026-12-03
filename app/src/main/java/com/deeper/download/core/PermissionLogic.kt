package com.deeper.download.core

/** What the UI should do about the notification permission right now. */
enum class NotificationPermissionAction {
    /** Nothing to do: old Android, or the permission is already granted. */
    NOT_NEEDED,

    /** Never asked: show the short explanation, then the system prompt. */
    ASK_WITH_EXPLANATION,

    /** Asked and denied, but the system will still show the prompt again. */
    SHOW_DENIED_BANNER,

    /** Asked and permanently denied: only the system settings can change it now. */
    SHOW_SETTINGS_BANNER,
}

/** The first runtime notification permission exists on Android 13 (API 33). */
const val NOTIFICATION_PERMISSION_MIN_SDK = 33

/**
 * Decides the notification-permission step from facts the UI can know:
 *
 * - [sdkInt] below 33, or [granted] → [NotificationPermissionAction.NOT_NEEDED]
 * - never [askedBefore] → [NotificationPermissionAction.ASK_WITH_EXPLANATION]
 * - asked, denied, and the system still offers a rationale
 *   ([canAskAgain], Android's shouldShowRequestPermissionRationale)
 *   → [NotificationPermissionAction.SHOW_DENIED_BANNER] (the banner's
 *   button asks again)
 * - asked, denied, no rationale → permanently denied
 *   → [NotificationPermissionAction.SHOW_SETTINGS_BANNER] (the banner's
 *   button opens the app settings)
 */
fun notificationPermissionAction(
    sdkInt: Int,
    granted: Boolean,
    askedBefore: Boolean,
    canAskAgain: Boolean,
): NotificationPermissionAction = when {
    sdkInt < NOTIFICATION_PERMISSION_MIN_SDK -> NotificationPermissionAction.NOT_NEEDED
    granted -> NotificationPermissionAction.NOT_NEEDED
    !askedBefore -> NotificationPermissionAction.ASK_WITH_EXPLANATION
    canAskAgain -> NotificationPermissionAction.SHOW_DENIED_BANNER
    else -> NotificationPermissionAction.SHOW_SETTINGS_BANNER
}
