package eu.darken.bluemusic.monitor.ui

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.darken.bluemusic.R
import eu.darken.bluemusic.common.PendingIntentCompat
import eu.darken.bluemusic.common.debug.logging.Logging.Priority.VERBOSE
import eu.darken.bluemusic.common.debug.logging.Logging.Priority.WARN
import eu.darken.bluemusic.common.debug.logging.log
import eu.darken.bluemusic.common.debug.logging.logTag
import eu.darken.bluemusic.common.hasApiLevel
import eu.darken.bluemusic.devices.core.DeviceAddr
import eu.darken.bluemusic.main.ui.MainActivity
import javax.inject.Inject
import javax.inject.Singleton

/** One notification per connected device that needs a companion link for background volume. */
@Singleton
class AudioAccessNotifications @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val notificationManager: NotificationManager,
) {

    /** Returns whether the notification was posted. */
    fun showLinkNeeded(address: DeviceAddr, label: String): Boolean {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            log(TAG, WARN) { "$address needs a link, but notifications are disabled." }
            return false
        }
        ensureNotificationChannel()

        val openIntent = Intent(context, MainActivity::class.java)
        val openPi = PendingIntent.getActivity(
            context,
            PI_REQUEST_CODE,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntentCompat.FLAG_IMMUTABLE,
        )
        val message = context.getString(R.string.companion_link_notification_message)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(context.getString(R.string.companion_link_notification_title, label))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .build()

        log(TAG, WARN) { "Notifying that $address needs a link for background volume" }
        notificationManager.notify(address, NOTIFICATION_ID, notification)
        return true
    }

    fun clearLinkNeeded(address: DeviceAddr) {
        log(TAG, VERBOSE) { "Clearing link notification for $address" }
        notificationManager.cancel(address, NOTIFICATION_ID)
    }

    @SuppressLint("NewApi")
    private fun ensureNotificationChannel() {
        if (!hasApiLevel(Build.VERSION_CODES.O)) return
        notificationManager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.label_notification_channel_setup),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
        )
    }

    companion object {
        private val TAG = logTag("Monitor", "AudioAccess", "Notifications")

        // see BlockedActionNotifications
        private const val CHANNEL_ID = "notification.channel.setup"

        // Tagged per device address; other ids: see MonitorNotifications, BlockedActionNotifications
        private const val NOTIFICATION_ID = 3
        private const val PI_REQUEST_CODE = 3
    }
}
