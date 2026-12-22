package mirror.launcher

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * Reads a whole reply as UTF-8 text. One longer than [maxBytes] is an error, and so is one that
 * is still arriving after [maxMs]: a read timeout alone lets a slow server hold the reader for good.
 */
internal fun readBody(input: InputStream, maxBytes: Int, maxMs: Long = 120_000): String {
    val began = System.nanoTime()
    val body = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (true) {
        val n = input.read(buf)
        if (n < 0) return body.toString("UTF-8")
        body.write(buf, 0, n)
        if (body.size() > maxBytes) throw IOException("the reply is too long")
        if (System.nanoTime() - began > maxMs * 1_000_000) throw IOException("the reply takes too long")
    }
}
