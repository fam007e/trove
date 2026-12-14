package com.trove.ui.browse

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

object TextFiles {
    /** An EditText becomes unusable well before this. */
    const val MAX_BYTES = 2L * 1024 * 1024

    /**
     * Strict UTF-8, or null. A lenient decode turns unknown bytes into U+FFFD,
     * and saving would then write that damage back to disk.
     */
    fun decode(bytes: ByteArray): String? {
        if (bytes.any { it == 0.toByte() }) return null
        return try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            null
        }
    }

    /** Write beside the target, then rename: a failed save keeps the old file. */
    fun replace(target: File, bytes: ByteArray): Boolean {
        val temp = File(target.parentFile, ".${target.name}.trove-save")
        return try {
            temp.writeBytes(bytes)
            temp.renameTo(target)
        } catch (_: java.io.IOException) {
            false
        } finally {
            temp.delete()
        }
    }
}
