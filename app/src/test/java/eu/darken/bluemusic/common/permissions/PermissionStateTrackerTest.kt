package eu.darken.bluemusic.common.permissions

import android.Manifest
import androidx.datastore.preferences.core.booleanPreferencesKey
import eu.darken.bluemusic.common.BuildWrap
import eu.darken.bluemusic.common.permissions.PermissionState.BLOCKED
import eu.darken.bluemusic.common.permissions.PermissionState.CAN_ASK
import eu.darken.bluemusic.common.permissions.PermissionState.CAN_ASK_RATIONALE
import eu.darken.bluemusic.common.permissions.PermissionState.GRANTED
import eu.darken.bluemusic.common.permissions.RuntimePermission.BLUETOOTH
import eu.darken.bluemusic.common.permissions.RuntimePermission.NOTIFICATIONS
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import testhelpers.BaseTest

@OptIn(ExperimentalCoroutinesApi::class)
class PermissionStateTrackerTest : BaseTest() {

    private var sdk = 33
    private val granted = mutableSetOf<String>()
    private lateinit var dataStore: FakePreferencesDataStore
    private lateinit var history: PermissionRequestHistory

    private val permissionHelper = mockk<PermissionHelper>().also {
        every { it.hasPermission(any()) } answers { firstArg<String>() in granted }
    }

    @BeforeEach
    fun setup() {
        dataStore = FakePreferencesDataStore()
        history = PermissionRequestHistory(dataStore)
        mockkObject(BuildWrap.VERSION)
        every { BuildWrap.VERSION.SDK_INT } answers { sdk }
        every { BuildWrap.VERSION.CODENAME } returns "REL"
    }

    @AfterEach
    fun teardown() {
        unmockkObject(BuildWrap.VERSION)
    }

    private fun TestScope.tracker(appScope: CoroutineScope = backgroundScope) = PermissionStateTracker(
        context = mockk(),
        permissionHelper = permissionHelper,
        requestHistory = history,
        appScope = appScope,
    )

    private class Observed(val states: List<PermissionState>, val job: Job) {
        val last: PermissionState get() = states.last()
    }

    private fun TestScope.observe(tracker: PermissionStateTracker, permission: RuntimePermission): Observed {
        val states = mutableListOf<PermissionState>()
        val job = backgroundScope.launch { tracker.state(permission).collect { states += it } }
        runCurrent()
        return Observed(states, job)
    }

    private fun stored(permission: RuntimePermission): Boolean? {
        val key = when (permission) {
            BLUETOOTH -> "permissions.bluetooth.asked"
            NOTIFICATIONS -> "permissions.notifications.asked"
        }
        return dataStore.stored.value[booleanPreferencesKey(key)]
    }

    private fun setStored(permission: RuntimePermission, asked: Boolean) {
        val key = when (permission) {
            BLUETOOTH -> "permissions.bluetooth.asked"
            NOTIFICATIONS -> "permissions.notifications.asked"
        }
        dataStore.stored.value = dataStore.stored.value.toMutablePreferences().apply {
            set(booleanPreferencesKey(key), asked)
        }.toPreferences()
    }

    @Test
    fun `manifest permissions follow the API level`() = runTest {
        val tracker = tracker()

        sdk = 30
        tracker.manifestPermission(BLUETOOTH) shouldBe null
        tracker.manifestPermission(NOTIFICATIONS) shouldBe null

        sdk = 32
        tracker.manifestPermission(BLUETOOTH) shouldBe Manifest.permission.BLUETOOTH_CONNECT
        tracker.manifestPermission(NOTIFICATIONS) shouldBe null

        sdk = 33
        tracker.manifestPermission(BLUETOOTH) shouldBe Manifest.permission.BLUETOOTH_CONNECT
        tracker.manifestPermission(NOTIFICATIONS) shouldBe Manifest.permission.POST_NOTIFICATIONS
    }

    @Test
    fun `no runtime permission below API 31 means bluetooth is granted`() = runTest {
        sdk = 30
        setStored(BLUETOOTH, true)
        val tracker = tracker()
        tracker.updateRationale(BLUETOOTH, false)

        observe(tracker, BLUETOOTH).states shouldContainExactly listOf(GRANTED)
    }

    @Test
    fun `no runtime permission below API 33 means notifications are granted`() = runTest {
        sdk = 32
        setStored(NOTIFICATIONS, true)
        val tracker = tracker()
        tracker.updateRationale(NOTIFICATIONS, false)

        observe(tracker, NOTIFICATIONS).states shouldContainExactly listOf(GRANTED)
    }

