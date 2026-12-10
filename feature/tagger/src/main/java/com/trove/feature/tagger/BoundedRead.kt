package com.trove.feature.tagger

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Reads at most [max] bytes. (InputStream.readNBytes needs API 33; minSdk is 26.) */
internal fun readUpTo(input: InputStream, max: Int): ByteArray {
    val out = ByteArrayOutputStream(minOf(max, 8192))
    val buffer = ByteArray(8192)
    var left = max
    while (left > 0) {
        val n = input.read(buffer, 0, minOf(buffer.size, left))
        if (n < 0) break
        out.write(buffer, 0, n)
        left -= n
    }
    return out.toByteArray()
}
