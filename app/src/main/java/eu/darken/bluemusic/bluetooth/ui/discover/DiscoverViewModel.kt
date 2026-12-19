package eu.darken.bluemusic.bluetooth.ui.discover

import dagger.hilt.android.lifecycle.HiltViewModel
import eu.darken.bluemusic.bluetooth.core.BluetoothRepo
import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.common.coroutine.DispatcherProvider
import eu.darken.bluemusic.common.debug.logging.log
import eu.darken.bluemusic.common.debug.logging.logTag
import eu.darken.bluemusic.common.flow.SingleEventFlow
import eu.darken.bluemusic.common.navigation.NavigationController
import eu.darken.bluemusic.common.ui.ViewModel4
import eu.darken.bluemusic.common.upgrade.UpgradeRepo
import eu.darken.bluemusic.common.upgrade.allowsProFeatures
import eu.darken.bluemusic.common.upgrade.isProForUi
import eu.darken.bluemusic.devices.core.DeviceLimits
import eu.darken.bluemusic.devices.core.DeviceRepo
import eu.darken.bluemusic.devices.core.NewDeviceCreator
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import javax.inject.Inject

@HiltViewModel
class DiscoverViewModel @Inject constructor(
    private val deviceRepo: DeviceRepo,
    private val bluetoothSource: BluetoothRepo,
    private val upgradeRepo: UpgradeRepo,
    private val dispatcherProvider: DispatcherProvider,
    private val navCtrl: NavigationController,
    private val deviceCreator: NewDeviceCreator,
) : ViewModel4(dispatcherProvider, logTag("Bluetooth", "Discover", "VM"), navCtrl) {

    val events = SingleEventFlow<DiscoverEvent>()

    val state = combine(
        bluetoothSource.state.filter { it.isReady },
        deviceRepo.devices,
        upgradeRepo.upgradeInfo,
    ) { bluetoothState, managed, upgradeInfo ->
        State(
            devices = bluetoothState.devices
                .filterNot { p -> managed.any { p.address == it.address } }
                .sortedWith(
                    compareBy(
                        { device ->
                            when (device.deviceType) {
                                SourceDevice.Type.PHONE_SPEAKER -> 0
                                SourceDevice.Type.HEADPHONES -> 1
                                SourceDevice.Type.HEADSET -> 2
                                else -> 3
                            }
                        },
                        { it.label }
                    )
                ),
            managedDeviceCount = managed.size,
            isProVersion = upgradeInfo.allowsProFeatures,
            freeDeviceLimit = DeviceLimits.FREE_DEVICE_LIMIT,
        )
    }.asStateFlow()

    data class State(
        val devices: List<SourceDevice> = emptyList(),
        val isLoading: Boolean = false,
        val isProVersion: Boolean = false,
        val managedDeviceCount: Int = 0,
        val freeDeviceLimit: Int = DeviceLimits.FREE_DEVICE_LIMIT,
        val error: String? = null,
        val showUpgradeDialog: Boolean = false,
        val shouldClose: Boolean = false
    )

    fun onDeviceSelected(device: SourceDevice) {
        log(tag) { "Device selected: $device" }
        launch {
            val currentState = state.filterNotNull().first()

            // Limit first so free users under the limit never pay the gate's wait; the gate itself
            // reads through isProForUi so a Pro user isn't blocked while billing is still settling.
            if (currentState.managedDeviceCount >= DeviceLimits.FREE_DEVICE_LIMIT && !upgradeRepo.isProForUi()) {
                events.emit(DiscoverEvent.RequiresUpgrade)
            } else {
                deviceCreator.createNewdevice(device.address)
                navCtrl.up()
            }
        }
    }

}
