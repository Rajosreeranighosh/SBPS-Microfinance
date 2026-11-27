package bd.uoms.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoanScheduleCalculatorTest {
    @Test
    fun flatScheduleAllocatesExactPrincipalAndInterest() {
        val quote = LoanScheduleCalculator.calculate(
            principalPoisha = 100_000,
            policy = LoanSchedulePolicy(
                annualRateBasisPoints = 1_200,
                periodCount = 12,
                periodsPerYear = 12,
                interestMethod = LoanInterestMethod.FLAT
            )
        )

        assertEquals(100_000L, quote.totalPrincipalPoisha)
        assertEquals(12_000L, quote.totalInterestPoisha)
        assertEquals(112_000L, quote.totalDuePoisha)
        assertEquals(12, quote.installments.size)
        assertEquals(100_000L, quote.installments.sumOf { it.principalPoisha })
    }

    @Test
    fun reducingBalanceInterestFallsAsPrincipalIsRepaid() {
        val quote = LoanScheduleCalculator.calculate(
            principalPoisha = 120_000,
            policy = LoanSchedulePolicy(
                annualRateBasisPoints = 1_200,
                periodCount = 12,
                periodsPerYear = 12,
                interestMethod = LoanInterestMethod.REDUCING
            )
        )

        assertEquals(12, quote.installments.size)
        assertTrue(quote.installments.first().interestPoisha > quote.installments.last().interestPoisha)
        assertEquals(120_000L, quote.totalPrincipalPoisha)
    }

    @Test
    fun zeroRateProducesPrincipalOnlySchedule() {
        val quote = LoanScheduleCalculator.calculate(
            10_001,
            LoanSchedulePolicy(0, 3, 12, LoanInterestMethod.FLAT)
        )

        assertEquals(0L, quote.totalInterestPoisha)
        assertEquals(10_001L, quote.totalPrincipalPoisha)
        assertEquals(10_001L, quote.totalDuePoisha)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroPrincipal() {
        LoanScheduleCalculator.calculate(0, LoanSchedulePolicy(1_000, 12, 12, LoanInterestMethod.FLAT))
    }
}
