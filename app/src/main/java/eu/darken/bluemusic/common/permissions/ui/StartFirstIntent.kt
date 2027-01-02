package eu.darken.bluemusic.common.permissions.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import eu.darken.bluemusic.R
import eu.darken.bluemusic.common.debug.logging.Logging.Priority.WARN
import eu.darken.bluemusic.common.debug.logging.log
import eu.darken.bluemusic.common.debug.logging.logTag

/** Starts the first of [intents] that resolves, or shows a toast if none does. */
fun Context.startFirstOrToast(intents: List<Intent>) {
    for (intent in intents) {
        try {
            startActivity(intent)
            return
        } catch (e: ActivityNotFoundException) {
            log(TAG, WARN) { "No activity for $intent: $e" }
        } catch (e: SecurityException) {
            log(TAG, WARN) { "Not allowed to start $intent: $e" }
        }
    }
    Toast.makeText(this, R.string.general_error_no_compatible_app_found_msg, Toast.LENGTH_SHORT).show()
}

private val TAG = logTag("Permission", "StartFirstIntent")
