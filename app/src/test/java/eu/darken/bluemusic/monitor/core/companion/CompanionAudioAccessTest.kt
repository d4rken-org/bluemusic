package eu.darken.bluemusic.monitor.core.companion

import io.mockk.coEvery
import android.content.IntentSender
import eu.darken.bluemusic.common.datastore.DataStoreValue
import eu.darken.bluemusic.devices.core.DevicesSettings
import eu.darken.bluemusic.devices.core.database.DeviceConfigDao
import eu.darken.bluemusic.devices.core.database.DeviceConfigEntity
import eu.darken.bluemusic.devices.core.database.DeviceDatabase
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import testhelpers.coroutine.TestDispatcherProvider

@OptIn(ExperimentalCoroutinesApi::class)
class CompanionAudioAccessTest {

    private val airpods = "CC:22:FE:25:69:63"
    private val car = "00:0A:9B:82:A0:FB"

    private class FakeGateway(
        var associations: List<CompanionAssociation> = emptyList(),
        var failRead: Boolean = false,
        val failObserving: Set<Int> = emptySet(),
        val failStopObserving: Set<Int> = emptySet(),
        val failDisassociate: Set<Int> = emptySet(),
    ) : CompanionDeviceGateway {
        override val isSupported = true
        val observed = mutableListOf<Int>()
        val unobserved = mutableListOf<CompanionAssociation>()
        val disassociated = mutableListOf<Int>()

        /** Reads that still succeed before every further one fails; null for no limit. */
        var readsLeft: Int? = null

        override fun associations(): List<CompanionAssociation> {
            if (failRead || readsLeft == 0) throw IllegalStateException("binder died")
            readsLeft = readsLeft?.minus(1)
            return associations
        }

        override fun startObserving(association: CompanionAssociation) {
            if (association.id in failObserving) throw IllegalArgumentException("stale ${association.id}")
            observed.add(association.id)
        }

        override fun stopObserving(association: CompanionAssociation) {
            if (association.id in failStopObserving) throw IllegalArgumentException("stale ${association.id}")
            unobserved.add(association)
        }

        override fun disassociate(associationId: Int) {
            if (associationId in failDisassociate) throw IllegalStateException("binder died")
            disassociated.add(associationId)
            associations = associations.filterNot { it.id == associationId }
        }

        var throwOnAssociate = false

        override fun associate(address: String, callback: CompanionDeviceGateway.Callback) {
            if (throwOnAssociate) throw IllegalStateException("CDM service unavailable")
            callback.onPending(mockk<IntentSender>())
        }
    }

    private val configs = MutableStateFlow<List<DeviceConfigEntity>>(emptyList())
    private val dismissed = MutableStateFlow<Set<String>>(emptySet())
    private var failDeviceReads = 0

