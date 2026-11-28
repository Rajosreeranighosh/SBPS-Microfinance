package bd.uoms.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Locale

class MoneyTest {
    @Test
    fun parsesTakaExactlyIntoPoisha() {
        assertEquals(10_000L, Money.parseTakaToPoisha("100.00"))
        assertEquals(1_250L, Money.parseTakaToPoisha("12.5"))
        assertEquals(1_234_567L, Money.parseTakaToPoisha("12,345.67"))
    }

    @Test
    fun acceptsBengaliDigitsAtInputBoundary() {
        assertEquals(12_345L, Money.parseTakaToPoisha("১২৩.৪৫"))
    }

    @Test
    fun formatsPoishaAsTakaWithTwoDecimalPlaces() {
        assertEquals("৳1,234.50", Money.formatPoisha(123_450L, Locale.US))
        assertEquals("৳0.01", Money.formatPoisha(1L, Locale.US))
    }

    @Test
    fun convertsPoishaToExactEditableTakaString() {
        assertEquals("1234.50", Money.toTakaInputString(123_450L))
        assertEquals("0.01", Money.toTakaInputString(1L))
    }

    @Test
    fun rejectsMoreThanTwoMeaningfulFractionDigits() {
        assertThrows(IllegalArgumentException::class.java) {
            Money.parseTakaToPoisha("1.001")
        }
    }

    @Test
    fun rejectsNegativeAndMalformedInput() {
        assertThrows(IllegalArgumentException::class.java) {
            Money.parseTakaToPoisha("-1.00")
        }
        assertThrows(IllegalArgumentException::class.java) {
            Money.parseTakaToPoisha("1,2,3")
        }
    }

    @Test
    fun rejectsOverflowInsteadOfRounding() {
        assertThrows(ArithmeticException::class.java) {
            Money.parseTakaToPoisha("999999999999999999999999")
        }
    }
}
