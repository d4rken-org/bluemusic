package eu.darken.bluemusic.common.upgrade

import eu.darken.bluemusic.common.debug.logging.Logging.Priority.WARN
import eu.darken.bluemusic.common.debug.logging.asLog
import eu.darken.bluemusic.common.debug.logging.log
import eu.darken.bluemusic.common.debug.logging.logTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

private val TAG = logTag("Upgrade", "Repo", "Extensions")

internal val FIRST_ANSWER_TIMEOUT = 2.seconds

/**
 * The Pro check for every runtime gate. [UpgradeRepo.Info.isPro] already carries the whole rule,
 * grace for an install with recent Pro history included, so this only bounds the wait for a repo
 * that hasn't settled yet: no answer, like a failed read, is free.
 *
 * Waits for a settled answer, not just the first one: connect actions run right after a Bluetooth
 * event that often starts the process, while Play is still connecting.
 */
suspend fun UpgradeRepo.hasProAccess(): Boolean = try {
    var latest: UpgradeRepo.Info? = null
    withTimeoutOrNull(FIRST_ANSWER_TIMEOUT) {
        upgradeInfo.first { info ->
            latest = info
            info.isSettled || info.isPro
        }
    }
    latest?.isPro ?: false
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    log(TAG, WARN) { "hasProAccess() failed, denying: ${e.asLog()}" }
    false
}
