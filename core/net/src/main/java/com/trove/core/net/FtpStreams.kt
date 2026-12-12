package com.trove.core.net

import org.apache.commons.net.ftp.FTPClient
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/*
 * FTP uses two connections. Closing the data stream is only half a transfer:
 * the server then sends "226" (or an error) on the control connection, and
 * completePendingCommand() must read it. Skip it and every later command reads
 * the previous command's reply. close() is the one place every caller reaches.
 */
internal fun FTPClient.finishTransfer() {
    if (!completePendingCommand()) throw IOException("FTP transfer failed: $replyString")
}

internal class FtpDownloadStream(data: InputStream, private val client: FTPClient) : FilterInputStream(data) {
    private var closed = false
    override fun close() {
        if (closed) return
        closed = true
        super.close()
        client.finishTransfer()
    }
}

internal class FtpUploadStream(private val data: OutputStream, private val client: FTPClient) : FilterOutputStream(data) {
    private var closed = false

    // FilterOutputStream would otherwise write one byte at a time.
    override fun write(b: ByteArray, off: Int, len: Int) = data.write(b, off, len)

    override fun close() {
        if (closed) return
        closed = true
        super.close()
        client.finishTransfer()
    }
}
