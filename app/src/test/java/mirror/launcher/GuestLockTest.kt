package mirror.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuestLockTest {
    private val own = cornersOf("02113320")!!
    private var now = 1_790_000_000_000L
    private var saved = 0 to 0L
    private var lock = GuestLock(0, 0L) { failed, at -> saved = failed to at }

    /** Taps the corners half a second apart; true when one of them unlocks. */
    private fun tap(digits: String): Boolean = digits.map { now += 500; lock.tap(Corner.entries[it - '0'], own, now) }.any { it }

    @Test
    fun onlyTheOwnPatternUnlocks() {
        assertFalse("the default one", tap("01230123"))
        assertTrue(tap("02113320"))
        assertFalse("it does not count twice", tap("0"))
        assertTrue("a wrong tap before it", tap("3" + "02113320"))
    }

    @Test
    fun aPauseStartsOver() {
        assertFalse(tap("0211"))
        now += PATTERN_GAP_MS
        assertFalse(tap("3320"))
        assertTrue(tap("02113320"))
    }

    @Test
    fun failedTriesMakeTheNextOneWait() {
        for (seconds in listOf(30, 60, 120, 240, 300, 300)) {
            // Two tries are free at first; each later wait follows one more.
            repeat(if (seconds == 30) 3 else 1) { assertFalse(tap("33333333")) }
            now = saved.second + seconds * 1_000L - 8 * 500 - 1
            assertFalse("within $seconds s", tap("02113320"))
            now = saved.second + seconds * 1_000L
        }
        assertTrue(tap("02113320"))
        assertEquals("a match clears the count", 0, saved.first)
    }

    @Test
    fun aRestartKeepsTheWait() {
        repeat(3) { tap("33333333") }
        lock = GuestLock(saved.first, saved.second) { _, _ -> }
        assertFalse(tap("02113320"))
        now -= 86_400_000L // the clock set back: the wait begins again, and no more than that
        assertFalse(tap("02113320"))
        now += 30_000L
        assertTrue(tap("02113320"))
    }

    @Test
    fun anHourForgetsFailedTries() {
        repeat(3) { tap("33333333") }
        now += 3_600_000L
        repeat(2) { assertFalse(tap("33333333")) }
        assertTrue(tap("02113320"))
    }

    @Test
    fun aNewPatternIsTappedTwice() {
        fun enter(digits: String, save: (List<Corner>) -> Unit): List<Corner>? =
            digits.fold(emptyList<Corner>() as List<Corner>?) { entered, d -> enterCorner(entered!!, Corner.entries[d - '0'], save) }
        var kept: List<Corner>? = null
        assertEquals("a second half that differs starts over", emptyList<Corner>(), enter("02113320" + "02113321") { kept = it })
        assertNull(kept)
        assertNull(enter("02113320" + "02113320") { kept = it })
        assertEquals(own, kept)
    }

    @Test
    fun aDamagedPatternIsNoPattern() {
        for (digits in listOf("", "0123", "012301234", "01230129", "0123012x")) assertNull(digits, cornersOf(digits))
        assertEquals(DEFAULT_CORNERS, cornersOf("01230123"))
    }
}