    @Test
    fun `granted permission is GRANTED and clears asked-once`() = runTest {
        granted += Manifest.permission.BLUETOOTH_CONNECT
        setStored(BLUETOOTH, true)
        val tracker = tracker()
        tracker.updateRationale(BLUETOOTH, false)

        val observed = observe(tracker, BLUETOOTH)
        observed.states shouldContainExactly listOf(GRANTED)
        stored(BLUETOOTH) shouldBe false
    }

    @Test
    fun `clear-on-grant is not rewritten on every tick`() = runTest {
        granted += Manifest.permission.BLUETOOTH_CONNECT
        setStored(BLUETOOTH, true)
        val tracker = tracker()

        observe(tracker, BLUETOOTH)
        advanceTimeBy(5_000)
        runCurrent()

        dataStore.writeAttempts shouldBe 1
    }

    @Test
    fun `failed clear-on-grant is retried on a later tick`() = runTest {
        granted += Manifest.permission.BLUETOOTH_CONNECT
        setStored(BLUETOOTH, true)
        dataStore.failWrites = true
        val tracker = tracker()

        observe(tracker, BLUETOOTH)
        dataStore.writeAttempts shouldBe 1
        stored(BLUETOOTH) shouldBe true

        dataStore.failWrites = false
        advanceTimeBy(1_001)
        runCurrent()
        dataStore.writeAttempts shouldBe 2
        stored(BLUETOOTH) shouldBe false

        advanceTimeBy(3_000)
        runCurrent()
        dataStore.writeAttempts shouldBe 2
    }

    @Test
    fun `grant after a later denial clears asked-once again`() = runTest {
        granted += Manifest.permission.BLUETOOTH_CONNECT
        setStored(BLUETOOTH, true)
        val tracker = tracker()
        tracker.updateRationale(BLUETOOTH, false)
        val observed = observe(tracker, BLUETOOTH)
        dataStore.writeAttempts shouldBe 1
        stored(BLUETOOTH) shouldBe false

        granted -= Manifest.permission.BLUETOOTH_CONNECT
        advanceTimeBy(1_001)
        runCurrent()
        tracker.onRequestLaunched(BLUETOOTH)
        tracker.onRequestResult(BLUETOOTH, granted = false, showRationale = false)
        runCurrent()
        dataStore.writeAttempts shouldBe 2
        stored(BLUETOOTH) shouldBe true

        granted += Manifest.permission.BLUETOOTH_CONNECT
        advanceTimeBy(1_001)
        runCurrent()

        dataStore.writeAttempts shouldBe 3
        stored(BLUETOOTH) shouldBe false
        observed.states shouldContainExactly listOf(GRANTED, CAN_ASK, BLOCKED, GRANTED)
    }

    @Test
    fun `granted in system settings shows up on the next tick`() = runTest {
        setStored(BLUETOOTH, true)
        val tracker = tracker()
        tracker.updateRationale(BLUETOOTH, false)
        val observed = observe(tracker, BLUETOOTH)
        observed.last shouldBe BLOCKED

        granted += Manifest.permission.BLUETOOTH_CONNECT
        advanceTimeBy(1_001)
        runCurrent()

        observed.states shouldContainExactly listOf(BLOCKED, GRANTED)
        stored(BLUETOOTH) shouldBe false
    }

    @Test
    fun `pending request freezes the pre-launch state`() = runTest {
        setStored(BLUETOOTH, true)
        val tracker = tracker()
        val observed = observe(tracker, BLUETOOTH)
        observed.last shouldBe CAN_ASK_RATIONALE

        tracker.onRequestLaunched(BLUETOOTH)
        tracker.updateRationale(BLUETOOTH, false)
        runCurrent()
        advanceTimeBy(3_000)
        runCurrent()

        observed.states shouldContainExactly listOf(CAN_ASK_RATIONALE)
    }

    @Test
    fun `granted wins over a pending request`() = runTest {
        val tracker = tracker()
        val observed = observe(tracker, BLUETOOTH)
        tracker.onRequestLaunched(BLUETOOTH)

        granted += Manifest.permission.BLUETOOTH_CONNECT
        advanceTimeBy(1_001)
        runCurrent()

        observed.states shouldContainExactly listOf(CAN_ASK, GRANTED)
    }

    @Test
    fun `pushed rationale true is CAN_ASK_RATIONALE`() = runTest {
        val tracker = tracker()
        tracker.updateRationale(BLUETOOTH, true)

        observe(tracker, BLUETOOTH).last shouldBe CAN_ASK_RATIONALE
    }

