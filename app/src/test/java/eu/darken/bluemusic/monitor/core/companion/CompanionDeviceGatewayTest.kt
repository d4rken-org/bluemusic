package eu.darken.bluemusic.monitor.core.companion

import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.pm.PackageManager
import eu.darken.bluemusic.common.BuildWrap
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

class CompanionDeviceGatewayTest {

    @AfterEach
    fun teardown() {
        unmockkObject(BuildWrap.VERSION)
    }

    private fun gateway(
        apiLevel: Int,
        hasFeature: Boolean = true,
        cdm: CompanionDeviceManager = mockk(),
    ): AndroidCompanionDeviceGateway {
        mockkObject(BuildWrap.VERSION)
        every { BuildWrap.VERSION.SDK_INT } returns apiLevel
        every { BuildWrap.VERSION.CODENAME } returns "REL"
        val context = mockk<Context>().apply {
            every { packageManager } returns mockk<PackageManager>().apply {
                every { hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP) } returns hasFeature
            }
            every { getSystemService(CompanionDeviceManager::class.java) } returns cdm
        }
        return AndroidCompanionDeviceGateway(context)
    }

    @Test
    fun `linking starts at android 13`() {
        gateway(apiLevel = 32).isSupported shouldBe false
        gateway(apiLevel = 33).isSupported shouldBe true
        gateway(apiLevel = 37).isSupported shouldBe true
    }

    @Test
    fun `phones without the companion feature can't link`() {
        gateway(apiLevel = 36, hasFeature = false).isSupported shouldBe false
    }

    @Suppress("DEPRECATION")
    @Test
    fun `below android 16 presence is observed by address`() {
        val cdm = mockk<CompanionDeviceManager> {
            justRun { startObservingDevicePresence(any<String>()) }
            justRun { stopObservingDevicePresence(any<String>()) }
        }
        val gateway = gateway(apiLevel = 35, cdm = cdm)
        val association = CompanionAssociation(id = 3, address = "00:0A:9B:82:A0:FB")

        gateway.startObserving(association)
        gateway.stopObserving(association)

        verify(exactly = 1) { cdm.startObservingDevicePresence("00:0A:9B:82:A0:FB") }
        verify(exactly = 1) { cdm.stopObservingDevicePresence("00:0A:9B:82:A0:FB") }
    }

    @Test
    fun `below android 16 an association without address can't be observed`() {
        val gateway = gateway(apiLevel = 35)

        shouldThrow<IllegalArgumentException> {
            gateway.startObserving(CompanionAssociation(id = 3, address = null))
        }
    }
}
