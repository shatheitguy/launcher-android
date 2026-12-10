package com.shatheitguy.launcher.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionsTest {
    @Test fun newerPatch() = assertTrue(Versions.isNewer("1.0.2", "1.0.1"))
    @Test fun sameIsNotNewer() = assertFalse(Versions.isNewer("v1.0.1", "1.0.1"))
    @Test fun olderIsNotNewer() = assertFalse(Versions.isNewer("1.0.0", "1.0.1"))
    @Test fun shortVersions() = assertTrue(Versions.isNewer("1.1", "1.0.9"))
}
