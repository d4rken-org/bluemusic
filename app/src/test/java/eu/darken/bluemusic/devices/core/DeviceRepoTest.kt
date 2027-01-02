package eu.darken.bluemusic.devices.core

import eu.darken.bluemusic.bluetooth.core.BluetoothRepo
import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.bluetooth.core.SourceDeviceWrapper
import eu.darken.bluemusic.bluetooth.core.speaker.FakeSpeakerDevice
import eu.darken.bluemusic.common.BuildWrap
import eu.darken.bluemusic.devices.core.database.DeviceConfigDao
import eu.darken.bluemusic.devices.core.database.DeviceConfigEntity
import eu.darken.bluemusic.devices.core.database.DeviceDatabase
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import testhelpers.coroutine.TestDispatcherProvider
import testhelpers.upgrade.FakeUpgradeInfo
import testhelpers.upgrade.fakeUpgradeInfos
import testhelpers.upgrade.mockUpgradeRepo

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceRepoTest {

    private val address = "AA:BB:CC:DD:EE:FF"

    private class FakeDao : DeviceConfigDao {
        val table = MutableStateFlow<Map<String, DeviceConfigEntity>>(emptyMap())
        override fun getAllDevices(): Flow<List<DeviceConfigEntity>> = table.map { it.values.toList() }
        override suspend fun getAllDevicesOnce(): List<DeviceConfigEntity> = table.value.values.toList()
        /** When set, the next getDevice pauses here after reading the row. */
        var afterRead: CompletableDeferred<Unit>? = null

        override suspend fun getDevice(address: String): DeviceConfigEntity? {
            val row = table.value[address]
            afterRead?.let { gate ->
                afterRead = null
                gate.await()
            }
            return row
        }
        override fun observeDevice(address: String): Flow<DeviceConfigEntity?> = table.map { it[address] }
        override suspend fun updateDevice(device: DeviceConfigEntity) {
            table.value = table.value + (device.address to device)
        }

        override suspend fun deleteDevice(device: DeviceConfigEntity) = deleteByAddress(device.address)
        override suspend fun deleteByAddress(address: String) {
            table.value = table.value - address
        }

        override suspend fun updateLastConnected(address: String, timestamp: Long) = Unit
    }

    private val dao = FakeDao()
    private val bluetoothRepo = mockk<BluetoothRepo>(relaxed = true)

    @AfterEach
    fun teardown() {
        unmockkObject(BuildWrap.VERSION)
    }

    private fun fakeSdk(level: Int) {
        mockkObject(BuildWrap.VERSION)
        every { BuildWrap.VERSION.SDK_INT } returns level
        every { BuildWrap.VERSION.CODENAME } returns "REL"
    }

    private fun sourceDevice(addr: String) = SourceDeviceWrapper(
        address = addr,
        alias = "Headphones",
        name = "Headphones",
        deviceType = SourceDevice.Type.HEADPHONES,
        isConnected = true,
    )

    private fun btState(
        devices: Set<String> = setOf(address),
        bondedAddresses: Set<String>? = devices,
        isEnabled: Boolean = true,
        hasPermission: Boolean = true,
    ) = BluetoothRepo.State(
        isEnabled = isEnabled,
        hasPermission = hasPermission,
        devices = devices.map { sourceDevice(it) }.toSet(),
        bondedAddresses = bondedAddresses,
    )

    private fun TestScope.repo(
        state: MutableStateFlow<BluetoothRepo.State> = MutableStateFlow(btState(bondedAddresses = null)),
    ): DeviceRepo {
        val database = mockk<DeviceDatabase>().apply { every { devices } returns dao }
        every { bluetoothRepo.state } returns state
        return DeviceRepo(
            appScope = backgroundScope,
            deviceDatabase = database,
            bluetoothRepo = bluetoothRepo,
            dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler)),
            upgradeRepo = mockUpgradeRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = true))),
        )
    }

    @Test
    fun `an update for a missing device doesn't create it`() = runTest(UnconfinedTestDispatcher()) {
        val repo = repo()

        repo.updateDevice(address) { it.copy(musicVolume = 0.5f) }

        dao.table.value shouldBe emptyMap()
    }

    @Test
    fun `an update queued behind a delete doesn't bring the device back`() = runTest(UnconfinedTestDispatcher()) {
        dao.updateDevice(DeviceConfigEntity(address = address, musicVolume = 0.3f))
        val repo = repo()

        repo.deleteDevice(address)
        repo.updateDevice(address) { it.copy(musicVolume = 0.5f) }

        dao.table.value shouldBe emptyMap()
    }

    @Test
    fun `a delete waits for an update that already read the row`() = runTest(UnconfinedTestDispatcher()) {
        dao.updateDevice(DeviceConfigEntity(address = address, musicVolume = 0.3f))
        val repo = repo()
        val gate = CompletableDeferred<Unit>()
        dao.afterRead = gate

        val update = launch { repo.updateDevice(address) { it.copy(musicVolume = 0.5f) } }
        val delete = launch { repo.deleteDevice(address) }
        runCurrent()
        gate.complete(Unit)
        joinAll(update, delete)

        dao.table.value shouldBe emptyMap()
    }

    @Test
    fun `an update of an existing device is stored`() = runTest(UnconfinedTestDispatcher()) {
        dao.updateDevice(DeviceConfigEntity(address = address, musicVolume = 0.3f))
        val repo = repo()

        repo.updateDevice(address) { it.copy(musicVolume = 0.5f) }

        dao.table.value[address]?.musicVolume shouldBe 0.5f
    }

    @Test
    fun `android 12+ - rename stores a BlueMusic label and leaves the system alias alone`() =
        runTest(UnconfinedTestDispatcher()) {
            fakeSdk(37)
            dao.updateDevice(DeviceConfigEntity(address = address))
            val repo = repo()

            repo.renameDevice(address, "Running buds")

            dao.table.value[address]?.customName shouldBe "Running buds"
            verify(exactly = 0) { bluetoothRepo.renameDevice(any(), any()) }
        }

    private val gone = "11:22:33:44:55:66"

    private suspend fun storeBoth() {
        dao.updateDevice(DeviceConfigEntity(address = address))
        dao.updateDevice(DeviceConfigEntity(address = gone, customName = "Car"))
    }

    @Test
    fun `a stored config missing from a successful bond read is unpaired`() = runTest(UnconfinedTestDispatcher()) {
        storeBoth()
        val snapshot = repo(MutableStateFlow(btState())).snapshots.first()

        snapshot.devices.map { it.address } shouldBe listOf(address)
        snapshot.unpaired.map { it.address } shouldBe listOf(gone)
    }

    @Test
    fun `an empty bond read lists every stored config as unpaired`() = runTest(UnconfinedTestDispatcher()) {
        storeBoth()
        val snapshot = repo(MutableStateFlow(btState(devices = emptySet()))).snapshots.first()

        snapshot.devices shouldBe emptyList()
        snapshot.unpaired.map { it.address }.toSet() shouldBe setOf(address, gone)
    }

    @Test
    fun `nothing is unpaired while the bond read is not loaded`() = runTest(UnconfinedTestDispatcher()) {
        storeBoth()
        val snapshot = repo(MutableStateFlow(btState(devices = emptySet(), bondedAddresses = null))).snapshots.first()

        snapshot.unpaired shouldBe emptyList()
    }

    @Test
    fun `nothing is unpaired while bluetooth is off`() = runTest(UnconfinedTestDispatcher()) {
        storeBoth()
        val state = btState(devices = emptySet(), bondedAddresses = emptySet(), isEnabled = false)
        val snapshot = repo(MutableStateFlow(state)).snapshots.first()

        snapshot.unpaired shouldBe emptyList()
    }

    @Test
    fun `nothing is unpaired without bluetooth permission`() = runTest(UnconfinedTestDispatcher()) {
        storeBoth()
        val state = btState(devices = emptySet(), bondedAddresses = emptySet(), hasPermission = false)
        val snapshot = repo(MutableStateFlow(state)).snapshots.first()

        snapshot.unpaired shouldBe emptyList()
    }

    @Test
    fun `a bonded device the health filter excludes is not unpaired`() = runTest(UnconfinedTestDispatcher()) {
        storeBoth()
        val state = btState(devices = setOf(address), bondedAddresses = setOf(address, gone))
        val snapshot = repo(MutableStateFlow(state)).snapshots.first()

        snapshot.devices.map { it.address } shouldBe listOf(address)
        snapshot.unpaired shouldBe emptyList()
    }

    @Test
    fun `the speaker is never unpaired`() = runTest(UnconfinedTestDispatcher()) {
        dao.updateDevice(DeviceConfigEntity(address = FakeSpeakerDevice.ADDRESS))
        val snapshot = repo(MutableStateFlow(btState(devices = emptySet()))).snapshots.first()

        snapshot.unpaired shouldBe emptyList()
    }

    @Test
    fun `a config paired again moves to devices in the same emission`() = runTest(UnconfinedTestDispatcher()) {
        storeBoth()
        val state = MutableStateFlow(btState())
        val repo = repo(state)
        val emitted = mutableListOf<DeviceRepo.DevicesSnapshot>()
        backgroundScope.launch { repo.snapshots.collect { emitted.add(it) } }

        state.value = btState(devices = setOf(address, gone))

        emitted.forEach { snapshot ->
            val paired = snapshot.devices.map { it.address }.toSet()
            snapshot.unpaired.none { it.address in paired } shouldBe true
        }
        emitted.last().devices.map { it.address }.toSet() shouldBe setOf(address, gone)
        emitted.last().unpaired shouldBe emptyList()
    }

    @Test
    fun `stored configs count even when bluetooth can't list their devices`() = runTest(UnconfinedTestDispatcher()) {
        storeBoth()
        val offState = btState(devices = emptySet(), bondedAddresses = null, isEnabled = false)
        repo(MutableStateFlow(offState)).snapshots.first().let { snapshot ->
            snapshot.devices shouldBe emptyList()
            snapshot.unpaired shouldBe emptyList()
            snapshot.hasStoredConfigs shouldBe true
        }
    }

    @Test
    fun `stored configs count without bluetooth permission`() = runTest(UnconfinedTestDispatcher()) {
        storeBoth()
        val noPermission = btState(devices = emptySet(), bondedAddresses = null, hasPermission = false)

        repo(MutableStateFlow(noPermission)).snapshots.first().hasStoredConfigs shouldBe true
    }

    @Test
    fun `no stored configs means none are reported`() = runTest(UnconfinedTestDispatcher()) {
        repo(MutableStateFlow(btState())).snapshots.first().hasStoredConfigs shouldBe false
    }

    @Test
    fun `a bond read counts as successful once it lists bonded addresses`() = runTest(UnconfinedTestDispatcher()) {
        storeBoth()
        val notLoaded = btState(devices = emptySet(), bondedAddresses = null)
        val loaded = btState(devices = emptySet(), bondedAddresses = setOf(address))

        repo(MutableStateFlow(notLoaded)).snapshots.first().hasSuccessfulBondRead shouldBe false
        repo(MutableStateFlow(loaded)).snapshots.first().hasSuccessfulBondRead shouldBe true
    }

    @Test
    fun `deleting an unpaired config removes it`() = runTest(UnconfinedTestDispatcher()) {
        storeBoth()
        val repo = repo(MutableStateFlow(btState()))

        repo.deleteDevice(gone)

        repo.snapshots.first().unpaired shouldBe emptyList()
        dao.table.value.keys shouldBe setOf(address)
    }
}
