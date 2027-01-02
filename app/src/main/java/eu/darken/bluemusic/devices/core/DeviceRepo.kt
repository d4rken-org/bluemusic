package eu.darken.bluemusic.devices.core

import android.annotation.SuppressLint
import eu.darken.bluemusic.bluetooth.core.BluetoothRepo
import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.bluetooth.core.speaker.FakeSpeakerDevice
import eu.darken.bluemusic.common.coroutine.AppScope
import eu.darken.bluemusic.common.coroutine.DispatcherProvider
import eu.darken.bluemusic.common.debug.logging.Logging.Priority.INFO
import eu.darken.bluemusic.common.debug.logging.Logging.Priority.VERBOSE
import eu.darken.bluemusic.common.debug.logging.log
import eu.darken.bluemusic.common.debug.logging.logTag
import eu.darken.bluemusic.common.flow.replayingShare
import eu.darken.bluemusic.common.hasApiLevel
import eu.darken.bluemusic.common.upgrade.UpgradeRepo
import eu.darken.bluemusic.devices.core.database.DeviceConfigEntity
import eu.darken.bluemusic.devices.core.database.DeviceDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DeviceRepo @Inject constructor(
    @AppScope private val appScope: CoroutineScope,
    private val deviceDatabase: DeviceDatabase,
    private val bluetoothRepo: BluetoothRepo,
    private val dispatcherProvider: DispatcherProvider,
    upgradeRepo: UpgradeRepo,
) {

    private val deviceMutexes = ConcurrentHashMap<DeviceAddr, Mutex>()

    private fun mutexFor(address: DeviceAddr): Mutex = deviceMutexes.getOrPut(address) { Mutex() }

    /**
     * [devices] plus whether the Pro answer they were built from is settled or Pro, and the stored configs of
     * devices that a successful bond read no longer lists, from the same generation as [devices].
     * [hasStoredConfigs] is true while any config is stored, whether or not Bluetooth can list its device,
     * and [hasSuccessfulBondRead] once a bond read has succeeded.
     */
    internal data class DevicesSnapshot(
        val devices: List<ManagedDevice>,
        val isProSettled: Boolean,
        val unpaired: List<DeviceConfigEntity> = emptyList(),
        val hasStoredConfigs: Boolean = false,
        val hasSuccessfulBondRead: Boolean = false,
    )

    // Without Pro, Pro features read as their free defaults; getConfig and updateDevice use the stored config.
    internal val snapshots: Flow<DevicesSnapshot> = combine(
        bluetoothRepo.state,
        flow { emitAll(deviceDatabase.devices.getAllDevices()) },
        upgradeRepo.upgradeInfo.map { it.isPro to (it.isSettled || it.isPro) }.distinctUntilChanged(),
    ) { btState, stored, (proAllowed, proSettled) ->
        val managed = if (proAllowed) stored else stored.map { it.withoutProFeatures() }
        val pairedMap = btState.devices.associateBy { it.address }
        val mappings = managed
            .mapNotNull { config ->
                val paired = pairedMap[config.address] ?: return@mapNotNull null
                config to paired
            }

        mappings.map { (config, paired) ->
            ManagedDevice(
                device = paired,
                isConnected = when (paired.deviceType) {
                    SourceDevice.Type.PHONE_SPEAKER -> mappings
                        .filter { it.second.address != config.address }
                        .none { it.second.isConnected }

                    else -> paired.isConnected
                },
                config = config
            )
        }.sortedByDescending { it.isActive }.let {
            DevicesSnapshot(
                devices = it,
                isProSettled = proSettled,
                unpaired = btState.unpairedOf(stored),
                hasStoredConfigs = stored.isNotEmpty(),
                hasSuccessfulBondRead = btState.bondedAddresses != null,
            )
        }
    }.replayingShare(appScope + dispatcherProvider.IO)

    // Only a successful bond read can tell a config's device is gone; anything else lists none.
    private fun BluetoothRepo.State.unpairedOf(stored: List<DeviceConfigEntity>): List<DeviceConfigEntity> {
        if (!isEnabled || !hasPermission) return emptyList()
        val bonded = bondedAddresses ?: return emptyList()
        return stored
            .filter { it.address !in bonded && it.address != FakeSpeakerDevice.ADDRESS }
            .sortedByDescending { it.lastConnected }
    }

    val devices: Flow<List<ManagedDevice>> = snapshots.map { it.devices }

    @SuppressLint("MissingPermission")
    suspend fun renameDevice(address: DeviceAddr, newName: String?) {
        log(TAG) { "renameDevice: Setting alias for $address to $newName" }
        val targetDevice = getDevice(address) ?: return

        var systemAliasSuccess = false
        // From API 31 setting the system alias needs a companion association; a rename stays a BlueMusic label.
        if (newName != null && targetDevice.type != SourceDevice.Type.PHONE_SPEAKER && !hasApiLevel(31)) {
            systemAliasSuccess = bluetoothRepo.renameDevice(address, newName)
        }
        log(TAG) { "renameDevice: systemAliasSuccess=$systemAliasSuccess" }

        updateDevice(address) { oldConfig ->
            oldConfig.copy(customName = if (systemAliasSuccess) null else newName)
        }
    }

    suspend fun updateDevice(address: DeviceAddr, update: (DeviceConfigEntity) -> DeviceConfigEntity) {
        mutexFor(address).withLock {
            withContext(dispatcherProvider.IO) {
                // Creating is createDeviceIfAbsent's job. An update that arrives after a delete (a queued
                // config save, a disconnect save) must not bring the device back.
                val before = deviceDatabase.devices.getDevice(address)
                if (before == null) {
                    log(TAG, INFO) { "Device not found for update, not creating it: $address" }
                    return@withContext
                }

                val updated = update(before)
                deviceDatabase.devices.updateDevice(updated)

                if (before != updated) {
                    log(TAG) { "Updated device config $address, before: $before" }
                } else {
                    log(TAG, VERBOSE) { "Device config unchanged: $address" }
                }
            }
        }
    }

    suspend fun createDeviceIfAbsent(address: DeviceAddr, create: () -> DeviceConfigEntity): Boolean =
        mutexFor(address).withLock {
            withContext(dispatcherProvider.IO) {
                val existing = deviceDatabase.devices.getDevice(address)
                if (existing != null) {
                    log(TAG) { "createDeviceIfAbsent: config already exists for $address, keeping it" }
                    return@withContext false
                }

                val config = create()
                deviceDatabase.devices.updateDevice(config)
                log(TAG, INFO) { "New device config: $config" }
                true
            }
        }

    suspend fun getConfig(address: DeviceAddr): DeviceConfigEntity? = withContext(dispatcherProvider.IO) {
        deviceDatabase.devices.getDevice(address)
    }

    suspend fun isManaged(address: DeviceAddr): Boolean =
        deviceDatabase.devices.getDevice(address) != null

    suspend fun deleteDevice(address: DeviceAddr) {
        mutexFor(address).withLock {
            withContext(dispatcherProvider.IO) {
                deviceDatabase.devices.deleteByAddress(address)
                log(TAG) { "Deleted device config: $address" }
            }
        }
    }

    companion object {
        private val TAG = logTag("Devices", "Repo")
    }
}
