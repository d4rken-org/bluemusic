package eu.darken.bluemusic.monitor.core.companion

import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import dagger.hilt.android.AndroidEntryPoint
import eu.darken.bluemusic.common.debug.logging.log
import eu.darken.bluemusic.common.debug.logging.logTag
import javax.inject.Inject

/**
 * Bound by the system while an associated device is present, see [CompanionAudioAccess]. Binding into a dead
 * process starts the app, whose MonitorControl then restarts the monitor if a connected device needs it.
 */
@AndroidEntryPoint
class BlueMusicCompanionService : CompanionDeviceService() {

    @Inject lateinit var companionAudioAccess: CompanionAudioAccess

    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        log(TAG) { "onDevicePresenceEvent(association=${event.associationId}, event=${event.event})" }
        companionAudioAccess.onPresenceChanged()
    }

    // API 33-35 only call these; Android 17 on a Pixel 9 Pro calls them as well as onDevicePresenceEvent.
    @Deprecated("Deprecated in Java")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        log(TAG) { "onDeviceAppeared(association=${associationInfo.id})" }
        companionAudioAccess.onPresenceChanged()
    }

    @Deprecated("Deprecated in Java")
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        log(TAG) { "onDeviceDisappeared(association=${associationInfo.id})" }
        companionAudioAccess.onPresenceChanged()
    }

    companion object {
        private val TAG = logTag("Monitor", "Companion", "Service")
    }
}
