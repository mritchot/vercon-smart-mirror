package mirror.launcher

import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/** What the store keeps for the next process. A relaunch kills this one at once. */
class StoreTest {
    /** Preferences on disk: each store reads them as a new process does, and only a commit is sure to reach them. */
    private class Disk : ContextWrapper(null) {
        private val saved = HashMap<String, Any?>()

        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            val live = HashMap(saved)
            val editor = fake(SharedPreferences.Editor::class.java) { self, method, args ->
                when (method) {
                    "commit" -> { saved.putAll(live); true }
                    "apply" -> null
                    else -> { live[args[0] as String] = args[1]; self }
                }
            }
            return fake(SharedPreferences::class.java) { _, method, args -> if (method == "edit") editor else live[args[0]] ?: args[1] }
        }

        private fun <T> fake(type: Class<T>, call: (Any, String, Array<Any?>) -> Any?): T =
            type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { self, method, args -> call(self, method.name, args ?: emptyArray()) })!!
    }

    private val disk = Disk()

    @Test
    fun lockAndAbsenceOutliveTheProcess() {
        assertFalse(ConfigStore(disk).locked())
        assertFalse(ConfigStore(disk).away())
        ConfigStore(disk).run { setLocked(true); setAway(true); setLastSeen(5L); setFailedUnlocks(3, 7L) }
        with(ConfigStore(disk)) {
            assertTrue(locked())
            assertTrue(away())
            assertEquals(5L, lastSeen())
            assertEquals(3 to 7L, failedUnlocks() to failedUnlockAt())
        }
        ConfigStore(disk).setLocked(false)
        assertFalse(ConfigStore(disk).locked())
    }

    @Test
    fun outageRelaunchesOnceBeforeThePanelGoesDark() {
        val first = 1_790_000_000_000L
        assertTrue(relaunchDue(first, ConfigStore(disk).lastRelaunch(), ConfigValues()))
        ConfigStore(disk).setLastRelaunch(first)
        val last = ConfigStore(disk).lastRelaunch()
        for ((dim, sleep) in listOf(20 to 30, 180 to 0, 0 to 240)) {
            val cfg = ConfigValues(dimMinutes = dim, sleepMinutes = sleep)
            assertFalse("the next four failures", relaunchDue(first + 6 * 60_000L, last, cfg))
            assertFalse("just dark", relaunchDue(first + maxOf(dim, sleep) * 60_000L, last, cfg))
            assertTrue("hours later", relaunchDue(first + 5 * 3_600_000L, last, cfg))
        }
        assertTrue("clock set back", relaunchDue(first - 1, last, ConfigValues()))
    }
}
