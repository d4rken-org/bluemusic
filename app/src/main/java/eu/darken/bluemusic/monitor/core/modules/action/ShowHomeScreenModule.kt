package eu.darken.bluemusic.monitor.core.modules.action

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import eu.darken.bluemusic.common.apps.AppRepo
import eu.darken.bluemusic.common.debug.logging.log
import eu.darken.bluemusic.common.debug.logging.logTag
import eu.darken.bluemusic.common.upgrade.UpgradeRepo
import eu.darken.bluemusic.common.upgrade.allowsProAction
import eu.darken.bluemusic.monitor.core.BackgroundActivityGuard
import eu.darken.bluemusic.monitor.core.modules.ConnectionModule
import eu.darken.bluemusic.monitor.core.modules.DeviceEvent
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ShowHomeScreenModule @Inject internal constructor(
    private val appRepo: AppRepo,
    private val backgroundActivityGuard: BackgroundActivityGuard,
    private val upgradeRepo: UpgradeRepo,
) : ConnectionModule {

    override val tag: String
        get() = TAG

    override val priority: Int = 100

    private fun isApplicable(event: DeviceEvent): Boolean =
        event is DeviceEvent.Connected && event.device.showHomeScreen

    override fun appliesTo(event: DeviceEvent): Boolean = isApplicable(event)

    override suspend fun handle(event: DeviceEvent) {
        if (!isApplicable(event)) return
        if (!upgradeRepo.allowsProAction()) {
            log(TAG) { "Skipping home screen - requires Pro version" }
            return
        }
        val device = event.device

        if (!backgroundActivityGuard.canStartActivityOrNotify("show home screen (${device.label})")) return

        log(TAG) { "Showing home screen for device: ${device.label}" }
        appRepo.goToHomeScreen()
    }

    @Module @InstallIn(SingletonComponent::class)
    abstract class Mod {
        @Binds @IntoSet abstract fun bind(entry: ShowHomeScreenModule): ConnectionModule
    }

    companion object {
        private val TAG = logTag("Monitor", "ShowHomeScreen", "Module")
    }
}
