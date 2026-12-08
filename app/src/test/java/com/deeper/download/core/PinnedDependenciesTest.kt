package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PinnedDependenciesTest {

    @Test
    fun everyPythonPackageIsPinned() {
        val script = listOf(File("build.gradle.kts"), File("app/build.gradle.kts"))
            .first { it.exists() && "chaquopy" in it.readText() }.readText()
        val packages = Regex("""install\("([^"]+)"\)""").findAll(script).map { it.groupValues[1] }.toList()
        assertTrue(packages.any { it.startsWith("yt-dlp==") })
        assertEquals(emptyList<String>(), packages.filterNot { "==" in it })
    }
}
