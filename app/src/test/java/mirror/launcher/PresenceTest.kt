package mirror.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Probe results a minute apart, with five minutes as the away time. */
class PresenceTest {
    private val awayMs = 5 * 60_000L
    private val hour = 3_600_000L
    private var now = 100 * hour

    private fun PresenceTracker.answered(): Phone { now += 60_000; answer(now); return phone }
    private fun PresenceTracker.missed(times: Int, dark: Boolean = false): Phone {
        repeat(times) { now += 60_000; miss(now, dark, awayMs) }
        return phone
    }

    @Test
    fun aNewProcessWaitsForAnAnswer() {
        val fresh = PresenceTracker(away = false, answeredAt = null).apply { start(now) }
        assertEquals(Phone.UNKNOWN, fresh.phone)
        assertEquals(Phone.UNKNOWN, fresh.missed(4))
        assertEquals(Phone.AWAY, fresh.missed(1))
        assertEquals(Phone.HOME, fresh.answered())
        val left = PresenceTracker(away = true, answeredAt = now - hour).apply { start(now) }
        assertEquals("the saved absence stands", Phone.AWAY, left.missed(1))
        assertEquals(Phone.HOME, left.answered())
    }

    @Test
    fun missesOnALitPanelMeanAway() {
        val t = PresenceTracker(false, null).apply { start(now); answered() }
        assertEquals(Phone.HOME, t.missed(4))
        assertEquals(Phone.AWAY, t.missed(1))
    }

    @Test
    fun missesInTheDarkLeaveItOpen() {
        val t = PresenceTracker(false, null).apply { start(now); answered() }
        assertEquals("one or two are ordinary", Phone.HOME, t.missed(4, dark = true))
        assertEquals("a wake now shows no calendar", Phone.UNKNOWN, t.missed(600, dark = true))
        assertEquals("the away time starts on the lit panel", Phone.UNKNOWN, t.missed(4))
        assertEquals(Phone.AWAY, t.missed(1))
        assertEquals("the dark does not end an absence", Phone.AWAY, t.missed(600, dark = true))
    }

    @Test
    fun aLoopThatStoodStillDoesNotKeepItHome() {
        val t = PresenceTracker(false, null).apply { start(now); answered() }
        t.expire(now + awayMs - 1, awayMs)
        assertEquals(Phone.HOME, t.phone)
        t.expire(now + awayMs, awayMs)
        assertEquals(Phone.UNKNOWN, t.phone)
    }

    @Test
    fun aLongAbsenceNeedsMoreThanAnAnswer() {
        val t = PresenceTracker(false, null).apply { start(now) }
        assertFalse("never seen", t.longAbsent(now))
        t.answered()
        t.missed(5)
        assertFalse("a day at work", t.longAbsent(now + 11 * hour))
        assertTrue(t.longAbsent(now + 12 * hour))
        assertTrue("over a restart", PresenceTracker(true, now - 12 * hour).longAbsent(now))
        t.answered()
        assertFalse("home again", t.longAbsent(now + 12 * hour))
    }

    @Test
    fun presenceSwitchedOffAndOnGivesTheAwayTime() {
        val t = PresenceTracker(true, now - 48 * hour).apply { start(now); missed(5); off() }
        assertEquals(Phone.HOME, t.phone)
        now += 24 * hour
        t.start(now)
        assertFalse(t.longAbsent(now))
        assertEquals(Phone.HOME, t.missed(4))
        assertEquals(Phone.AWAY, t.missed(1))
    }
}
