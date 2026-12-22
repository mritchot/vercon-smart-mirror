package mirror.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.io.InputStream

class FetchTest {
    @Test
    fun bodyUpToTheLimitIsRead() {
        val text = "予定".repeat(5_000) // 30,000 bytes
        assertEquals(text, readBody(text.byteInputStream(), 30_000))
        assertThrows(IOException::class.java) { readBody(text.byteInputStream(), 29_999) }
    }

    /** One byte at a time, for good. */
    private class Drip : InputStream() {
        override fun read(): Int = 'x'.code
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            b[off] = 'x'.code.toByte()
            return 1
        }
    }

    @Test(timeout = 20_000)
    fun endlessBodyIsRefused() {
        assertThrows(IOException::class.java) { readBody(Drip(), 100_000) }
        assertThrows(IOException::class.java) { readBody(Drip(), Int.MAX_VALUE, maxMs = 50) }
    }
}
