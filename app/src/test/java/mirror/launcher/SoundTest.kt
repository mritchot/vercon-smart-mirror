package mirror.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

/** The microphone test's peak, from reads that return what AudioRecord returns. */
class SoundTest {
    /** The peak of 3,000 samples, where each read brings the next of [counts] with [sample] in it. */
    private fun peak(sample: Int, vararg counts: Int): Int {
        val left = counts.toMutableList()
        return Sound.peakOf(3_000) { buf -> buf.fill(sample.toShort()); left.removeAt(0) }
    }

    @Test
    fun aFailedReadIsNotSilence() {
        assertEquals("an error code first", -1, peak(0, -6))
        assertEquals("an error code later", -1, peak(900, 1_600, -6))
        assertEquals("no samples at all", -1, peak(0, 0))
    }

    @Test
    fun samplesGiveTheirPeak() {
        assertEquals("a muted microphone", 0, peak(0, 1_600, 1_600))
        assertEquals(900, peak(-900, 1_600, 1_600))
        assertEquals("cut short", 900, peak(900, 1_600, 0))
        assertEquals("the lowest sample", 32_768, peak(-32_768, 1_600, 1_600))
    }
}
