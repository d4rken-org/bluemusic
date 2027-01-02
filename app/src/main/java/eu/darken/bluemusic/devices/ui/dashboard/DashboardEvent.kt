package eu.darken.bluemusic.devices.ui.dashboard

import android.content.Intent
import eu.darken.bluemusic.common.permissions.RuntimePermission
import eu.darken.bluemusic.monitor.core.companion.LinkRequest

sealed interface DashboardEvent {
    data class RequestPermission(val permission: RuntimePermission) : DashboardEvent
    data class OpenSettings(val intents: List<Intent>) : DashboardEvent
    data object OpenOverlaySettings : DashboardEvent
    data class LaunchCompanionConsent(val consent: LinkRequest.Consent) : DashboardEvent
    data object CompanionLinkFailed : DashboardEvent
}
