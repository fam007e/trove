package com.trove.server.ftp

import com.trove.core.fs.LocalFileItem
import com.trove.server.ftp.commands.DeleCommand
import com.trove.server.ftp.commands.PwdCommand
import com.trove.server.ftp.commands.RmdCommand
import com.trove.server.ftp.commands.SizeCommand
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.StringWriter
import java.net.Socket
import java.nio.file.Files

class FtpJailTest {
    @Test
    fun commandsCannotLeaveTheSharedRoot() = runBlocking {
        val outer = Files.createTempDirectory("ftp").toFile()
        val secret = File(outer, "secret").apply { writeText("x") }
        val shared = File(outer, "shared").apply { mkdir() }
        val root = LocalFileItem(shared)
        val session = FtpSession(root, root, Socket())
        val out = StringWriter()

        SizeCommand().execute(session, "../secret", out)
        DeleCommand().execute(session, "../secret", out)
        RmdCommand().execute(session, ".", out)
        RmdCommand().execute(session, "/", out)
        PwdCommand().execute(session, "", out)

        assertTrue(secret.exists())
        assertTrue(shared.exists())
        assertTrue("213" !in out.toString())
        assertTrue("257 \"/\"" in out.toString())
    }
}