    @Test
    fun `asked-once with unknown rationale is CAN_ASK_RATIONALE`() = runTest {
        setStored(BLUETOOTH, true)
        val tracker = tracker()

        observe(tracker, BLUETOOTH).last shouldBe CAN_ASK_RATIONALE
    }

    @Test
    fun `asked-once with rationale false is BLOCKED`() = runTest {
        setStored(BLUETOOTH, true)
        val tracker = tracker()
        val observed = observe(tracker, BLUETOOTH)

        tracker.updateRationale(BLUETOOTH, false)
        runCurrent()

        observed.states shouldContainExactly listOf(CAN_ASK_RATIONALE, BLOCKED)
    }

    @Test
    fun `never asked is CAN_ASK`() = runTest {
        val tracker = tracker()
        val observed = observe(tracker, BLUETOOTH)
        observed.last shouldBe CAN_ASK

        tracker.updateRationale(BLUETOOTH, false)
        runCurrent()

        observed.states shouldContainExactly listOf(CAN_ASK)
    }

    @Test
    fun `first request stays CAN_ASK until the result arrives`() = runTest {
        val tracker = tracker()
        tracker.updateRationale(BLUETOOTH, false)
        val observed = observe(tracker, BLUETOOTH)

        tracker.onRequestLaunched(BLUETOOTH)
        runCurrent()
        advanceTimeBy(2_000)
        runCurrent()

        observed.states shouldContainExactly listOf(CAN_ASK)
        dataStore.writeAttempts shouldBe 0
    }

    @Test
    fun `denial with rationale, then denial without rationale ends BLOCKED`() = runTest {
        val tracker = tracker()
        tracker.updateRationale(BLUETOOTH, false)
        val observed = observe(tracker, BLUETOOTH)

        tracker.onRequestLaunched(BLUETOOTH)
        tracker.onRequestResult(BLUETOOTH, granted = false, showRationale = true)
        runCurrent()
        observed.last shouldBe CAN_ASK_RATIONALE
        stored(BLUETOOTH) shouldBe true

        tracker.updateRationale(BLUETOOTH, true)
        tracker.onRequestLaunched(BLUETOOTH)
        tracker.onRequestResult(BLUETOOTH, granted = false, showRationale = false)
        runCurrent()

        observed.states shouldContainExactly listOf(CAN_ASK, CAN_ASK_RATIONALE, BLOCKED)
    }

    @Test
    fun `granted result clears asked-once`() = runTest {
        setStored(BLUETOOTH, true)
        val tracker = tracker()
        tracker.updateRationale(BLUETOOTH, true)
        val observed = observe(tracker, BLUETOOTH)

        tracker.onRequestLaunched(BLUETOOTH)
        granted += Manifest.permission.BLUETOOTH_CONNECT
        tracker.onRequestResult(BLUETOOTH, granted = true, showRationale = false)
        runCurrent()

        observed.states shouldContainExactly listOf(CAN_ASK_RATIONALE, GRANTED)
        stored(BLUETOOTH) shouldBe false
    }

    @Test
    fun `a launch without a result never persists asked-once`() = runTest {
        val tracker = tracker()
        tracker.updateRationale(NOTIFICATIONS, false)

        tracker.onRequestLaunched(NOTIFICATIONS)
        runCurrent()
        advanceTimeBy(10_000)
        runCurrent()

        stored(NOTIFICATIONS) shouldBe null
        dataStore.writeAttempts shouldBe 0
    }

    @Test
    fun `failing history write neither breaks state nor blocks the in-memory change`() = runTest {
        dataStore.failWrites = true
        val tracker = tracker()
        tracker.updateRationale(BLUETOOTH, false)
        val observed = observe(tracker, BLUETOOTH)

        tracker.onRequestLaunched(BLUETOOTH)
        tracker.onRequestResult(BLUETOOTH, granted = false, showRationale = true)
        runCurrent()

        dataStore.writeAttempts shouldBe 1
        observed.states shouldContainExactly listOf(CAN_ASK, CAN_ASK_RATIONALE)

        granted += Manifest.permission.BLUETOOTH_CONNECT
        advanceTimeBy(1_001)
        runCurrent()

        observed.job.isActive shouldBe true
        observed.states shouldContainExactly listOf(CAN_ASK, CAN_ASK_RATIONALE, GRANTED)
    }

