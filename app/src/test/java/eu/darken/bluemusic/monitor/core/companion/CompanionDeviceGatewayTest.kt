package eu.darken.bluemusic.monitor.core.companion

import android.content.Context
import android.content.pm.PackageManager
import eu.darken.bluemusic.common.BuildWrap
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

class CompanionDeviceGatewayTest {

    @AfterEach
    fun teardown() {
        unmockkObject(BuildWrap.VERSION)
    }

    private fun gateway(apiLevel: Int, hasFeature: Boolean = true): AndroidCompanionDeviceGateway {
        mockkObject(BuildWrap.VERSION)
        every { BuildWrap.VERSION.SDK_INT } returns apiLevel
        every { BuildWrap.VERSION.CODENAME } returns "REL"
        val context = mockk<Context>().apply {
            every { packageManager } returns mockk<PackageManager>().apply {
                every { hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP) } returns hasFeature
            }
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
}
