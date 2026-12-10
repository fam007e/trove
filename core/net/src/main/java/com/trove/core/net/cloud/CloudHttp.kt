package com.trove.core.net.cloud

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp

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
