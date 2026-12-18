package eu.darken.bluemusic.monitor.core.companion

import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.bluetooth.core.SourceDeviceWrapper
import eu.darken.bluemusic.common.permissions.PermissionHelper
import eu.darken.bluemusic.devices.core.DeviceAddr
import eu.darken.bluemusic.devices.core.ManagedDevice
import eu.darken.bluemusic.devices.core.database.DeviceConfigEntity
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class BackgroundAudioControlTest {

    private val airpods = "CC:22:FE:25:69:63"
    private val speaker = "self:speaker:main"

    private lateinit var access: CompanionAudioAccess
    private lateinit var permissionHelper: PermissionHelper
    private val linkStates = MutableStateFlow<Map<DeviceAddr, CompanionLinkState>>(emptyMap())

    @BeforeEach
    fun setup() {
        access = mockk {
            every { isAudioHardeningApplicable } returns true
            every { linkStates } returns this@BackgroundAudioControlTest.linkStates
        }
        permissionHelper = mockk { every { isIgnoringBatteryOptimizations() } returns false }
    }

    private fun device(address: String, type: SourceDevice.Type, lastConnected: Long = 1_000L) = ManagedDevice(
        isConnected = true,
        device = SourceDeviceWrapper(
            address = address,
            alias = address,
            name = address,
            deviceType = type,
            isConnected = true,
        ),
        config = DeviceConfigEntity(address = address, lastConnected = lastConnected),
    )

    private val control get() = BackgroundAudioControl(access, permissionHelper)

    @Test
    fun `android 17 - a connection that started unlinked stays uncontrolled after linking`() {
        val control = control
        linkStates.value = mapOf(airpods to CompanionLinkState.UNLINKED)
        control.canControlSession(device(airpods, SourceDevice.Type.HEADPHONES)) shouldBe false

        linkStates.value = mapOf(airpods to CompanionLinkState.LINKED)
        control.canControlSession(device(airpods, SourceDevice.Type.HEADPHONES)) shouldBe false

        control.canControlSession(device(airpods, SourceDevice.Type.HEADPHONES, lastConnected = 2_000L)) shouldBe true
    }

    @Test
    fun `android 17 - losing control mid-connection counts immediately`() {
        val control = control
        linkStates.value = mapOf(airpods to CompanionLinkState.LINKED)
        control.canControlSession(device(airpods, SourceDevice.Type.HEADPHONES)) shouldBe true

        linkStates.value = mapOf(airpods to CompanionLinkState.UNLINKED)
        control.canControlSession(device(airpods, SourceDevice.Type.HEADPHONES)) shouldBe false
    }

    @Test
    fun `below android 17 everything is controllable`() {
        every { access.isAudioHardeningApplicable } returns false

        control.canControl(device(airpods, SourceDevice.Type.HEADPHONES)) shouldBe true
        control.canControl(device(speaker, SourceDevice.Type.PHONE_SPEAKER)) shouldBe true
    }

    @Test
    fun `android 17 - a linked device is controllable, an unlinked one isn't`() {
        linkStates.value = mapOf(airpods to CompanionLinkState.LINKED)
        control.canControl(device(airpods, SourceDevice.Type.HEADPHONES)) shouldBe true

        linkStates.value = mapOf(airpods to CompanionLinkState.UNLINKED)
        control.canControl(device(airpods, SourceDevice.Type.HEADPHONES)) shouldBe false

        linkStates.value = mapOf(airpods to CompanionLinkState.OBSERVE_FAILED)
        control.canControl(device(airpods, SourceDevice.Type.HEADPHONES)) shouldBe false
    }

    @Test
    fun `android 17 - unknown link state is not controllable`() {
        control.canControl(device(airpods, SourceDevice.Type.HEADPHONES)) shouldBe false
    }

    @Test
    fun `android 17 - the speaker needs the battery exemption`() {
        control.canControl(device(speaker, SourceDevice.Type.PHONE_SPEAKER)) shouldBe false

        every { permissionHelper.isIgnoringBatteryOptimizations() } returns true
        control.canControl(device(speaker, SourceDevice.Type.PHONE_SPEAKER)) shouldBe true
    }

    @Test
    fun `android 17 - the battery exemption also covers unlinked devices`() {
        every { permissionHelper.isIgnoringBatteryOptimizations() } returns true

        control.canControl(device(airpods, SourceDevice.Type.HEADPHONES)) shouldBe true
    }
}
