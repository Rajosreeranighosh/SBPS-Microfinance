package bd.uoms.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RepaymentAllocationPlannerTest {
    private fun item(
        id: String = "i1",
        number: Int = 1,
        dueAt: Long = 100,
        principalDue: Long? = 700,
        interestDue: Long? = 300,
        principalPaid: Long? = 0,
        interestPaid: Long? = 0
    ) = InstallmentBalanceSnapshot(
        installmentId = id,
        installmentNumber = number,
        dueAtEpochMs = dueAt,
        principalDuePoisha = principalDue,
        interestDuePoisha = interestDue,
        principalPaidPoisha = principalPaid,
        interestPaidPoisha = interestPaid,
        aggregateDuePoisha = (principalDue ?: 0) + (interestDue ?: 0),
        aggregatePaidPoisha = (principalPaid ?: 0) + (interestPaid ?: 0)
    )

    @Test fun interestFirstAllocationSplitsCollection() {
        val plan = RepaymentAllocationPlanner.plan(
            500, 100, listOf(item()),
            RepaymentAllocationPolicy(RepaymentComponentOrder.INTEREST_THEN_PRINCIPAL),
            allowAdvancePayment = false
        )
        assertEquals(500L, plan.allocatedPoisha)
        assertEquals(0L, plan.unappliedPoisha)
        assertEquals(300L, plan.allocations.single().interestPoisha)
        assertEquals(200L, plan.allocations.single().principalPoisha)
    }

    @Test fun principalFirstAllocationUsesExplicitAlternative() {
        val plan = RepaymentAllocationPlanner.plan(
            500, 100, listOf(item()),
            RepaymentAllocationPolicy(RepaymentComponentOrder.PRINCIPAL_THEN_INTEREST),
            allowAdvancePayment = false
        )
        assertEquals(500L, plan.allocatedPoisha)
        assertEquals(500L, plan.allocations.single().principalPoisha)
        assertEquals(0L, plan.allocations.single().interestPoisha)
    }

    @Test fun allocatesOldestDueFirstAndLeavesFutureInstallmentsUntouched() {
        val plan = RepaymentAllocationPlanner.plan(
            1_500, 150,
            listOf(item("future", 2, 200), item("older", 1, 100)),
            RepaymentAllocationPolicy(RepaymentComponentOrder.INTEREST_THEN_PRINCIPAL),
                allowAdvancePayment = false
        )
        assertEquals(listOf("older"), plan.allocations.map { it.installmentId })
        assertEquals(1_000L, plan.allocatedPoisha)
        assertEquals(500L, plan.unappliedPoisha)
    }


    @Test fun explicitlyAuthorizedAdvanceCanAllocateToFutureInstallment() {
        val plan = RepaymentAllocationPlanner.plan(
            1_000, 150, listOf(item("future", 2, 200)),
            RepaymentAllocationPolicy(RepaymentComponentOrder.INTEREST_THEN_PRINCIPAL),
            allowAdvancePayment = true
        )
        assertEquals(1_000L, plan.allocatedPoisha)
        assertEquals("future", plan.allocations.single().installmentId)
        assertEquals(0L, plan.unappliedPoisha)
    }

    @Test fun partiallyPaidInstallmentUsesOnlyRemainingComponentBalances() {
        val plan = RepaymentAllocationPlanner.plan(
            350, 100, listOf(item(principalPaid = 100, interestPaid = 50)),
            RepaymentAllocationPolicy(RepaymentComponentOrder.INTEREST_THEN_PRINCIPAL),
                allowAdvancePayment = false
        )
        assertEquals(350L, plan.allocatedPoisha)
        assertEquals(350L, plan.allocations.single().totalPoisha)
        assertEquals(250L, plan.allocations.single().interestPoisha)
        assertEquals(100L, plan.allocations.single().principalPoisha)
    }

    @Test fun rejectsLegacyRowsWithoutReconciledComponentSplit() {
        assertThrows(IllegalStateException::class.java) {
            RepaymentAllocationPlanner.plan(
                100, 100, listOf(item(principalDue = null)),
                RepaymentAllocationPolicy(RepaymentComponentOrder.INTEREST_THEN_PRINCIPAL),
                allowAdvancePayment = false
            )
        }
    }

    @Test fun rejectsComponentPaidAboveDue() {
        assertThrows(IllegalArgumentException::class.java) {
            RepaymentAllocationPlanner.plan(
                100, 100, listOf(item(principalPaid = 701)),
                RepaymentAllocationPolicy(RepaymentComponentOrder.INTEREST_THEN_PRINCIPAL),
                allowAdvancePayment = false
            )
        }
    }
}
