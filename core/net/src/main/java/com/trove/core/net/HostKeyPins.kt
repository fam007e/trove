package com.trove.core.net

import java.io.File

/**
 * Trust on first use: remember each server's key fingerprint and refuse to
 * continue if it later changes. Lines are "host:port fingerprint".
 */
class HostKeyPins(private val store: File) {
    @Synchronized
    fun accept(host: String, port: Int, fingerprint: String): Boolean {
        val id = "$host:$port"
        val pinned = read()[id]
        if (pinned != null) return pinned == fingerprint
        store.appendText("$id $fingerprint\n")
        return true
    }

    @Synchronized
    fun forget(host: String, port: Int) {
        val kept = read() - "$host:$port"
        store.writeText(kept.entries.joinToString("") { "${it.key} ${it.value}\n" })
    }

    private fun read(): Map<String, String> =
        if (!store.exists()) emptyMap()
        else store.readLines().filter { ' ' in it }
            .associate { it.substringBefore(' ') to it.substringAfter(' ') }
}

class HostKeyChangedException(val host: String, val port: Int, val fingerprint: String) :
    java.io.IOException("The host key of $host:$port changed. New fingerprint: $fingerprint")
