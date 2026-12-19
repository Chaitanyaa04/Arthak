package com.arthak.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VersionTest {
    @Test
    fun devBuildIsNewerThanFirstStable() {
        assertTrue(Version.isNewer("dev-1.3.25", "1.3.0"))
    }

    @Test
    fun devBuildStaysOfferableAfterStableRelease() {
        assertTrue(Version.isNewer("dev-9.9.61", "1.4.2"))
    }

    @Test
    fun nextMinorStableIsNewerThanDevBuild() {
        assertTrue(Version.isNewer("v1.4.0", "1.3.25"))
    }

    @Test
    fun patchNumbersCompareNumerically() {
        assertTrue(Version.isNewer("v1.4.10", "1.4.2"))
    }

    @Test
    fun sameVersionIsNotNewer() {
        assertFalse(Version.isNewer("1.3.0", "1.3.0"))
    }

    @Test
    fun olderVersionIsNotNewer() {
        assertFalse(Version.isNewer("1.2.9", "1.3.0"))
    }

    @Test
    fun malformedTagsAreNeverNewer() {
        assertFalse(Version.isNewer("v1.4.0+build.5", "1.4.0"))
        assertFalse(Version.isNewer("release-2.0", "1.4.0"))
    }

    @Test
    fun oversizedNumericComponentsAreRejectedNotCrashing() {
        assertFalse(Version.isNewer("v99999999999999999999.0.0", "1.4.0"))
        assertFalse(Version.isNewer("v1.4.0", "99999999999999999999.0.0"))
        assertFalse(Version.isNewer("dev-1.99999999999999999999.0", "1.4.0"))
    }

    @Test
    fun devTagsAreRecognised() {
        assertTrue(Version.isDevTag("dev-1.3.53"))
        assertTrue(Version.isDevTag("DEV-1.3.53"))
        assertFalse(Version.isDevTag("v1.4.0"))
    }

    @Test
    fun normalChannelOnlyAcceptsStrictStableTags() {
        assertTrue(Version.isStableRelease("v1.4.0", false))
        assertTrue(Version.isStableRelease("v1.4.2", false))
        assertFalse(Version.isStableRelease("1.4.0", false))
        assertFalse(Version.isStableRelease("dev-9.9.61", false))
        assertFalse(Version.isStableRelease("v1.4.0-rc1", true))
        assertFalse(Version.isStableRelease("v1.4.0+build.5", false))
    }

    @Test
    fun updateChannelIsNormalUntilSomeoneExplicitlyOptsIn() {
        // A first install stores nothing at all; that must mean Normal.
        assertEquals(Version.CHANNEL_NORMAL, Version.channelOrDefault(null))
        assertEquals(Version.CHANNEL_NORMAL, Version.channelOrDefault(""))
        assertEquals(Version.CHANNEL_NORMAL, Version.channelOrDefault("   "))
        assertEquals(Version.CHANNEL_NORMAL, Version.channelOrDefault("normal"))
        assertEquals(Version.CHANNEL_NORMAL, Version.channelOrDefault("garbage"))

        assertEquals(Version.CHANNEL_DEVELOPER, Version.channelOrDefault("DEVELOPER"))
        assertEquals(Version.CHANNEL_DEVELOPER, Version.channelOrDefault(" developer "))
    }
}
