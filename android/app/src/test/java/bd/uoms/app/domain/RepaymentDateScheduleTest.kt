package bd.uoms.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class RepaymentDateScheduleTest {
    private val dhaka = ZoneId.of("Asia/Dhaka")

    @Test
    fun weeklyDatesAdvanceBySevenDays() {
        val dates = RepaymentDateSchedule.generate(
            LocalDate.of(2026, 1, 5), 3, RepaymentInterval.WEEKLY, dhaka
        )

        assertEquals(
            listOf(LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 12), LocalDate.of(2026, 1, 19)),
            dates.map { it.dueDate }
        )
        assertTrue(dates.zipWithNext().all { (a, b) -> b.dueAtEpochMs > a.dueAtEpochMs })
    }

    @Test
    fun monthlyDatesStayAnchoredAtOriginalDayWherePossible() {
        val dates = RepaymentDateSchedule.generate(
            LocalDate.of(2026, 1, 31), 3, RepaymentInterval.MONTHLY, dhaka
        )

        assertEquals(
            listOf(
                LocalDate.of(2026, 1, 31),
                LocalDate.of(2026, 2, 28),
                LocalDate.of(2026, 3, 31)
            ),
            dates.map { it.dueDate }
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptySchedule() {
        RepaymentDateSchedule.generate(
            LocalDate.of(2026, 1, 1), 0, RepaymentInterval.WEEKLY, dhaka
        )
    }
}
