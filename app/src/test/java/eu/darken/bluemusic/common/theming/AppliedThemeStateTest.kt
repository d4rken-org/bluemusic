package eu.darken.bluemusic.common.theming

import eu.darken.bluemusic.main.core.GeneralSettings
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import testhelpers.upgrade.FakeUpgradeInfo
import testhelpers.upgrade.fakeUpgradeInfos
import testhelpers.upgrade.mockUpgradeRepo
import eu.darken.bluemusic.common.upgrade.UpgradeRepo

class AppliedThemeStateTest : BaseTest() {

    private val settings = mockk<GeneralSettings>().apply {
        every { themeMode.flow } returns flowOf(ThemeMode.DARK)
        every { themeStyle.flow } returns flowOf(ThemeStyle.HIGH_CONTRAST)
        every { themeColor.flow } returns flowOf(ThemeColor.SUNSET)
    }

    private val stored = ThemeState(ThemeMode.DARK, ThemeStyle.HIGH_CONTRAST, ThemeColor.SUNSET)

    @Test
    fun `with pro the stored theme applies`() = runTest {
        val pro = mockUpgradeRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true)))

        settings.appliedThemeState(pro).first() shouldBe stored
    }

    @Test
    fun `without pro the default theme applies`() = runTest {
        val free = mockUpgradeRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = true)))

        settings.appliedThemeState(free).first() shouldBe ThemeState()
    }

    @Test
    fun `an owner's first frame already gets the stored theme`() {
        val pro = mockUpgradeRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true)))

        settings.appliedThemeStateBlocking(pro) shouldBe stored
    }

    @Test
    fun `a free first answer starts with the default theme`() {
        val free = mockUpgradeRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = false)))

        settings.appliedThemeStateBlocking(free) shouldBe ThemeState()
    }

    @Test
    fun `without an answer the first frame is the default theme`() {
        val silent = mockk<UpgradeRepo>().apply {
            every { upgradeInfo } returns MutableSharedFlow()
        }

        settings.appliedThemeStateBlocking(silent) shouldBe ThemeState()
    }
}
