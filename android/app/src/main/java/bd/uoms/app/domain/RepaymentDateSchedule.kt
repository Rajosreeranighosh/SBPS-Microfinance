package bd.uoms.app.domain

import java.time.LocalDate
import java.time.ZoneId

enum class RepaymentInterval { WEEKLY, MONTHLY }

data class DatedInstallment(
    val installmentNumber: Int,
    val dueDate: LocalDate,
    val dueAtEpochMs: Long
)

/**
 * Generates calendar due dates from an explicitly supplied first due date.
 * Monthly dates are calculated from the original anchor date (e.g. Jan 31,
 * Feb 28, Mar 31), avoiding cumulative month-end drift.
 */
object RepaymentDateSchedule {
    fun generate(
        firstDueDate: LocalDate,
        periodCount: Int,
        interval: RepaymentInterval,
        zoneId: ZoneId
    ): List<DatedInstallment> {
        require(periodCount > 0) { "Period count must be positive" }
        return (1..periodCount).map { number ->
            val date = when (interval) {
                RepaymentInterval.WEEKLY -> firstDueDate.plusWeeks((number - 1).toLong())
                RepaymentInterval.MONTHLY -> firstDueDate.plusMonths((number - 1).toLong())
            }
            DatedInstallment(
                installmentNumber = number,
                dueDate = date,
                dueAtEpochMs = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
            )
        }
    }
}
