package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnginePolicyTest {

    // ---- Wi-Fi-only hold decision ----

    @Test
    fun ruleOffNeverHolds() {
        assertFalse(wifiHoldApplies(wifiOnly = false, onWifi = false, metered = true))
        assertFalse(wifiHoldApplies(wifiOnly = false, onWifi = true, metered = true))
        assertFalse(wifiHoldApplies(wifiOnly = false, onWifi = true, metered = false))
    }

    @Test
    fun unmeteredWifiDoesNotHold() {
        assertFalse(wifiHoldApplies(wifiOnly = true, onWifi = true, metered = false))
    }

    @Test
    fun meteredWifiHolds() {
        assertTrue(wifiHoldApplies(wifiOnly = true, onWifi = true, metered = true))
    }

    @Test
    fun cellularHolds() {
        assertTrue(wifiHoldApplies(wifiOnly = true, onWifi = false, metered = true))
        assertTrue(wifiHoldApplies(wifiOnly = true, onWifi = false, metered = false))
    }

    @Test
    fun noNetworkHolds() {
        assertTrue(wifiHoldApplies(wifiOnly = true, onWifi = false, metered = true))
    }

    // ---- Save folder plan ----

    @Test
    fun unsetFolderIsTheDefaultNeverAFailure() {
        assertEquals(SaveFolderPlan.DefaultFolder, saveFolderPlan("", hasWritePermission = true, folderExists = true))
        assertEquals(SaveFolderPlan.DefaultFolder, saveFolderPlan("", hasWritePermission = false, folderExists = false))
        assertEquals(SaveFolderPlan.DefaultFolder, saveFolderPlan("   ", hasWritePermission = false, folderExists = false))
    }

    @Test
    fun healthyChosenFolderIsUsed() {
        val uri = "content://com.android.externalstorage.documents/tree/primary%3AMovies"
        assertEquals(SaveFolderPlan.ChosenFolder(uri), saveFolderPlan(uri, hasWritePermission = true, folderExists = true))
    }

    @Test
    fun lostPermissionFallsBackWithReason() {
        val plan = saveFolderPlan("content://x/tree/1", hasWritePermission = false, folderExists = true)
        assertEquals(SaveFolderPlan.FallbackToAppFolder(SAVE_FOLDER_REASON_PERMISSION), plan)
    }

    @Test
    fun missingFolderFallsBackWithReason() {
        val plan = saveFolderPlan("content://x/tree/1", hasWritePermission = true, folderExists = false)
        assertEquals(SaveFolderPlan.FallbackToAppFolder(SAVE_FOLDER_REASON_MISSING), plan)
    }

    @Test
    fun permissionIsCheckedBeforeExistence() {
        val plan = saveFolderPlan("content://x/tree/1", hasWritePermission = false, folderExists = false)
        assertEquals(SaveFolderPlan.FallbackToAppFolder(SAVE_FOLDER_REASON_PERMISSION), plan)
    }
}
