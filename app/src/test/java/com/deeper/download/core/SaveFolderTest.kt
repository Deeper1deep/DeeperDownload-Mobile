package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SaveFolderTest {

    private val deeper = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2FDeeper"

    @Test
    fun treeUrisAreRecognised() {
        assertTrue(isSaveFolderUri(deeper))
        assertFalse(isSaveFolderUri(""))
        assertFalse(isSaveFolderUri(null))
        assertFalse(isSaveFolderUri("/storage/emulated/0/Download"))
        assertFalse(isSaveFolderUri("content://com.android.externalstorage.documents/document/primary%3Afile.zip"))
    }

    @Test
    fun displayNameIsTheLeafFolder() {
        assertEquals("Deeper", saveFolderDisplayName(deeper))
        assertEquals(
            "Music",
            saveFolderDisplayName("content://com.android.externalstorage.documents/tree/1234-5678%3AMusic"),
        )
        assertEquals(
            "Movies",
            saveFolderDisplayName("content://com.android.externalstorage.documents/tree/primary%3ADCIM%2FMovies"),
        )
    }

    @Test
    fun volumeRootReadsAsTheVolume() {
        assertEquals(
            "primary",
            saveFolderDisplayName("content://com.android.externalstorage.documents/tree/primary%3A"),
        )
    }

    @Test
    fun nonTreeValuesHaveNoDisplayName() {
        assertNull(saveFolderDisplayName(""))
        assertNull(saveFolderDisplayName(null))
        assertNull(saveFolderDisplayName("not a uri"))
    }
}
