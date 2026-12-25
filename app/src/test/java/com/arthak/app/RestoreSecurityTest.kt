package com.arthak.app

import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RestoreSecurityTest {
    @Test
    fun restoreSafetyBackupBlocksFailedAndIncompleteConfiguredBackups() {
        val ok = BackupManager.BackupStatus.OK
        val failed = BackupManager.BackupStatus.FAILED
        val noFolder = BackupManager.BackupStatus.NO_FOLDER
        val noPass = BackupManager.BackupStatus.NO_PASSPHRASE

        assertNull(restoreSafetyBlocker(ok, hasFolder = false, hasPassphrase = false))
        assertNull(restoreSafetyBlocker(ok, hasFolder = true, hasPassphrase = true))

        // An unconfigured encrypted backup is optional: the plaintext safety copy is enough.
        assertNull(restoreSafetyBlocker(noFolder, hasFolder = false, hasPassphrase = false))
        assertNull(restoreSafetyBlocker(noPass, hasFolder = false, hasPassphrase = false))

        // Once either half is configured, a missing folder/passphrase must cancel the restore.
        assertNotNull(restoreSafetyBlocker(noFolder, hasFolder = false, hasPassphrase = true))
        assertNotNull(restoreSafetyBlocker(noFolder, hasFolder = true, hasPassphrase = true))
        assertNotNull(restoreSafetyBlocker(noPass, hasFolder = true, hasPassphrase = false))
        assertNotNull(restoreSafetyBlocker(noPass, hasFolder = true, hasPassphrase = true))
        assertNotNull(restoreSafetyBlocker(failed, hasFolder = false, hasPassphrase = false))
        assertNotNull(restoreSafetyBlocker(failed, hasFolder = true, hasPassphrase = true))
    }

    @Test
    fun unreferencedPhotosOnlyDeleteOldProfilePhotoFiles() {
        val files = listOf("pfp_old.jpg", "pfp_keep.jpg", "notes.txt", "pfp_missing.png")
        val referenced = setOf("pfp_keep.jpg", "something_else")
        assertEquals(listOf("pfp_old.jpg", "pfp_missing.png"), unreferencedPersonPhotos(files, referenced))
    }

    @Test
    fun restoredPhotosOnlyInstallAppPrefixedReferencedFiles() {
        val referenced = setOf("pfp_keep.jpg", "notes.txt", "../pfp_escape.jpg")
        assertTrue(shouldInstallRestoredPhoto("pfp_keep.jpg", referenced))
        assertTrue(shouldInstallRestoredPhoto("pfp_new.png", setOf("pfp_new.png")))
        assertFalse(shouldInstallRestoredPhoto("notes.txt", referenced))
        assertFalse(shouldInstallRestoredPhoto("pfp_missing.png", referenced))
        assertFalse(shouldInstallRestoredPhoto("../pfp_escape.jpg", referenced))
        assertFalse(shouldInstallRestoredPhoto("pfp_/escape.jpg", setOf("pfp_/escape.jpg")))
        assertFalse(shouldInstallRestoredPhoto("pfp_keep.jpg.jpg", referenced))
        assertFalse(shouldInstallRestoredPhoto("pfp_keep.jpg", emptySet()))
    }

    @Test
    fun internalTokenComparisonRejectsMissingAndDifferentValues() {
        assertTrue(secretEquals("abc123", "abc123"))
        assertFalse(secretEquals(null, "abc123"))
        assertFalse(secretEquals("abc124", "abc123"))
        assertFalse(secretEquals("", "abc123"))
    }

    @Test
    fun restoreReconcilesLedgerBoundPreferences() {
        val fake = FakeSharedPreferences()
        val prefs = AppPrefs(fake)
        prefs.setMonthlyOnlyHeads(setOf("Old"))
        prefs.setDefaultHeadsSeededV6(false)
        prefs.setAccountOrder(listOf(9L, 2L, 1L))
        prefs.setLastPaySource(9L)
        prefs.setAppAccounts("pkg.a", setOf(2L, 9L))
        prefs.setAppAccounts("pkg.b", setOf(9L))
        prefs.setQuickIds(listOf(10L, 20L))
        val hidden10 = Txn(id = 10, type = "EXPENSE", amount = 1.0, date = 0, accountId = 1, createdAt = 111)
        val hidden20 = Txn(id = 20, type = "EXPENSE", amount = 1.0, date = 0, accountId = 1, createdAt = 222)
        prefs.setInsightHidden(hidden10, true)
        prefs.setInsightHidden(hidden20, true)
        prefs.markCardDueSeen(2L, 100L)

        prefs.reconcileAfterRestore(
            monthlyOnly = setOf("Food"),
            accountIds = setOf(1L, 2L),
            txnIds = setOf(20L),
            insightKeys = setOf(insightHideKey(hidden20))
        )

        assertEquals(setOf("Food"), prefs.monthlyOnlyHeads.value)
        assertTrue(prefs.defaultHeadsSeededV6.value)
        assertEquals(0L, prefs.lastPaySource.value)
        assertEquals(listOf(2L, 1L), prefs.accountOrder.value)
        assertEquals(setOf(2L), prefs.appAccounts.value["pkg.a"])
        assertFalse(prefs.appAccounts.value.containsKey("pkg.b"))
        assertEquals(listOf(20L), prefs.quickIds.value)
        assertTrue(prefs.quickCustom.value)
        assertEquals(setOf(insightHideKey(hidden20)), prefs.insightsHidden.value)
        assertFalse(prefs.hasCardDueSeen(2L, 100L))

        // Values survive a fresh AppPrefs instance backed by the same preferences.
        val reloaded = AppPrefs(fake)
        assertEquals(setOf("Food"), reloaded.monthlyOnlyHeads.value)
        assertTrue(reloaded.defaultHeadsSeededV6.value)
        assertEquals(listOf(2L, 1L), reloaded.accountOrder.value)
        assertEquals(setOf(2L), reloaded.appAccounts.value["pkg.a"])
        assertEquals(listOf(20L), reloaded.quickIds.value)
        assertFalse(reloaded.hasCardDueSeen(2L, 100L))

        // A still-valid pay source is kept.
        prefs.setLastPaySource(2L)
        prefs.reconcileAfterRestore(emptySet(), setOf(1L, 2L), emptySet(), emptySet())
        assertEquals(2L, prefs.lastPaySource.value)
    }

    @Test
    fun pendingRequestCodesStayOutsideFixedNotificationBands() {
        assertEquals(10_000, pendingRequestCode(0L, 0))
        for (pid in listOf(1L, 25L, 999L, 1_000_000L, Long.MAX_VALUE)) {
            val codes = (0..4).map { rc -> pendingRequestCode(pid, rc) }
            assertTrue(codes.first() >= 10_000)
            assertTrue(codes.last() < 1_600_000_000)
            assertEquals(codes.size, codes.toSet().size)
        }
        assertTrue(pendingRequestCode(1L, 0) != pendingRequestCode(2L, 0))
    }

    @Test
    fun checkinDelayComputesNextLocalOccurrence() {
        val before = LocalDateTime.of(2026, 1, 1, 20, 0)
        assertEquals(3_600_000L, CheckinScheduler.nextCheckinDelayMs(before, 21))

        val exactly = LocalDateTime.of(2026, 1, 1, 21, 0)
        assertEquals(24L * 3_600_000L, CheckinScheduler.nextCheckinDelayMs(exactly, 21))

        val after = LocalDateTime.of(2026, 1, 1, 21, 0, 1)
        assertEquals(24L * 3_600_000L - 1_000L, CheckinScheduler.nextCheckinDelayMs(after, 21))

        assertNull(CheckinScheduler.nextCheckinDelayMs(before, -1))
        assertNull(CheckinScheduler.nextCheckinDelayMs(before, 24))

        // America/New_York springs forward on 8 March 2026: 22:00 -> 21:00 next day is 22 real hours.
        val ny = ZoneId.of("America/New_York")
        val beforeDst = LocalDateTime.of(2026, 3, 7, 22, 0)
        assertEquals(22L * 3_600_000L, CheckinScheduler.nextCheckinDelayMs(beforeDst, 21, ny))
    }

    @Test
    fun cooldownAllowsTenSecondsToTenMinutesAndKeepsSavedValuesValid() {
        val fake = FakeSharedPreferences()
        val prefs = AppPrefs(fake)
        assertEquals(120, prefs.cooldownSec.value)

        prefs.setCooldown(5)
        assertEquals(10, prefs.cooldownSec.value)
        assertEquals(10_000L, prefs.cooldownMs())
        prefs.setCooldown(900)
        assertEquals(600, prefs.cooldownSec.value)
        assertEquals(600_000L, prefs.cooldownMs())

        // Previously saved values inside the old 30-300 s range stay unchanged and persist.
        prefs.setCooldown(300)
        assertEquals(300, prefs.cooldownSec.value)
        assertEquals(300, AppPrefs(fake).cooldownSec.value)
        fake.edit().putInt("cooldown", 180).apply()
        assertEquals(180, AppPrefs(fake).cooldownSec.value)
        fake.edit().putInt("cooldown", 450).apply()
        assertEquals(450, AppPrefs(fake).cooldownSec.value)

        // Corrupt or out-of-range saved values still clamp to the new bounds.
        fake.edit().putInt("cooldown", 5).apply()
        assertEquals(10, AppPrefs(fake).cooldownSec.value)
        fake.edit().putInt("cooldown", 1200).apply()
        assertEquals(600, AppPrefs(fake).cooldownSec.value)
    }

    @Test
    fun notificationPromptedPersistsOnceSet() {
        val fake = FakeSharedPreferences()
        val prefs = AppPrefs(fake)
        assertFalse(prefs.notificationPrompted.value)
        prefs.setNotificationPrompted(true)
        assertTrue(prefs.notificationPrompted.value)
        assertTrue(AppPrefs(fake).notificationPrompted.value)
    }

    @Test
    fun monitorFallbackPersists() {
        val fake = FakeSharedPreferences()
        val prefs = AppPrefs(fake)
        assertFalse(prefs.monitorFallback.value)
        prefs.setMonitorFallback(true)
        assertTrue(prefs.monitorFallback.value)
        assertTrue(AppPrefs(fake).monitorFallback.value)
        prefs.setMonitorFallback(false)
        assertFalse(AppPrefs(fake).monitorFallback.value)
    }
}
