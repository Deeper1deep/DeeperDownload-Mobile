package com.deeper.download.core

/** Machine code stored on a download while a user setting holds it back. */
const val HOLD_REASON_WIFI_ONLY = "wifi_only"

/**
 * True when the Wi-Fi-only rule holds downloads back: the rule is on and the
 * current network is not unmetered Wi-Fi (cellular, metered Wi-Fi, or no
 * network at all). The engine combines this with the plain offline state:
 * offline downloads wait either way, the hold reason only explains the
 * extra, setting-driven wait while a network exists.
 */
fun wifiHoldApplies(wifiOnly: Boolean, onWifi: Boolean, metered: Boolean): Boolean =
    wifiOnly && !(onWifi && !metered)

/** Whether network transfers may run, and if not, why. */
enum class NetworkGate { OPEN, OFFLINE, WIFI_ONLY }

/** The one rule every download engine (files, streams and torrents) uses. */
fun networkGate(online: Boolean, onWifi: Boolean, metered: Boolean, wifiOnly: Boolean): NetworkGate = when {
    wifiHoldApplies(wifiOnly, onWifi, metered) -> NetworkGate.WIFI_ONLY
    !online -> NetworkGate.OFFLINE
    else -> NetworkGate.OPEN
}

/** Machine code: the chosen save folder's write permission is gone. */
const val SAVE_FOLDER_REASON_PERMISSION = "folder_permission_lost"

/** Machine code: the chosen save folder no longer exists. */
const val SAVE_FOLDER_REASON_MISSING = "folder_missing"

/** Machine code: writing into the chosen save folder failed after the checks passed. */
const val SAVE_FOLDER_REASON_FAILED = "folder_write_failed"

/** Where a new download's file goes, decided before any Android call is made. */
sealed interface SaveFolderPlan {
    /** No folder chosen: the app's long-standing default location. */
    data object DefaultFolder : SaveFolderPlan

    /** The chosen folder is usable: write there. */
    data class ChosenFolder(val uri: String) : SaveFolderPlan

    /** The chosen folder cannot be used: fall back to the app folder and record [reason]. */
    data class FallbackToAppFolder(val reason: String) : SaveFolderPlan
}

/**
 * Decides the save target from the stored folder choice and its health.
 * An unset (blank) choice is the default location, never a failure. The
 * health flags are ignored for a blank choice, so callers may pass cheap
 * defaults when nothing is stored.
 */
fun saveFolderPlan(storedUri: String, hasWritePermission: Boolean, folderExists: Boolean): SaveFolderPlan = when {
    storedUri.isBlank() -> SaveFolderPlan.DefaultFolder
    !hasWritePermission -> SaveFolderPlan.FallbackToAppFolder(SAVE_FOLDER_REASON_PERMISSION)
    !folderExists -> SaveFolderPlan.FallbackToAppFolder(SAVE_FOLDER_REASON_MISSING)
    else -> SaveFolderPlan.ChosenFolder(storedUri)
}
