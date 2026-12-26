package com.cofre.explorer.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultAutoLockControllerTest {

    @Test
    fun normalBackgroundLocksWhenAutoLockEnabled() {
        val controller = VaultAutoLockController(clockMs = { 1_000L })

        assertTrue(controller.shouldLockOnBackground(isVaultUnlocked = true, isAutoLockEnabled = true))
        assertFalse(controller.shouldLockOnBackground(isVaultUnlocked = true, isAutoLockEnabled = false))
        assertFalse(controller.shouldLockOnBackground(isVaultUnlocked = false, isAutoLockEnabled = true))
    }

    @Test
    fun externalActionKeepsVaultUnlockedWithinTimeout() {
        var now = 10_000L
        val controller = VaultAutoLockController(
            clockMs = { now },
            externalLaunchGraceMs = 10_000L,
            externalSessionReauthTimeoutMs = 10L * 60L * 1000L
        )

        controller.beginExternalAction()
        now += 1_500L
        // System sends app to background while external PDF viewer / APK installer opens
        assertFalse(controller.shouldLockOnBackground(isVaultUnlocked = true, isAutoLockEnabled = true))

        // User returns 2 minutes later — Vault stays unlocked
        now += 2L * 60L * 1000L
        assertFalse(controller.shouldLockOnForeground(isVaultUnlocked = true, isAutoLockEnabled = true))

        // Next ordinary background locks immediately again
        assertTrue(controller.shouldLockOnBackground(isVaultUnlocked = true, isAutoLockEnabled = true))
    }

    @Test
    fun externalActionLocksAfterLongAbsence() {
        var now = 5_000L
        val controller = VaultAutoLockController(
            clockMs = { now },
            externalLaunchGraceMs = 10_000L,
            externalSessionReauthTimeoutMs = 10L * 60L * 1000L
        )

        controller.beginExternalAction()
        now += 500L
        assertFalse(controller.shouldLockOnBackground(isVaultUnlocked = true, isAutoLockEnabled = true))

        // User stayed away for 11 minutes
        now += 11L * 60L * 1000L
        assertTrue(controller.shouldLockOnForeground(isVaultUnlocked = true, isAutoLockEnabled = true))
    }

    @Test
    fun expiredGraceWindowLocksNormallyOnBackground() {
        var now = 1_000L
        val controller = VaultAutoLockController(
            clockMs = { now },
            externalLaunchGraceMs = 10_000L,
            externalSessionReauthTimeoutMs = 10L * 60L * 1000L
        )

        // User dismissed chooser without leaving, then minimized the app 30 seconds later
        controller.beginExternalAction()
        now += 30_000L
        assertTrue(controller.shouldLockOnBackground(isVaultUnlocked = true, isAutoLockEnabled = true))
    }
}
