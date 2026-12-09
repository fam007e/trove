package com.trove.core.net

import com.trove.core.fs.Result
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavSafetyTest {

    private class Seen(val method: String, val url: String, val headers: Map<String, String>)

    private fun item(seen: MutableList<Seen>, existing: Set<String>): WebDavFileItem {
        val engine = MockEngine { req ->
            seen += Seen(req.method.value, req.url.toString(), req.headers.entries().associate { it.key to it.value.first() })
            when (req.method.value) {
                "PROPFIND" -> if (req.url.encodedPath in existing)
                    respond("<D:multistatus xmlns:D=\"DAV:\"/>", HttpStatusCode.MultiStatus)
                else respond("", HttpStatusCode.NotFound)
                "MOVE", "PUT" -> respond("", HttpStatusCode.Created)
                else -> respond("", HttpStatusCode.InternalServerError)
            }
        }
        return WebDavFileItem(HttpClient(engine), "https://nas.example.com", "/dav/dir", "dir", _isDirectory = true)
    }

    @Test fun createFileRefusesAnExistingName() = runBlocking {
        val seen = mutableListOf<Seen>()
        val res = item(seen, setOf("/dav/dir/a.txt")).createFile("a.txt")
        assertTrue(res is Result.Failure)
        assertTrue("no PUT may be sent", seen.none { it.method == "PUT" })
    }

    @Test fun createFileSendsOneSlashAfterSchemeAndIfNoneMatch() = runBlocking {
        val seen = mutableListOf<Seen>()
        val res = item(seen, emptySet()).createFile("new.txt")
        assertTrue(res is Result.Success)
        val put = seen.first { it.method == "PUT" }
        assertEquals("https://nas.example.com/dav/dir/new.txt", put.url)
        assertEquals("*", put.headers.entries.first { it.key.equals("If-None-Match", true) }.value)
    }

    @Test fun moveNeverOverwrites() = runBlocking {
        val seen = mutableListOf<Seen>()
        val file = WebDavFileItem(
            HttpClient(MockEngine { req ->
                seen += Seen(req.method.value, req.url.toString(), req.headers.entries().associate { it.key to it.value.first() })
                respond("", HttpStatusCode.Created)
            }),
            "https://nas.example.com", "/dav/dir/a.txt", "a.txt"
        )
        file.rename("b.txt")
        val mv = seen.first { it.method == "MOVE" }
        assertEquals("F", mv.headers.entries.first { it.key.equals("Overwrite", true) }.value)
        assertEquals("https://nas.example.com/dav/dir/b.txt", mv.headers.entries.first { it.key.equals("Destination", true) }.value)
    }
}
