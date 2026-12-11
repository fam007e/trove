package com.trove.core.net.cloud

import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * An OutputStream for providers whose upload API wants the whole body in one request.
 *
 * Bytes are spooled to a temp file (never held in memory, so a 200 MB video cannot exhaust the
 * heap) and sent by [upload] when the stream is closed. Nothing is sent if a write failed or
 * the size limit was exceeded, and the temp file is always removed.
 *
 * A zero-byte stream sends nothing: the placeholder created by createFile() is already empty.
 */
internal class BufferedUploadStream(
    private val maxBytes: Long,
    private val providerName: String,
    private val tempDir: File? = null,
    private val upload: suspend (File) -> Unit,
) : OutputStream() {
    private val file: File = File.createTempFile("trove-upload", ".part", tempDir)
    private val sink = file.outputStream().buffered(64 * 1024)
    private var written = 0L
    private var failed = false
    private var closed = false

    override fun write(b: Int) {
        write(byteArrayOf(b.toByte()), 0, 1)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        check(!closed) { "stream closed" }
        if (written + len > maxBytes) {
            failed = true
            discard()
            throw IOException(
                "$providerName accepts at most ${maxBytes / (1024 * 1024)} MB per upload from Trove; " +
                    "use the provider's own app for larger files"
            )
        }
        try {
            sink.write(b, off, len)
        } catch (e: IOException) {
            failed = true
            discard()
            throw e
        }
        written += len
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            if (failed) return
            sink.close()
            if (written > 0) runBlocking { upload(file) }
        } finally {
            discard()
        }
    }

    private fun discard() {
        runCatching { sink.close() }
        file.delete()
    }
}
