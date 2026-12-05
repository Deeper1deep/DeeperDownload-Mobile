package com.deeper.download.core

import com.deeper.download.core.PendingSweep.Row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PendingSweepTest {

    private val now = 1_000_000L

    @Test
    fun theKeepPeriodIsSevenDays() {
        assertEquals(7L * 24 * 3600, PendingSweep.PENDING_KEEP_SECONDS)
    }

    @Test
    fun onlyOldEntriesOfUnknownDownloadsAreSwept() {
        val rows = listOf(
            Row(1, now - 10 * 3600),   // old, known download
            Row(2, now - 10 * 3600),   // old, unknown -> sweep
            Row(3, now - 60),          // new, unknown -> keep (maybe being created)
            Row(4, now - 3600),        // exactly the minimum age, unknown -> sweep
        )
        assertEquals(listOf(2L, 4L), PendingSweep.abandoned(rows, liveIds = setOf(1L), nowSeconds = now))
    }

    @Test
    fun nothingIsSweptWhenEveryEntryBelongsToADownload() {
        val rows = listOf(Row(1, 0), Row(2, 0))
        assertEquals(emptyList<Long>(), PendingSweep.abandoned(rows, setOf(1L, 2L), now))
    }

    @Test
    fun readsTheIdFromAMediaStoreAddress() {
        assertEquals(42L, PendingSweep.idOf("content://media/external/downloads/42"))
        assertEquals(42L, PendingSweep.idOf("content://media/external/downloads/42/"))
        assertNull(PendingSweep.idOf("/storage/emulated/0/Download/Deeper/a.part"))
        assertNull(PendingSweep.idOf("content://com.android.externalstorage.documents/tree/primary%3ADL"))
    }
}
