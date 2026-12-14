package com.trove.server.ftp.commands

import com.trove.server.ftp.isRoot
import com.trove.server.ftp.resolveParent
import com.trove.server.ftp.resolvePath

import com.trove.core.fs.Result
import com.trove.server.ftp.FtpSession
import java.io.Writer

class DeleCommand : FtpCommand {
    override suspend fun execute(session: FtpSession, argument: String, writer: Writer) {
        val result = session.resolvePath(argument)
        if (result is Result.Success) {
            val item = result.value
            if (item.isDirectory) {
                writer.writeResponse(550, "Item is a directory.")
            } else {
                when (val deleteResult = item.delete()) {
                    is Result.Success -> writer.writeResponse(250, "File deleted.")
                    is Result.Failure -> writer.writeResponse(550, "Delete failed: ${deleteResult.exception.message}")
                }
            }
        } else {
            writer.writeResponse(550, "File not found.")
        }
    }
}

class MkdCommand : FtpCommand {
    override suspend fun execute(session: FtpSession, argument: String, writer: Writer) {
        val made = session.resolveParent(argument).flatMap { (parent, name) -> parent.createDirectory(name) }
        when (val result = made) {
            is Result.Success -> writer.writeResponse(257, "\"$argument\" created.")
            is Result.Failure -> writer.writeResponse(550, "Create directory failed: ${result.exception.message}")
        }
    }
}

class RmdCommand : FtpCommand {
    override suspend fun execute(session: FtpSession, argument: String, writer: Writer) {
        val result = session.resolvePath(argument)
        if (result is Result.Success) {
            val item = result.value
            if (session.isRoot(item)) {
                writer.writeResponse(550, "Cannot remove the root directory.")
            } else if (!item.isDirectory) {
                writer.writeResponse(550, "Item is not a directory.")
            } else {
                when (val deleteResult = item.delete()) {
                    is Result.Success -> writer.writeResponse(250, "Directory removed.")
                    is Result.Failure -> writer.writeResponse(550, "Remove failed: ${deleteResult.exception.message}")
                }
            }
        } else {
            writer.writeResponse(550, "Directory not found.")
        }
    }
}

class RnfrCommand : FtpCommand {
    override suspend fun execute(session: FtpSession, argument: String, writer: Writer) {
        val result = session.resolvePath(argument)
        if (result is Result.Success) {
            if (session.isRoot(result.value)) {
                writer.writeResponse(550, "Cannot rename the root directory.")
                return
            }
            session.renameFrom = result.value
            writer.writeResponse(350, "File exists, ready for destination name.")
        } else {
            writer.writeResponse(550, "File not found.")
        }
    }
}

class RntoCommand : FtpCommand {
    override suspend fun execute(session: FtpSession, argument: String, writer: Writer) {
        val from = session.renameFrom
        if (from == null) {
            writer.writeResponse(503, "Bad sequence of commands.")
            return
        }

        when (val target = session.resolveParent(argument)) {
            is Result.Success -> {
                val (destDir, newName) = target.value
                when (val result = from.moveTo(destDir, newName)) {
                    is Result.Success -> {
                        session.renameFrom = null
                        writer.writeResponse(250, "Rename successful.")
                    }
                    is Result.Failure -> {
                        writer.writeResponse(550, "Rename failed: ${result.exception.message}")
                    }
                }
            }
            is Result.Failure -> {
                writer.writeResponse(550, "Target directory not found: ${target.exception.message}")
            }
        }
    }
}
