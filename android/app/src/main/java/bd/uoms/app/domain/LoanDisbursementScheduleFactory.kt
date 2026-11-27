package bd.uoms.app.domain

import bd.uoms.app.data.LoanEntity
import bd.uoms.app.data.LoanInstallmentEntity
import java.time.LocalDate
import java.time.ZoneId

/**
 * Converts a calculated quote and explicitly chosen calendar into Room rows.
 * Call only after the institution has approved the supplied calculation policy.
 */
object LoanDisbursementScheduleFactory {
    fun createInstallments(
        loan: LoanEntity,
        quote: LoanScheduleQuote,
        firstDueDate: LocalDate,
        interval: RepaymentInterval,
        zoneId: ZoneId
    ): List<LoanInstallmentEntity> {
        require(loan.principalPoisha == quote.totalPrincipalPoisha) {
            "Loan principal and calculated schedule do not match"
        }
        require(quote.installments.isNotEmpty()) { "Schedule cannot be empty" }

        val dates = RepaymentDateSchedule.generate(
            firstDueDate = firstDueDate,
            periodCount = quote.installments.size,
            interval = interval,
            zoneId = zoneId
        )
        return quote.installments.zip(dates).map { (amount, date) ->
            LoanInstallmentEntity(
                organizationId = loan.organizationId,
                branchId = loan.branchId,
                loanId = loan.id,
                installmentNumber = amount.installmentNumber,
                dueAtEpochMs = date.dueAtEpochMs,
                dueAmountPoisha = amount.totalDuePoisha,
                paidAmountPoisha = 0L,
                principalDuePoisha = amount.principalPoisha,
                interestDuePoisha = amount.interestPoisha,
                principalPaidPoisha = 0L,
                interestPaidPoisha = 0L,
                status = "DUE"
            )
        }
    }
}