    @Test
    fun `denials without rationale end BLOCKED when every history write fails`() = runTest {
        dataStore.failWrites = true
        val tracker = tracker()
        tracker.updateRationale(BLUETOOTH, false)
        val observed = observe(tracker, BLUETOOTH)

        tracker.onRequestLaunched(BLUETOOTH)
        tracker.onRequestResult(BLUETOOTH, granted = false, showRationale = true)
        runCurrent()
        observed.last shouldBe CAN_ASK_RATIONALE

        tracker.updateRationale(BLUETOOTH, true)
        tracker.onRequestLaunched(BLUETOOTH)
        tracker.onRequestResult(BLUETOOTH, granted = false, showRationale = false)
        runCurrent()
        advanceTimeBy(3_000)
        runCurrent()

        dataStore.writeAttempts shouldBe 2
        stored(BLUETOOTH) shouldBe null
        observed.states shouldContainExactly listOf(CAN_ASK, CAN_ASK_RATIONALE, BLOCKED)
    }

    @Test
    fun `denial is reflected before the history write runs`() = runTest {
        val writes = CoroutineScope(StandardTestDispatcher(TestCoroutineScheduler()))
        val tracker = tracker(appScope = writes)
        tracker.updateRationale(BLUETOOTH, false)
        val observed = observe(tracker, BLUETOOTH)

        tracker.onRequestLaunched(BLUETOOTH)
        tracker.onRequestResult(BLUETOOTH, granted = false, showRationale = true)
        runCurrent()
        observed.last shouldBe CAN_ASK_RATIONALE

        tracker.updateRationale(BLUETOOTH, true)
        tracker.onRequestLaunched(BLUETOOTH)
        tracker.onRequestResult(BLUETOOTH, granted = false, showRationale = false)
        runCurrent()

        dataStore.writeAttempts shouldBe 0
        observed.states shouldContainExactly listOf(CAN_ASK, CAN_ASK_RATIONALE, BLOCKED)
    }

    @Test
    fun `grant seen after a denial clears the in-memory asked-once`() = runTest {
        dataStore.failWrites = true
        val tracker = tracker()
        tracker.updateRationale(BLUETOOTH, false)
        val observed = observe(tracker, BLUETOOTH)

        tracker.onRequestLaunched(BLUETOOTH)
        tracker.onRequestResult(BLUETOOTH, granted = false, showRationale = false)
        runCurrent()
        observed.last shouldBe BLOCKED

        granted += Manifest.permission.BLUETOOTH_CONNECT
        advanceTimeBy(1_001)
        runCurrent()
        observed.last shouldBe GRANTED

        granted -= Manifest.permission.BLUETOOTH_CONNECT
        advanceTimeBy(1_001)
        runCurrent()

        observed.states shouldContainExactly listOf(CAN_ASK, BLOCKED, GRANTED, CAN_ASK)
    }

    @Test
    fun `granted result after a denial clears the in-memory asked-once`() = runTest {
        dataStore.failWrites = true
        val tracker = tracker()
        tracker.updateRationale(BLUETOOTH, false)
        val observed = observe(tracker, BLUETOOTH)

        tracker.onRequestLaunched(BLUETOOTH)
        tracker.onRequestResult(BLUETOOTH, granted = false, showRationale = false)
        runCurrent()
        observed.last shouldBe BLOCKED

        tracker.onRequestLaunched(BLUETOOTH)
        granted += Manifest.permission.BLUETOOTH_CONNECT
        tracker.onRequestResult(BLUETOOTH, granted = true, showRationale = false)
        runCurrent()
        observed.last shouldBe GRANTED

        granted -= Manifest.permission.BLUETOOTH_CONNECT
        advanceTimeBy(1_001)
        runCurrent()

        observed.states shouldContainExactly listOf(CAN_ASK, BLOCKED, GRANTED, CAN_ASK)
    }

    @Test
    fun `failing clear-on-grant write does not break state`() = runTest {
        granted += Manifest.permission.BLUETOOTH_CONNECT
        setStored(BLUETOOTH, true)
        dataStore.failWrites = true
        val tracker = tracker()

        val observed = observe(tracker, BLUETOOTH)
        advanceTimeBy(3_000)
        runCurrent()

        observed.job.isActive shouldBe true
        observed.states shouldContainExactly listOf(GRANTED)
    }

    @Test
    fun `failing history read falls back to never asked`() = runTest {
        dataStore.failReads = true
        val tracker = tracker()
        tracker.updateRationale(BLUETOOTH, false)

        val observed = observe(tracker, BLUETOOTH)
        tracker.onRequestLaunched(BLUETOOTH)
        tracker.onRequestResult(BLUETOOTH, granted = false, showRationale = true)
        runCurrent()

        observed.job.isActive shouldBe true
        observed.states shouldContainExactly listOf(CAN_ASK, CAN_ASK_RATIONALE)
    }
}
