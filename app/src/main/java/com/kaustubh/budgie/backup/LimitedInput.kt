package com.kaustubh.budgie.backup

import java.io.ByteArrayOutputStream
import java.io.InputStream

fun InputStream.readLimited(maxBytes: Int): ByteArray {
    require(maxBytes > 0)
    val output = ByteArrayOutputStream(minOf(maxBytes, 16 * 1024))
    val buffer = ByteArray(8 * 1024)
    while (output.size() <= maxBytes) {
        val count = read(buffer, 0, minOf(buffer.size, maxBytes + 1 - output.size()))
        if (count < 0) return output.toByteArray()
        output.write(buffer, 0, count)
    }
    throw IllegalArgumentException("Backup is larger than ${maxBytes / (1024 * 1024)} MB")
}