    private fun TestScope.access(gateway: FakeGateway): CompanionAudioAccess {
        val dao = mockk<DeviceConfigDao>().apply {
            every { getAllDevices() } answers {
                if (failDeviceReads > 0) {
                    failDeviceReads--
                    flow { throw IllegalStateException("database is locked") }
                } else {
                    configs
                }
            }
        }
        val database = mockk<DeviceDatabase>().apply { every { devices } returns dao }
        val enabled = mockk<DataStoreValue<Boolean>>().apply { every { flow } returns MutableStateFlow(true) }
        val dismissedValue = mockk<DataStoreValue<Set<String>>>().apply {
            every { flow } returns dismissed
            coEvery { update(any()) } coAnswers {
                dismissed.value = firstArg<(Set<String>) -> Set<String>?>()(dismissed.value)!!
                mockk(relaxed = true)
            }
        }
        val settings = mockk<DevicesSettings>().apply {
            every { isEnabled } returns enabled
            every { companionLinkDismissed } returns dismissedValue
        }
        return CompanionAudioAccess(
            appScope = backgroundScope,
            dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler)),
            deviceDatabase = database,
            devicesSettings = settings,
            gateway = gateway,
        )
    }

    @Test
    fun `a stale association doesn't keep the others from being observed`() = runTest(UnconfinedTestDispatcher()) {
        configs.value = listOf(DeviceConfigEntity(address = airpods), DeviceConfigEntity(address = car))
        val gateway = FakeGateway(
            associations = listOf(CompanionAssociation(9, airpods), CompanionAssociation(10, car)),
            failObserving = setOf(10),
        )

        val access = access(gateway).apply { start() }

        gateway.observed shouldBe listOf(9)
        access.linkStates.value shouldBe mapOf(
            airpods to CompanionLinkState.LINKED,
            car to CompanionLinkState.OBSERVE_FAILED,
        )
    }

    @Test
    fun `a failed association read removes nothing`() = runTest(UnconfinedTestDispatcher()) {
        configs.value = emptyList()
        val gateway = FakeGateway(associations = listOf(CompanionAssociation(9, airpods)), failRead = true)

        access(gateway).start()

        gateway.disassociated shouldBe emptyList()
    }

    @Test
    fun `deleting a device removes its association`() = runTest(UnconfinedTestDispatcher()) {
        configs.value = listOf(DeviceConfigEntity(address = airpods))
        val gateway = FakeGateway(associations = listOf(CompanionAssociation(9, airpods)))
        val access = access(gateway).apply { start() }

        configs.value = emptyList()

        gateway.disassociated shouldBe listOf(9)
        access.linkStates.value shouldBe emptyMap()
    }

    @Test
    fun `the phone speaker is never a link candidate`() = runTest(UnconfinedTestDispatcher()) {
        configs.value = listOf(DeviceConfigEntity(address = "self:speaker:main"), DeviceConfigEntity(address = car))

        val access = access(FakeGateway()).apply { start() }

        access.linkStates.value shouldBe mapOf(car to CompanionLinkState.UNLINKED)
    }

    @Test
    fun `a failed first association read is retried without a refresh`() = runTest(UnconfinedTestDispatcher()) {
        configs.value = listOf(DeviceConfigEntity(address = airpods))
        val gateway = FakeGateway(failRead = true)
        val access = access(gateway).apply { start() }

        access.isSynced.value shouldBe false

        gateway.failRead = false
        advanceTimeBy(1_500)

        access.isSynced.value shouldBe true
        access.linkStates.value shouldBe mapOf(airpods to CompanionLinkState.UNLINKED)
    }

    @Test
    fun `a failed read after a good one keeps the previous state`() = runTest(UnconfinedTestDispatcher()) {
        configs.value = listOf(DeviceConfigEntity(address = airpods))
        val gateway = FakeGateway(associations = listOf(CompanionAssociation(9, airpods)))
        val access = access(gateway).apply { start() }

        gateway.failRead = true
        access.refresh()

        access.linkStates.value shouldBe mapOf(airpods to CompanionLinkState.LINKED)
        gateway.disassociated shouldBe emptyList()
    }

    @Test
    fun `a failing device table is retried instead of crashing`() = runTest(UnconfinedTestDispatcher()) {
        configs.value = listOf(DeviceConfigEntity(address = airpods))
        failDeviceReads = 1
        val access = access(FakeGateway()).apply { start() }

        access.isSynced.value shouldBe false

        advanceTimeBy(1_500)

        access.isSynced.value shouldBe true
        access.linkStates.value shouldBe mapOf(airpods to CompanionLinkState.UNLINKED)
    }

    @Test
    fun `an exception from the platform is a failed link and frees the lock`() = runTest(UnconfinedTestDispatcher()) {
        val gateway = FakeGateway().apply { throwOnAssociate = true }
        val access = access(gateway)

        access.link(airpods) shouldBe LinkRequest.Failed

        gateway.throwOnAssociate = false
        (access.link(airpods) is LinkRequest.Consent) shouldBe true
    }

    @Test
    fun `only one consent request at a time`() = runTest(UnconfinedTestDispatcher()) {
        val access = access(FakeGateway())

        val first = access.link(airpods)
        val second = access.link(car)

        (first is LinkRequest.Consent) shouldBe true
        second shouldBe LinkRequest.Busy

        access.finishLink((first as LinkRequest.Consent).requestId)
        (access.link(car) is LinkRequest.Consent) shouldBe true
    }

    @Test
    fun `removing an association stops observing it by its address`() = runTest(UnconfinedTestDispatcher()) {
        configs.value = emptyList()
        val gateway = FakeGateway(associations = listOf(CompanionAssociation(9, airpods.lowercase())))

        access(gateway).start()

        gateway.unobserved shouldBe listOf(CompanionAssociation(9, airpods.lowercase()))
        gateway.disassociated shouldBe listOf(9)
    }

    @Test
    fun `a dismissed prompt is forgotten once its device is linked`() = runTest(UnconfinedTestDispatcher()) {
        configs.value = listOf(DeviceConfigEntity(address = airpods), DeviceConfigEntity(address = car))
        dismissed.value = setOf(airpods, car)
        val gateway = FakeGateway(associations = listOf(CompanionAssociation(9, airpods)))

        access(gateway).start()

        dismissed.value shouldBe setOf(car)
    }

    @Test
    fun `dismissing a prompt remembers its address`() = runTest(UnconfinedTestDispatcher()) {
        access(FakeGateway()).dismissLinkPrompt(car)

        dismissed.value shouldBe setOf(car)
    }

    @Test
    fun `a presence change is repeated once the system settled its exemption`() = runTest(UnconfinedTestDispatcher()) {
        val access = access(FakeGateway())

        access.onPresenceChanged()
        access.presenceChanges.value shouldBe 1L

        advanceTimeBy(6_000)
        access.presenceChanges.value shouldBe 2L
    }

    @Test
    fun `unlinking removes every association of the device, whatever the address case`() = runTest(UnconfinedTestDispatcher()) {
        configs.value = listOf(DeviceConfigEntity(address = airpods), DeviceConfigEntity(address = car))
        val gateway = FakeGateway(
            associations = listOf(
                CompanionAssociation(9, airpods.lowercase()),
                CompanionAssociation(10, car),
                CompanionAssociation(11, airpods),
            ),
        )
        val access = access(gateway).apply { start() }

        access.unlink(airpods) shouldBe true

        gateway.unobserved.map { it.id } shouldBe listOf(9, 11)
        gateway.disassociated shouldBe listOf(9, 11)
        access.linkStates.value shouldBe mapOf(
            airpods to CompanionLinkState.UNLINKED,
            car to CompanionLinkState.LINKED,
        )
    }

    @Test
    fun `unlinking still removes an association that can't be unobserved`() = runTest(UnconfinedTestDispatcher()) {
        configs.value = listOf(DeviceConfigEntity(address = airpods))
        val gateway = FakeGateway(
            associations = listOf(CompanionAssociation(9, airpods)),
            failStopObserving = setOf(9),
        )
        val access = access(gateway).apply { start() }

        access.unlink(airpods) shouldBe true

        gateway.disassociated shouldBe listOf(9)
        access.linkStates.value shouldBe mapOf(airpods to CompanionLinkState.UNLINKED)
    }

    @Test
    fun `a failed disassociation fails the unlink and keeps the link`() = runTest(UnconfinedTestDispatcher()) {
        configs.value = listOf(DeviceConfigEntity(address = airpods))
        val gateway = FakeGateway(
            associations = listOf(CompanionAssociation(9, airpods)),
            failDisassociate = setOf(9),
        )
        val access = access(gateway).apply { start() }

        access.unlink(airpods) shouldBe false

        access.linkStates.value shouldBe mapOf(airpods to CompanionLinkState.LINKED)
    }

    @Test
    fun `unlinking with a failed association read removes nothing`() = runTest(UnconfinedTestDispatcher()) {
        configs.value = listOf(DeviceConfigEntity(address = airpods))
        val gateway = FakeGateway(associations = listOf(CompanionAssociation(9, airpods)))
        val access = access(gateway).apply { start() }

        gateway.failRead = true

        access.unlink(airpods) shouldBe false
        gateway.disassociated shouldBe emptyList()
    }

    @Test
    fun `one failed disassociation fails the unlink but the other association is still removed`() =
        runTest(UnconfinedTestDispatcher()) {
            configs.value = listOf(DeviceConfigEntity(address = airpods))
            val gateway = FakeGateway(
                associations = listOf(CompanionAssociation(9, airpods), CompanionAssociation(11, airpods)),
                failDisassociate = setOf(11),
            )
            val access = access(gateway).apply { start() }

            access.unlink(airpods) shouldBe false

            gateway.disassociated shouldBe listOf(9)
            gateway.associations shouldBe listOf(CompanionAssociation(11, airpods))
            access.linkStates.value shouldBe mapOf(airpods to CompanionLinkState.LINKED)
        }

    @Test
    fun `an association that survives the unlink is observed again right away`() =
        runTest(UnconfinedTestDispatcher()) {
            configs.value = listOf(DeviceConfigEntity(address = airpods))
            val gateway = FakeGateway(
                associations = listOf(CompanionAssociation(9, airpods)),
                failDisassociate = setOf(9),
            )
            val access = access(gateway).apply { start() }
            gateway.observed shouldBe listOf(9)

            access.unlink(airpods) shouldBe false

            gateway.unobserved.map { it.id } shouldBe listOf(9)
            gateway.observed shouldBe listOf(9, 9)
        }

    @Test
    fun `an unlink shows as unlinked even if the next association read fails`() =
        runTest(UnconfinedTestDispatcher()) {
            configs.value = listOf(DeviceConfigEntity(address = airpods))
            val gateway = FakeGateway(associations = listOf(CompanionAssociation(9, airpods)))
            val access = access(gateway).apply { start() }
            access.linkStates.value shouldBe mapOf(airpods to CompanionLinkState.LINKED)

            gateway.readsLeft = 1

            access.unlink(airpods) shouldBe true
            access.linkStates.value shouldBe mapOf(airpods to CompanionLinkState.UNLINKED)
        }
}
