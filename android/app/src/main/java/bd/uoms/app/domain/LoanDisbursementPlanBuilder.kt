package bd.uoms.app.domain

import bd.uoms.app.data.LoanApplicationEntity
import bd.uoms.app.data.LoanProductEntity
import java.time.LocalDate
import java.time.ZoneId

/**
 * Validates an approved application and creates a previewable disbursement plan.
 * Period count and periods/year are explicit because a product's term in months
 * does not by itself define an institution's weekly/monthly installment policy.
 */
data class LoanDisbursementPlan(
    val applicationId: String,
    val productId: String,
    val principalPoisha: Long,
    val policy: LoanSchedulePolicy,
    val quote: LoanScheduleQuote,
    val firstDueDate: LocalDate,
    val interval: RepaymentInterval,
    val zoneId: ZoneId
) {
    val totalDuePoisha: Long get() = quote.totalDuePoisha
}

object LoanDisbursementPlanBuilder {
    fun build(
        application: LoanApplicationEntity,
        product: LoanProductEntity,
        periodCount: Int,
        periodsPerYear: Int,
        firstDueDate: LocalDate,
        zoneId: ZoneId
    ): LoanDisbursementPlan {
        require(application.status == "APPROVED") { "Only approved applications can be planned for disbursement" }
        require(application.organizationId == product.organizationId) { "Application and product organization mismatch" }
        require(application.productId == product.id) { "Application product mismatch" }
        require(product.status == "ACTIVE") { "Loan product is not active" }
        val principal = application.approvedPrincipalPoisha
            ?: error("Approved principal is missing")
        require(principal > 0) { "Approved principal must be positive" }
        require(product.annualRateBasisPoints >= 0) { "Annual rate cannot be negative" }

        val interval = when (product.repaymentFrequency) {
            "WEEKLY" -> RepaymentInterval.WEEKLY
            "MONTHLY" -> RepaymentInterval.MONTHLY
            else -> error("Unsupported repayment frequency: ${product.repaymentFrequency}")
        }
        val method = when (product.interestMethod) {
            "FLAT" -> LoanInterestMethod.FLAT
            "REDUCING" -> LoanInterestMethod.REDUCING
            else -> error("Unsupported interest method: ${product.interestMethod}")
        }
        val policy = LoanSchedulePolicy(
            annualRateBasisPoints = product.annualRateBasisPoints,
            periodCount = periodCount,
            periodsPerYear = periodsPerYear,
            interestMethod = method
        )
        val quote = LoanScheduleCalculator.calculate(principal, policy)
        RepaymentDateSchedule.generate(firstDueDate, periodCount, interval, zoneId)

        return LoanDisbursementPlan(
            applicationId = application.id,
            productId = product.id,
            principalPoisha = principal,
            policy = policy,
            quote = quote,
            firstDueDate = firstDueDate,
            interval = interval,
            zoneId = zoneId
        )
    }
}
