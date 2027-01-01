package eu.darken.bluemusic.bluetooth.core

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.os.Looper
import android.os.ParcelUuid
import androidx.test.core.app.ApplicationProvider
import eu.darken.bluemusic.bluetooth.core.speaker.FakeSpeakerDevice
import eu.darken.bluemusic.bluetooth.core.speaker.SpeakerDeviceProvider
import eu.darken.bluemusic.common.permissions.PermissionHelper
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import testhelpers.TestApplication
import testhelpers.coroutine.TestDispatcherProvider

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = TestApplication::class)
class BluetoothRepoBondReadTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val adapter: BluetoothAdapter = BluetoothAdapter.getDefaultAdapter()
    private var hasPermission = true
    private val permissionHelper = mockk<PermissionHelper>().apply {
        every { hasBluetoothPermission() } answers { hasPermission }
    }

    private val headphones = "AA:BB:CC:DD:EE:01"
    private val healthDevice = "AA:BB:CC:DD:EE:02"

    init {
        shadowOf(context).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val health = adapter.getRemoteDevice(healthDevice).also {
            shadowOf(it).setUuids(arrayOf(ParcelUuid.fromString("00001400-0000-1000-8000-00805F9B34FB")))
        }
        shadowOf(adapter).setBondedDevices(setOf(adapter.getRemoteDevice(headphones), health))
    }

    private fun setBluetooth(enabled: Boolean) {
        shadowOf(adapter).setEnabled(enabled)
        context.sendBroadcast(
            Intent(BluetoothAdapter.ACTION_STATE_CHANGED).putExtra(
                BluetoothAdapter.EXTRA_STATE,
                if (enabled) BluetoothAdapter.STATE_ON else BluetoothAdapter.STATE_OFF,
            )
        )
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun sendBondStateChanged() {
        context.sendBroadcast(Intent(BluetoothDevice.ACTION_BOND_STATE_CHANGED))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun TestScope.collectStates(): List<BluetoothRepo.State> {
        val repo = BluetoothRepo(
            context = context,
            appScope = backgroundScope,
            dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler)),
            bluetoothManager = mockk(relaxed = true),
            speakerDeviceProvider = SpeakerDeviceProvider(context),
            permissionHelper = permissionHelper,
        )
        val states = mutableListOf<BluetoothRepo.State>()
        backgroundScope.launch { repo.state.collect { states.add(it) } }
        runCurrent()
        return states
    }

    @Test
    fun `a successful read carries every bonded address, health devices included`() =
        runTest(UnconfinedTestDispatcher()) {
            setBluetooth(true)

            val state = collectStates().last()

            state.bondedAddresses shouldBe setOf(headphones, healthDevice)
            state.devices.map { it.address }.toSet() shouldBe setOf(headphones, FakeSpeakerDevice.ADDRESS)
        }

    @Test
    fun `turning bluetooth off clears the bond read`() = runTest(UnconfinedTestDispatcher()) {
        setBluetooth(true)
        val states = collectStates()
        states.last().bondedAddresses shouldBe setOf(headphones, healthDevice)

        setBluetooth(false)
        runCurrent()

        states.last().isEnabled shouldBe false
        states.last().bondedAddresses shouldBe null
    }

    @Test
    fun `a failed read is not loaded until a retry succeeds`() = runTest(UnconfinedTestDispatcher()) {
        setBluetooth(true)
        hasPermission = false
        val states = collectStates()

        states.last().bondedAddresses shouldBe null
        states.last().devices.map { it.address } shouldBe listOf(FakeSpeakerDevice.ADDRESS)

        hasPermission = true
        advanceTimeBy(3_500)

        states.last().bondedAddresses shouldBe setOf(headphones, healthDevice)
    }

    @Test
    fun `a read while the adapter turns off does not count`() = runTest(UnconfinedTestDispatcher()) {
        setBluetooth(true)
        val states = collectStates()
        states.last().bondedAddresses shouldBe setOf(headphones, healthDevice)

        // The adapter is turning off, but its state broadcast hasn't arrived yet.
        shadowOf(adapter).setState(BluetoothAdapter.STATE_TURNING_OFF)
        shadowOf(adapter).setBondedDevices(emptySet())
        sendBondStateChanged()
        runCurrent()

        states.last().isEnabled shouldBe true
        states.last().bondedAddresses shouldBe null
    }

    @Test
    fun `a read failing after a successful one clears the bond read`() = runTest(UnconfinedTestDispatcher()) {
        setBluetooth(true)
        val states = collectStates()
        states.last().bondedAddresses shouldBe setOf(headphones, healthDevice)

        // The platform answers null instead of a set, the read throws.
        shadowOf(adapter).setBondedDevices(null)
        sendBondStateChanged()
        runCurrent()

        states.last().isEnabled shouldBe true
        states.last().bondedAddresses shouldBe null
    }
}
