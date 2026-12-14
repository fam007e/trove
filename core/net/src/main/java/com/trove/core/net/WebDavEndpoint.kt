package com.trove.core.net

import java.net.InetAddress

/**
 * Decides the scheme for a WebDAV connection and whether sending Basic-auth
 * credentials over it is acceptable.
 *
 * Basic auth puts the password on the wire in base64. Over plain http that is
 * plaintext, so http is only allowed to hosts on the user's own network
 * (loopback, RFC 1918, link-local, `.local`), which is what Trove's own
 * WebDAV server and home NAS boxes use. Anything else must be https.
 */
object WebDavEndpoint {

    /** Ports that conventionally carry TLS. */
    private val TLS_PORTS = setOf(443, 5006, 8443)

    fun isTls(port: Int): Boolean = port in TLS_PORTS

    fun baseUrl(host: String, port: Int): String {
        val tls = isTls(port)
        val defaultPort = if (tls) 443 else 80
        return buildString {
            append(if (tls) "https://" else "http://")
            append(host)
            if (port != defaultPort && port != 80 && port != 443) append(":").append(port)
        }
    }

    /** True when sending credentials in clear text to [host] stays on a local network. */
    fun isLocalHost(host: String): Boolean {
        val h = host.trim().lowercase()
        if (h == "localhost" || h.endsWith(".local")) return true
        // Only literal IPs are classified; never resolve names here (DNS can lie, and this runs on the UI path).
        val literal = Regex("""^\d{1,3}(\.\d{1,3}){3}$""").matches(h) || h.contains(':')
        if (!literal) return false
        val addr = try { InetAddress.getByName(h) } catch (_: Exception) { return false }
        return addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress
    }

    /** null when the endpoint is acceptable, otherwise the reason it is refused. */
    fun refusal(host: String, port: Int): String? =
        if (isTls(port) || isLocalHost(host)) null
        else "Refusing to send the password to $host over plain http. Use an https port (for example 443 or 8443)."
}
