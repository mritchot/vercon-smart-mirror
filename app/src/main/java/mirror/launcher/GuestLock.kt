package mirror.launcher

enum class Corner { TL, TR, BR, BL }

const val UNLOCK_TAPS = 8

/** Clockwise twice from the top left. It is public, so it only lasts until the owner sets another. */
val DEFAULT_CORNERS: List<Corner> = List(UNLOCK_TAPS) { Corner.entries[it % Corner.entries.size] }

const val PATTERN_GAP_MS = 6_000L
private const val WAIT_AFTER = 3
private const val FIRST_WAIT_MS = 30_000L
private const val LONGEST_WAIT_MS = 300_000L
private const val FORGET_MS = 3_600_000L

/**
 * The way out of the guest lock: a pattern of eight corners, where a pause over six seconds
 * starts over. Eight taps without a match are a failed try. The third in a row starts a wait in
 * which taps do nothing, 30 s at first and up to five minutes. A match or an hour clears the
 * count, which [save] keeps, so that a restart does not end a wait.
 */
class GuestLock(private var failed: Int, private var failedAt: Long, private val save: (failed: Int, at: Long) -> Unit) {
    private val taps = ArrayDeque<Corner>()
    private var tapsAt = 0L
    private var unmatched = 0

    /** Counts one tap at [now]; true when it completes [pattern]. */
    fun tap(corner: Corner, pattern: List<Corner>, now: Long): Boolean {
        if (now < failedAt) failedAt = now // the clock was set back
        if (now - failedAt >= FORGET_MS) failed = 0
        if (now - failedAt < waitMs()) return false
        if (now - tapsAt !in 0..PATTERN_GAP_MS) {
            taps.clear()
            unmatched = 0
        }
        tapsAt = now
        taps.addLast(corner)
        if (taps.size > UNLOCK_TAPS) taps.removeFirst()
        val matches = taps == pattern
        if (matches || ++unmatched == UNLOCK_TAPS) {
            unmatched = 0
            failed = if (matches) 0 else failed + 1
            failedAt = now
            if (matches) taps.clear()
            save(failed, failedAt)
        }
        return matches
    }

    private fun waitMs(): Long =
        if (failed < WAIT_AFTER) 0L else minOf(FIRST_WAIT_MS shl minOf(failed - WAIT_AFTER, 10), LONGEST_WAIT_MS)
}

/**
 * Adds a corner to a new pattern, which is tapped twice over. Both halves alike go to [save] and
 * end the entry with null; a second half that differs starts it over.
 */
fun enterCorner(entered: List<Corner>, corner: Corner, save: (List<Corner>) -> Unit): List<Corner>? {
    val taps = entered + corner
    if (taps.size < 2 * UNLOCK_TAPS) return taps
    val (first, second) = taps.chunked(UNLOCK_TAPS)
    if (first != second) return emptyList()
    save(first)
    return null
}

/** A stored pattern, one digit per corner; null when it is not one. */
fun cornersOf(digits: String): List<Corner>? =
    digits.mapNotNull { Corner.entries.getOrNull(it - '0') }.takeIf { it.size == UNLOCK_TAPS && digits.length == UNLOCK_TAPS }
