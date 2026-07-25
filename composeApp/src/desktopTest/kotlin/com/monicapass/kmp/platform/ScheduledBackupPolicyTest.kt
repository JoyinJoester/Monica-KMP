package com.monicapass.kmp.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ScheduledBackupPolicyTest {
    @Test
    fun lockedPeriodicWorkSkipsWithoutReadingVault() {
        assertEquals(LockedBackupAction.SKIP, lockedBackupAction(periodic = true, runAttemptCount = 0))
    }

    @Test
    fun lockedManualWorkHasBoundedRetries() {
        assertEquals(LockedBackupAction.RETRY, lockedBackupAction(periodic = false, runAttemptCount = 0))
        assertEquals(LockedBackupAction.SKIP, lockedBackupAction(periodic = false, runAttemptCount = 3))
        assertFailsWith<IllegalArgumentException> {
            lockedBackupAction(periodic = false, runAttemptCount = -1)
        }
    }
}
