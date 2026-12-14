package com.trove.core.net.cloud

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.http.ContentType
import io.ktor.http.content.OutgoingContent
import io.ktor.util.cio.readChannel
import io.ktor.utils.io.ByteReadChannel
import java.io.File

/**
 * One HTTP client for every cloud item.
 *
 * Two problems with the old `private val httpClient = HttpClient(OkHttp)` in each item:
 *  - every listed file created its own client, i.e. its own thread pool and connection pool,
 *    and none was ever closed (a 1000-entry folder meant 1000 clients);
 *  - a default Ktor client does not fail on 4xx/5xx. A failed download therefore returned the
 *    provider's JSON error page as if it were the file, and a failed DELETE returned success.
 *
 * `expectSuccess` turns every non-2xx answer into an exception before any body is handed out,
 * which the callers' existing try/catch reports as a Failure.
 */
internal object CloudHttp {
    val client: HttpClient by lazy { HttpClient(OkHttp) { expectSuccess = true } }
}

/** Streams a file as a request body (with Content-Length), so large uploads never sit in memory. */
internal fun fileBody(file: File, type: ContentType = ContentType.Application.OctetStream): OutgoingContent =
    object : OutgoingContent.ReadChannelContent() {
        override val contentLength: Long = file.length()
        override val contentType: ContentType = type
        override fun readFrom(): ByteReadChannel = file.readChannel()
    }
