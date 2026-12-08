package com.deeper.download.core

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** The whole stream, or null when it holds more than [maxBytes] (reading stops there). */
fun readAtMost(input: InputStream, maxBytes: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) return out.toByteArray()
        if (out.size() + n > maxBytes) return null
        out.write(buffer, 0, n)
    }
}
