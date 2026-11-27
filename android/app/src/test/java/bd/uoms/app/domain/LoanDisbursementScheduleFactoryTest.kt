package bd.uoms.app.domain

import bd.uoms.app.data.LoanEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LoanDisbursementScheduleFactoryTest {
    @Test
    fun buildsScopedInstallmentRowsFromQuoteAndCalendar() {
        val loan = LoanEntity(
            organizationId = "org-1",
            branchId = "branch-1",
            memberId = "member-1",
            productId = "product-1",
            applicationId = "application-1",
            loanNumber = "LN-001",
            principalPoisha = 100_000,
            outstandingPoisha = 100_000,
            installmentAmountPoisha = 9_334,
            termMonths = 3
        )
        val quote = LoanScheduleCalculator.calculate(
            100_000,
            LoanSchedulePolicy(1_200, 3, 12, LoanInterestMethod.FLAT)
        )

        val rows = LoanDisbursementScheduleFactory.createInstallments(
            loan, quote, LocalDate.of(2026, 4, 1),
            RepaymentInterval.MONTHLY, ZoneId.of("Asia/Dhaka")
        )

        assertEquals(3, rows.size)
        assertEquals(listOf(1, 2, 3), rows.map { it.installmentNumber })
        assertTrue(rows.all {
            it.organizationId == loan.organizationId &&
                it.branchId == loan.branchId &&
                it.loanId == loan.id &&
                it.paidAmountPoisha == 0L &&
                it.status == "DUE"
        })
        assertEquals(quote.totalDuePoisha, rows.sumOf { it.dueAmountPoisha })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsScheduleForDifferentPrincipal() {
        val loan = LoanEntity(
            organizationId = "org-1", branchId = "branch-1", memberId = "member-1",
            productId = "product-1", applicationId = "application-1", loanNumber = "LN-002",
            principalPoisha = 90_000, outstandingPoisha = 90_000,
            installmentAmountPoisha = 30_000, termMonths = 3
        )
        val quote = LoanScheduleCalculator.calculate(
            100_000, LoanSchedulePolicy(0, 3, 12, LoanInterestMethod.FLAT)
        )
        LoanDisbursementScheduleFactory.createInstallments(
            loan, quote, LocalDate.of(2026, 4, 1),
            RepaymentInterval.MONTHLY, ZoneId.of("Asia/Dhaka")
        )
    }
}
