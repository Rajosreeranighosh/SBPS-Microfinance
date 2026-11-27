package bd.uoms.app.domain

import bd.uoms.app.data.LoanApplicationEntity
import bd.uoms.app.data.LoanProductEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LoanDisbursementPlanBuilderTest {
    private val product = LoanProductEntity(
        id = "product-1", organizationId = "org-1", code = "P1",
        nameBn = "ঋণ", nameEn = "Loan", annualRateBasisPoints = 1200,
        termMonths = 6, repaymentFrequency = "WEEKLY", interestMethod = "FLAT"
    )
    private val application = LoanApplicationEntity(
        id = "app-1", organizationId = "org-1", branchId = "branch-1",
        memberId = "member-1", productId = "product-1", applicationNumber = "A1",
        requestedPrincipalPoisha = 100_000, requestedTermMonths = 6,
        status = "APPROVED", approvedPrincipalPoisha = 100_000
    )

    @Test fun buildsPlanFromApprovedAmountAndExplicitPolicy() {
        val plan = LoanDisbursementPlanBuilder.build(
            application, product, periodCount = 26, periodsPerYear = 52,
            firstDueDate = LocalDate.of(2027, 1, 8), zoneId = ZoneId.of("Asia/Dhaka")
        )
        assertEquals(100_000L, plan.principalPoisha)
        assertEquals(26, plan.quote.installments.size)
        assertEquals(RepaymentInterval.WEEKLY, plan.interval)
        assertEquals(12_000L, plan.quote.totalInterestPoisha)
    }

    @Test fun rejectsPendingApplication() {
        assertThrows(IllegalArgumentException::class.java) {
            LoanDisbursementPlanBuilder.build(
                application.copy(status = "PENDING"), product, 26, 52,
                LocalDate.of(2027, 1, 8), ZoneId.of("Asia/Dhaka")
            )
        }
    }

    @Test fun rejectsCrossOrganizationProduct() {
        assertThrows(IllegalArgumentException::class.java) {
            LoanDisbursementPlanBuilder.build(
                application, product.copy(organizationId = "other"), 26, 52,
                LocalDate.of(2027, 1, 8), ZoneId.of("Asia/Dhaka")
            )
        }
    }

    @Test fun rejectsMissingApprovedAmount() {
        assertThrows(IllegalStateException::class.java) {
            LoanDisbursementPlanBuilder.build(
                application.copy(approvedPrincipalPoisha = null), product, 26, 52,
                LocalDate.of(2027, 1, 8), ZoneId.of("Asia/Dhaka")
            )
        }
    }

    @Test fun rejectsUnsupportedFrequency() {
        assertThrows(IllegalStateException::class.java) {
            LoanDisbursementPlanBuilder.build(
                application, product.copy(repaymentFrequency = "DAILY"), 26, 52,
                LocalDate.of(2027, 1, 8), ZoneId.of("Asia/Dhaka")
            )
        }
    }
}
