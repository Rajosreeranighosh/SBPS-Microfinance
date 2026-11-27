package bd.uoms.app.domain

import java.math.BigDecimal
import java.math.RoundingMode

enum class LoanInterestMethod { FLAT, REDUCING }

data class LoanSchedulePolicy(
    val annualRateBasisPoints: Int,
    val periodCount: Int,
    val periodsPerYear: Int,
    val interestMethod: LoanInterestMethod,
    val roundingMode: RoundingMode = RoundingMode.HALF_UP
) {
    init {
        require(annualRateBasisPoints >= 0) { "Annual rate cannot be negative" }
        require(periodCount > 0) { "Period count must be positive" }
        require(periodsPerYear > 0) { "Periods per year must be positive" }
    }
}

data class LoanInstallmentQuote(
    val installmentNumber: Int,
    val principalPoisha: Long,
    val interestPoisha: Long
) {
    val totalDuePoisha: Long
        get() = Math.addExact(principalPoisha, interestPoisha)
}

data class LoanScheduleQuote(
    val installments: List<LoanInstallmentQuote>,
    val totalPrincipalPoisha: Long,
    val totalInterestPoisha: Long,
    val totalDuePoisha: Long
)

/**
 * Pure schedule calculator. The caller must supply the institution-approved
 * period count and periods-per-year convention; this class does not infer dates,
 * grace periods, fees, penalties, or payment allocation.
 */
object LoanScheduleCalculator {
    fun calculate(principalPoisha: Long, policy: LoanSchedulePolicy): LoanScheduleQuote {
        require(principalPoisha > 0) { "Principal must be positive" }

        val principal = principalPoisha
        val count = policy.periodCount
        val principalBase = principal / count
        val principalRemainder = principal % count

        val rateNumerator = BigDecimal(policy.annualRateBasisPoints.toLong())
        val rateDenominator = BigDecimal(10_000L).multiply(BigDecimal(policy.periodsPerYear.toLong()))

        val flatTotalInterest = if (policy.interestMethod == LoanInterestMethod.FLAT) {
            BigDecimal(principal).multiply(rateNumerator)
                .multiply(BigDecimal(count))
                .divide(rateDenominator, 0, policy.roundingMode).longValueExact()
        } else 0L

        val flatInterestBase = if (count == 0) 0L else flatTotalInterest / count
        val flatInterestRemainder = if (count == 0) 0L else flatTotalInterest % count
        var remainingPrincipal = principal

        val rows = (1..count).map { index ->
            val principalPart = principalBase + if (index <= principalRemainder) 1L else 0L
            val interestPart = when (policy.interestMethod) {
                LoanInterestMethod.FLAT ->
                    flatInterestBase + if (index <= flatInterestRemainder) 1L else 0L
                LoanInterestMethod.REDUCING ->
                    BigDecimal(remainingPrincipal).multiply(rateNumerator)
                        .divide(rateDenominator, 0, policy.roundingMode).longValueExact()
            }
            remainingPrincipal = Math.subtractExact(remainingPrincipal, principalPart)
            LoanInstallmentQuote(index, principalPart, interestPart)
        }

        val totalInterest = rows.fold(0L) { total, row -> Math.addExact(total, row.interestPoisha) }
        val totalDue = rows.fold(0L) { total, row -> Math.addExact(total, row.totalDuePoisha) }
        check(rows.sumOf { it.principalPoisha } == principal) { "Principal allocation mismatch" }
        check(remainingPrincipal == 0L) { "Schedule did not repay all principal" }

        return LoanScheduleQuote(rows, principal, totalInterest, totalDue)
    }
}
