package com.trove.core.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavEndpointTest {
    @Test fun tlsPortsUseHttps() {
        assertEquals("https://nas.example.com", WebDavEndpoint.baseUrl("nas.example.com", 443))
        assertEquals("https://nas.example.com:8443", WebDavEndpoint.baseUrl("nas.example.com", 8443))
        assertEquals("https://nas.example.com:5006", WebDavEndpoint.baseUrl("nas.example.com", 5006))
    }

    @Test fun otherPortsUseHttpWithPort() {
        assertEquals("http://192.168.1.5:8080", WebDavEndpoint.baseUrl("192.168.1.5", 8080))
        assertEquals("http://192.168.1.5", WebDavEndpoint.baseUrl("192.168.1.5", 80))
    }

    @Test fun localHostsMayUseHttp() {
        for (h in listOf("localhost", "127.0.0.1", "192.168.1.20", "10.0.0.2", "172.16.5.5", "169.254.1.1", "nas.local"))
            assertTrue(h, WebDavEndpoint.isLocalHost(h))
    }

    @Test fun publicHostsMayNot() {
        for (h in listOf("example.com", "8.8.8.8", "172.32.0.1", "192.169.1.1"))
            assertFalse(h, WebDavEndpoint.isLocalHost(h))
        assertNotNull(WebDavEndpoint.refusal("example.com", 8080))
        assertNotNull(WebDavEndpoint.refusal("8.8.8.8", 80))
    }

    @Test fun publicHostOverTlsAndLocalHostOverHttpAreAccepted() {
        assertNull(WebDavEndpoint.refusal("example.com", 443))
        assertNull(WebDavEndpoint.refusal("192.168.1.5", 8080))
    }
}
