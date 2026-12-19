package eu.darken.bluemusic.monitor.core.companion

import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.bluetooth.core.SourceDeviceWrapper
import eu.darken.bluemusic.devices.core.ManagedDevice
import eu.darken.bluemusic.devices.core.database.DeviceConfigEntity
import eu.darken.bluemusic.monitor.ui.AudioAccessNotifications
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import testhelpers.coroutine.TestDispatcherProvider

class AudioAccessGuardTest {

    private val airpods = "CC:22:FE:25:69:63"
    private val car = "00:0A:9B:82:A0:FB"
    private val speaker = "self:speaker:main"

    private lateinit var notifications: AudioAccessNotifications
    private lateinit var audioControl: BackgroundAudioControl
    private lateinit var guard: AudioAccessGuard

    @BeforeEach
    fun setup() {
        notifications = mockk(relaxed = true) { every { showLinkNeeded(any(), any()) } returns true }
        audioControl = mockk {
            every { canControl(any()) } returns false
            every { canControlSession(any()) } returns false
        }
        guard = AudioAccessGuard(
            appScope = TestScope(),
            dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher()),
            companionAudioAccess = mockk(relaxed = true),
            deviceRepo = mockk(relaxed = true),
            devicesSettings = mockk(relaxed = true),
            backgroundAudioControl = audioControl,
            notifications = notifications,
        )
    }

    @Test
    fun `an unlinked device BlueMusic can still control (battery exemption) is not notified`() {
        every { audioControl.canControl(any()) } returns true

        guard.reconcile(listOf(device(airpods)), mapOf(airpods to CompanionLinkState.UNLINKED), true)

        verify(exactly = 0) { notifications.showLinkNeeded(any(), any()) }
    }

    private fun device(
        address: String,
        type: SourceDevice.Type = SourceDevice.Type.HEADPHONES,
        connected: Boolean = true,
        lastConnected: Long = 1_000L,
    ) = ManagedDevice(
        isConnected = connected,
        device = SourceDeviceWrapper(
            address = address,
            alias = "Device $address",
            name = "Device $address",
            deviceType = type,
            isConnected = connected,
        ),
        config = DeviceConfigEntity(address = address, lastConnected = lastConnected),
    )

    @Test
    fun `a connected unlinked device is notified once per connection`() {
        val states = mapOf(airpods to CompanionLinkState.UNLINKED)

        guard.reconcile(listOf(device(airpods)), states, isMonitoringEnabled = true)
        guard.reconcile(listOf(device(airpods)), states, isMonitoringEnabled = true)
        verify(exactly = 1) { notifications.showLinkNeeded(airpods, any()) }

        guard.reconcile(listOf(device(airpods, lastConnected = 2_000L)), states, isMonitoringEnabled = true)
        verify(exactly = 2) { notifications.showLinkNeeded(airpods, any()) }
    }

    @Test
    fun `linked, disconnected and speaker devices are not notified`() {
        guard.reconcile(
            listOf(
                device(airpods),
                device(car, connected = false),
                device(speaker, type = SourceDevice.Type.PHONE_SPEAKER),
            ),
            mapOf(airpods to CompanionLinkState.LINKED, car to CompanionLinkState.UNLINKED),
            isMonitoringEnabled = true,
        )

        verify(exactly = 0) { notifications.showLinkNeeded(any(), any()) }
    }

    @Test
    fun `nothing is notified while monitoring is off`() {
        guard.reconcile(listOf(device(airpods)), mapOf(airpods to CompanionLinkState.UNLINKED), false)

        verify(exactly = 0) { notifications.showLinkNeeded(any(), any()) }
    }

    @Test
    fun `a failed post is retried on the next update`() {
        every { notifications.showLinkNeeded(any(), any()) } returns false
        val states = mapOf(airpods to CompanionLinkState.UNLINKED)

        guard.reconcile(listOf(device(airpods)), states, isMonitoringEnabled = true)
        guard.reconcile(listOf(device(airpods)), states, isMonitoringEnabled = true)

        verify(exactly = 2) { notifications.showLinkNeeded(airpods, any()) }
    }

    @Test
    fun `granting the battery exemption clears the notification`() {
        val states = mapOf(airpods to CompanionLinkState.UNLINKED)
        guard.reconcile(listOf(device(airpods)), states, isMonitoringEnabled = true)

        every { audioControl.canControl(any()) } returns true
        guard.reconcile(listOf(device(airpods)), states, isMonitoringEnabled = true)

        verify(exactly = 1) { notifications.clearLinkNeeded(airpods) }
    }

    @Test
    fun `every active device's connection is pinned for the disconnect save`() {
        guard.reconcile(
            listOf(device(airpods), device(car, connected = false), device(speaker, SourceDevice.Type.PHONE_SPEAKER)),
            emptyMap(),
            isMonitoringEnabled = true,
        )

        verify { audioControl.canControlSession(match { it.address == airpods }) }
        verify { audioControl.canControlSession(match { it.address == speaker }) }
        verify(exactly = 0) { audioControl.canControlSession(match { it.address == car }) }
    }

    @Test
    fun `linking clears the notification`() {
        guard.reconcile(listOf(device(airpods)), mapOf(airpods to CompanionLinkState.UNLINKED), true)
        guard.reconcile(listOf(device(airpods)), mapOf(airpods to CompanionLinkState.LINKED), true)

        verify(exactly = 1) { notifications.clearLinkNeeded(airpods) }
    }

    @Test
    fun `deleting the device clears its notification`() {
        guard.reconcile(listOf(device(airpods)), mapOf(airpods to CompanionLinkState.UNLINKED), true)
        guard.reconcile(emptyList(), emptyMap(), true)

        verify(exactly = 1) { notifications.clearLinkNeeded(airpods) }
    }

    @Test
    fun `a linked device's notification is cleared once, not on every update`() {
        // Covers a notification posted before a process restart.
        val states = mapOf(airpods to CompanionLinkState.LINKED)

        guard.reconcile(listOf(device(airpods)), states, isMonitoringEnabled = true)
        guard.reconcile(listOf(device(airpods)), states, isMonitoringEnabled = true)

        verify(exactly = 1) { notifications.clearLinkNeeded(airpods) }
    }

    @Test
    fun `an unlinked device is notified once a linked device leaves and takes the exemption along`() {
        val states = mapOf(airpods to CompanionLinkState.LINKED, car to CompanionLinkState.UNLINKED)
        every { audioControl.canControl(any()) } returns true

        guard.reconcile(listOf(device(airpods), device(car)), states, isMonitoringEnabled = true)
        verify(exactly = 0) { notifications.showLinkNeeded(any(), any()) }

        every { audioControl.canControl(any()) } returns false
        guard.reconcile(listOf(device(airpods, connected = false), device(car)), states, isMonitoringEnabled = true)

        verify(exactly = 1) { notifications.showLinkNeeded(car, any()) }
    }
}
