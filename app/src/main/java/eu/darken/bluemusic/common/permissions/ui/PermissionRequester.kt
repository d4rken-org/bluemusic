package eu.darken.bluemusic.common.permissions.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import eu.darken.bluemusic.common.debug.logging.Logging.Priority.WARN
import eu.darken.bluemusic.common.debug.logging.log
import eu.darken.bluemusic.common.debug.logging.logTag
import eu.darken.bluemusic.common.permissions.RuntimePermission

@Stable
interface PermissionRequester {
    /** Launches the system dialog for [permission]; the caller already called onRequestLaunched. */
    fun request(permission: RuntimePermission)
}

@Composable
fun rememberPermissionRequester(
    permissions: Set<RuntimePermission>,
    manifestPermission: (RuntimePermission) -> String?,
    onRationale: (RuntimePermission, showRationale: Boolean) -> Unit,
    onResult: (RuntimePermission, granted: Boolean, showRationale: Boolean) -> Unit,
): PermissionRequester {
    val activity = LocalContext.current.findActivity()
    val currentActivity by rememberUpdatedState(activity)
    val currentManifest by rememberUpdatedState(manifestPermission)
    val currentOnRationale by rememberUpdatedState(onRationale)
    val currentOnResult by rememberUpdatedState(onResult)

    val pendingState = rememberSaveable(stateSaver = PendingSaver) { mutableStateOf(emptySet<RuntimePermission>()) }

    fun readRationale(permission: RuntimePermission): Boolean? {
        val host = currentActivity ?: return null
        val manifest = currentManifest(permission) ?: return null
        return ActivityCompat.shouldShowRequestPermissionRationale(host, manifest)
    }

    val launchers = permissions.associateWith { permission ->
        key(permission) {
            rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
                pendingState.value -= permission
                if (result.isEmpty()) {
                    log(TAG) { "Request for $permission was cancelled" }
                    return@rememberLauncherForActivityResult
                }
                val granted = currentManifest(permission)?.let { result[it] } == true
                val rationale = readRationale(permission) ?: false
                log(TAG) { "Result for $permission: granted=$granted, rationale=$rationale" }
                currentOnResult(permission, granted, rationale)
            }
        }
    }
    val currentLaunchers by rememberUpdatedState(launchers)

    LifecycleResumeEffect(permissions) {
        permissions.forEach { permission ->
            readRationale(permission)?.let { currentOnRationale(permission, it) }
        }
        onPauseOrDispose { }
    }

    return remember(pendingState) {
        object : PermissionRequester {
            override fun request(permission: RuntimePermission) {
                val manifest = currentManifest(permission) ?: return
                if (permission in pendingState.value) {
                    log(TAG) { "Request for $permission is already pending" }
                    return
                }
                val launcher = currentLaunchers[permission] ?: run {
                    log(TAG, WARN) { "No launcher registered for $permission" }
                    return
                }
                pendingState.value += permission
                log(TAG) { "Requesting $permission ($manifest)" }
                launcher.launch(arrayOf(manifest))
            }
        }
    }
}

private val PendingSaver: Saver<Set<RuntimePermission>, Any> = Saver(
    save = { pending -> ArrayList(pending.map { it.name }) },
    restore = { saved ->
        (saved as List<*>).mapNotNull { name -> RuntimePermission.entries.firstOrNull { it.name == name } }.toSet()
    },
)

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private val TAG = logTag("Permission", "Requester")
