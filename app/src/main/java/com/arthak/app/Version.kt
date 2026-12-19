package com.arthak.app

/**
 * Pure version comparison used by the updater.
 * Kept separate from Android code so it can be unit tested without a device.
 */
object Version {
    private val NUMERIC = Regex("^\\d+\\.\\d+\\.\\d+$")
    private val STABLE = Regex("^v\\d+\\.\\d+\\.\\d+$")

    private fun core(v: String): String? {
        val t = v.trim()
        val c = when {
            t.startsWith("dev-", true) -> t.substring(4)
            t.startsWith("v", true) -> t.substring(1)
            else -> t
        }
        return c.takeIf { NUMERIC.matches(it) }
    }

    private fun nums(v: String): List<Int>? {
        val parts = core(v)?.split('.') ?: return null
        // A tag like v99999999999.0.0 still matches the shape but overflows Int; treat it as
        // malformed instead of letting NumberFormatException crash the update check.
        return parts.map { it.toIntOrNull() ?: return null }
    }

    fun isNewer(tag: String, current: String): Boolean {
        val a = nums(tag) ?: return false
        val b = nums(current) ?: return false
        for (i in 0..2) {
            if (a[i] != b[i]) return a[i] > b[i]
        }
        return false
    }

    fun isDevTag(tag: String): Boolean = tag.trim().startsWith("dev-", true)

    /** Normal users only see strict stable tags like v1.4.2; developers also see tagged dev builds. */
    fun isStableRelease(tag: String, prerelease: Boolean): Boolean =
        !prerelease && STABLE.matches(tag.trim())

    const val CHANNEL_NORMAL = "NORMAL"
    const val CHANNEL_DEVELOPER = "DEVELOPER"

    /**
     * The channel stored in preferences. A first install has nothing stored, so it is Normal;
     * anything that is not an explicit Developer opt-in also stays Normal. A damaged or missing
     * value can never silently put a new user on test builds.
     */
    fun channelOrDefault(stored: String?): String =
        if (stored?.trim().equals(CHANNEL_DEVELOPER, ignoreCase = true)) CHANNEL_DEVELOPER
        else CHANNEL_NORMAL
}
