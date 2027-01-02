package eu.darken.bluemusic.common.permissions

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.darken.bluemusic.common.coroutine.AppScope
import eu.darken.bluemusic.common.datastore.value
import eu.darken.bluemusic.common.debug.logging.Logging.Priority.INFO
import eu.darken.bluemusic.common.debug.logging.Logging.Priority.WARN
import eu.darken.bluemusic.common.debug.logging.asLog
import eu.darken.bluemusic.common.debug.logging.log
import eu.darken.bluemusic.common.debug.logging.logTag
import eu.darken.bluemusic.common.hasApiLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tells whether the system permission dialog will still show, so the UI can fall back to the settings page.
 *
 * Accepted limits:
 * - Dismissing the very first dialog with Back may be reported as a denial with no rationale; the state then shows BLOCKED and the settings path still works.
 * - A request interrupted before it's answered (for example Home, then reopening the app) keeps the previous state.
 * - A permission revoked in system settings with the OEM's "don't ask again" set takes one tap with no dialog before BLOCKED.
 * - NOTIFICATIONS reflects only the runtime permission; app-level or channel-level toggles on Android 8-12 aren't tracked.
 */
@Singleton
class PermissionStateTracker @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val permissionHelper: PermissionHelper,
    private val requestHistory: PermissionRequestHistory,
    @param:AppScope private val appScope: CoroutineScope,
) {

    private val rationales = MutableStateFlow<Map<RuntimePermission, Boolean>>(emptyMap())
    private val pending = MutableStateFlow<Map<RuntimePermission, PermissionState>>(emptyMap())

    /** Wins over the stored asked-once for the process lifetime, so a failed history write can't hide a denial. */
    private val askedOverlay = MutableStateFlow<Map<RuntimePermission, Boolean>>(emptyMap())

    /** Held from a clear write until it fails or a denial sets asked-once again, so a grant clears storage once. */
    private val cleared = ConcurrentHashMap.newKeySet<RuntimePermission>()

    /** The manifest permission to request, or null where none is needed (then the state is always GRANTED). */
    fun manifestPermission(permission: RuntimePermission): String? = when (permission) {
        RuntimePermission.BLUETOOTH -> if (hasApiLevel(Build.VERSION_CODES.S)) {
            @SuppressLint("InlinedApi")
            Manifest.permission.BLUETOOTH_CONNECT
        } else {
            null
        }

        RuntimePermission.NOTIFICATIONS -> if (hasApiLevel(Build.VERSION_CODES.TIRAMISU)) {
            @SuppressLint("InlinedApi")
            Manifest.permission.POST_NOTIFICATIONS
        } else {
            null
        }
    }

    /** Polled once per second, like the existing hint flows, distinct until changed. */
    fun state(permission: RuntimePermission): Flow<PermissionState> {
        val manifest = manifestPermission(permission) ?: return flowOf(PermissionState.GRANTED)

        return combine(
            ticker,
            askedOnceFlow(permission),
            rationales,
            pending,
            askedOverlay,
        ) { _, storedAskedOnce, rationales, pending, overlay ->
            val granted = permissionHelper.hasPermission(manifest)
            if (granted) {
                if (overlay[permission] == true) askedOverlay.update { it + (permission to false) }
                if (storedAskedOnce) clearAskedOnce(permission)
            }
            derive(
                granted = granted,
                pending = pending[permission],
                rationale = rationales[permission],
                askedOnce = overlay[permission] ?: storedAskedOnce,
            )
        }
            .distinctUntilChanged()
            .onEach { log(TAG) { "state($permission): $it" } }
    }

    /** The UI pushes `ActivityCompat.shouldShowRequestPermissionRationale` on every resume and after every result. */
    fun updateRationale(permission: RuntimePermission, showRationale: Boolean) {
        log(TAG) { "updateRationale($permission, $showRationale)" }
        rationales.update { it + (permission to showRationale) }
    }

    /** Call right before launching the system request. Marks the request pending; never writes storage. */
    suspend fun onRequestLaunched(permission: RuntimePermission) {
        val manifest = manifestPermission(permission) ?: return
        val current = derive(
            granted = permissionHelper.hasPermission(manifest),
            pending = pending.value[permission],
            rationale = rationales.value[permission],
            askedOnce = askedOverlay.value[permission] ?: askedOnceFlow(permission).first(),
        )
        log(TAG, INFO) { "onRequestLaunched($permission): frozen at $current" }
        pending.update { if (permission in it) it else it + (permission to current) }
    }

    /** The launcher's result, with the rationale read right after it. */
    fun onRequestResult(permission: RuntimePermission, granted: Boolean, showRationale: Boolean) {
        log(TAG, INFO) { "onRequestResult($permission, granted=$granted, showRationale=$showRationale)" }
        rationales.update { it + (permission to showRationale) }
        askedOverlay.update { it + (permission to !granted) }
        pending.update { it - permission }
        if (!granted) cleared.remove(permission)
        writeAskedOnce(permission, !granted)
    }

    /** Candidates for "open settings", in order. The caller starts the first one that resolves. */
    fun settingsIntents(permission: RuntimePermission): List<Intent> {
        val packageName = context.packageName
        val appDetails = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null),
        )
        val general = Intent(Settings.ACTION_SETTINGS)
        val intents = when (permission) {
            RuntimePermission.BLUETOOTH -> listOf(appDetails, general)
            RuntimePermission.NOTIFICATIONS -> listOf(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
                appDetails,
                general,
            )
        }
        return intents.onEach { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    }

    private fun askedOnceFlow(permission: RuntimePermission): Flow<Boolean> = requestHistory
        .askedOnce(permission)
        .flow
        .catch {
            log(TAG, WARN) { "Failed to read asked-once for $permission: ${it.asLog()}" }
            emit(false)
        }

    private fun clearAskedOnce(permission: RuntimePermission) {
        if (!cleared.add(permission)) return
        log(TAG) { "$permission is granted, clearing asked-once" }
        appScope.launch {
            if (!persistAskedOnce(permission, false)) cleared.remove(permission)
        }
    }

    private fun writeAskedOnce(permission: RuntimePermission, asked: Boolean) {
        appScope.launch { persistAskedOnce(permission, asked) }
    }

    private suspend fun persistAskedOnce(permission: RuntimePermission, asked: Boolean): Boolean = try {
        requestHistory.askedOnce(permission).value(asked)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log(TAG, WARN) { "Failed to write asked-once=$asked for $permission: ${e.asLog()}" }
        false
    }

    private fun derive(
        granted: Boolean,
        pending: PermissionState?,
        rationale: Boolean?,
        askedOnce: Boolean,
    ): PermissionState = when {
        granted -> PermissionState.GRANTED
        pending != null -> pending
        rationale == true -> PermissionState.CAN_ASK_RATIONALE
        askedOnce && rationale == null -> PermissionState.CAN_ASK_RATIONALE
        askedOnce -> PermissionState.BLOCKED
        else -> PermissionState.CAN_ASK
    }

    companion object {
        private val TAG = logTag("Permission", "StateTracker")

        private val ticker = flow {
            while (true) {
                emit(Unit)
                delay(1000)
            }
        }
    }
}
