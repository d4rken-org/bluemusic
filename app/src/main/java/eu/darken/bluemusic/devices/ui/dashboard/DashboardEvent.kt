package eu.darken.bluemusic.devices.ui.dashboard

import eu.darken.bluemusic.monitor.core.companion.LinkRequest

sealed interface DashboardEvent {
    data class RequestPermission(val permission: String) : DashboardEvent
    data class LaunchCompanionConsent(val consent: LinkRequest.Consent) : DashboardEvent
    data object CompanionLinkFailed : DashboardEvent
}
