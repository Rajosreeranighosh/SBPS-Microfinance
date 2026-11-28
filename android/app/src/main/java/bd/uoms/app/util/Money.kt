package bd.uoms.app.util

import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale

/**
 * Money boundary for UOMS.
 *
 * Persist, calculate and synchronize integer poisha. Convert to/from Taka
 * only at the presentation/input boundary: 100 poisha = ৳1.00.
 */
object Money {
    private const val POISHA_PER_TAKA = 100L

    /** Parses a non-negative Taka amount exactly; rejects fractions below one poisha. */
    fun parseTakaToPoisha(input: String): Long {
        val normalized = normalizeDigits(input).replace(" ", "").trim()
        require(normalized.isNotEmpty()) { "Amount is required" }
        require(Regex("^(?:\\d+|\\d{1,3}(?:,\\d{3})+)(?:\\.\\d{1,2})?$").matches(normalized)) {
            "Enter a valid Taka amount with correctly grouped commas and at most two decimal places"
        }
        val taka = BigDecimal(normalized.replace(",", ""))
        return taka.multiply(BigDecimal.valueOf(POISHA_PER_TAKA)).longValueExact()
    }

    /** Converts integer poisha to an ungrouped decimal Taka string for editable fields. */
    fun toTakaInputString(poisha: Long): String = BigDecimal.valueOf(poisha, 2).toPlainString()

    /** Formats integer poisha as Taka with exactly two fractional digits. */
    fun formatPoisha(poisha: Long, locale: Locale = Locale("en", "BD")): String {
        val amount = BigDecimal.valueOf(poisha, 2)
        val negative = amount.signum() < 0
        val formatter = NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
            isGroupingUsed = true
        }
        val formatted = formatter.format(amount.abs())
        return if (negative) "-৳$formatted" else "৳$formatted"
    }

    private fun normalizeDigits(value: String): String = buildString(value.length) {
        value.forEach { character ->
            val digit = Character.digit(character, 10)
            append(if (digit >= 0) digit.toString() else character)
        }
    }
}
