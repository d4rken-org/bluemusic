package eu.darken.bluemusic.monitor.core.companion

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class CompanionSyncTest {

    private val airpods = "CC:22:FE:25:69:63"
    private val car = "00:0A:9B:82:A0:FB"

    @Test
    fun `a monitored device's association is observed`() {
        val plan = planCompanionSync(
            candidates = listOf(CompanionCandidate(airpods, observe = true)),
            // Address case differs between the two sources.
            associations = listOf(CompanionAssociation(9, airpods.lowercase())),
        )

        plan shouldBe CompanionSyncPlan(observe = setOf(9), unobserve = emptySet(), remove = emptySet())
    }

    @Test
    fun `a disabled device keeps its association but is no longer observed`() {
        val plan = planCompanionSync(
            candidates = listOf(CompanionCandidate(airpods, observe = false)),
            associations = listOf(CompanionAssociation(9, airpods)),
        )

        plan shouldBe CompanionSyncPlan(observe = emptySet(), unobserve = setOf(9), remove = emptySet())
    }

    @Test
    fun `a device that is no longer managed loses its association`() {
        val plan = planCompanionSync(
            candidates = listOf(CompanionCandidate(airpods, observe = true)),
            associations = listOf(CompanionAssociation(9, airpods), CompanionAssociation(10, car)),
        )

        plan shouldBe CompanionSyncPlan(observe = setOf(9), unobserve = emptySet(), remove = setOf(10))
    }

    @Test
    fun `an empty device table removes every association`() {
        val plan = planCompanionSync(
            candidates = emptyList(),
            associations = listOf(CompanionAssociation(9, airpods)),
        )

        plan.remove shouldBe setOf(9)
    }

    @Test
    fun `a managed device that isn't paired right now keeps its association`() {
        val plan = planCompanionSync(
            candidates = listOf(CompanionCandidate(car, observe = true)),
            associations = listOf(CompanionAssociation(10, car)),
        )

        plan.remove shouldBe emptySet()
    }

    @Test
    fun `link states - unlinked, linked and observation failures`() {
        val candidates = listOf(
            CompanionCandidate(airpods, observe = true),
            CompanionCandidate(car, observe = true),
            CompanionCandidate("11:22:33:44:55:66", observe = true),
        )
        val associations = listOf(CompanionAssociation(9, airpods.lowercase()), CompanionAssociation(10, car))

        linkStatesFor(candidates, associations, observeFailed = setOf(10)) shouldBe mapOf(
            airpods to CompanionLinkState.LINKED,
            car to CompanionLinkState.OBSERVE_FAILED,
            "11:22:33:44:55:66" to CompanionLinkState.UNLINKED,
        )
    }

    @Test
    fun `a failed observation of a device that isn't monitored doesn't ask for a link`() {
        val states = linkStatesFor(
            candidates = listOf(CompanionCandidate(car, observe = false)),
            associations = listOf(CompanionAssociation(10, car)),
            observeFailed = setOf(10),
        )

        states[car] shouldBe CompanionLinkState.LINKED
    }

    @Test
    fun `needsLink - only unlinked and failed observations`() {
        CompanionLinkState.UNLINKED.needsLink shouldBe true
        CompanionLinkState.OBSERVE_FAILED.needsLink shouldBe true
        CompanionLinkState.LINKED.needsLink shouldBe false
        (null as CompanionLinkState?).needsLink shouldBe false
    }

    @Test
    fun `a dismissal ends when its device is linked or no longer managed`() {
        val stale = staleDismissals(
            dismissed = setOf(airpods, car, "11:22:33:44:55:66"),
            candidates = listOf(CompanionCandidate(airpods, observe = true), CompanionCandidate(car, observe = true)),
            states = mapOf(airpods to CompanionLinkState.LINKED, car to CompanionLinkState.UNLINKED),
        )

        stale shouldBe setOf(airpods, "11:22:33:44:55:66")
    }
}
