package com.cofre.explorer.security

/**
 * Coordinates auto-lock when the user opens a vaulted file in an external app
 * (PDF reader, office viewer, external video player, or Android's APK installer).
 *
 * When an external launch begins, a short grace window allows the app to move to the
 * background without locking the Vault or wiping the ephemeral session file.
 * Upon returning to the app, the Vault stays unlocked unless the user stayed away
 * for at least [externalSessionReauthTimeoutMs] (default: 10 minutes).
 */
class VaultAutoLockController(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val externalLaunchGraceMs: Long = DEFAULT_LAUNCH_GRACE_MS,
    private val externalSessionReauthTimeoutMs: Long = DEFAULT_REAUTH_TIMEOUT_MS
) {
    private var externalActionPending = false
    private var externalActionStartedAtMs = 0L
    private var externalActionBackgroundedAtMs = 0L

    fun beginExternalAction() {
        externalActionPending = true
        externalActionStartedAtMs = clockMs()
        externalActionBackgroundedAtMs = 0L
    }

    fun cancelExternalAction() {
        reset()
    }

    fun reset() {
        externalActionPending = false
        externalActionStartedAtMs = 0L
        externalActionBackgroundedAtMs = 0L
    }

    fun shouldLockOnBackground(isVaultUnlocked: Boolean, isAutoLockEnabled: Boolean): Boolean {
        if (!isVaultUnlocked) return false
        if (externalActionPending) {
            val sinceLaunch = clockMs() - externalActionStartedAtMs
            if (sinceLaunch in 0L..externalLaunchGraceMs) {
                externalActionBackgroundedAtMs = clockMs()
                return false
            }
            // User likely dismissed a chooser/dialog without leaving, then exited much later.
            reset()
            return isAutoLockEnabled
        }
        return isAutoLockEnabled
    }

    fun shouldLockOnForeground(isVaultUnlocked: Boolean, isAutoLockEnabled: Boolean): Boolean {
        if (!externalActionPending) return false
        if (externalActionBackgroundedAtMs == 0L) return false

        val elapsed = clockMs() - externalActionBackgroundedAtMs
        reset()
        return isVaultUnlocked && isAutoLockEnabled && elapsed >= externalSessionReauthTimeoutMs
    }

    companion object {
        const val DEFAULT_LAUNCH_GRACE_MS = 10_000L
        const val DEFAULT_REAUTH_TIMEOUT_MS = 10L * 60L * 1000L
    }
}
