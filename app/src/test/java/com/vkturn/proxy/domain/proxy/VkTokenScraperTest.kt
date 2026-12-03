package com.vkturn.proxy.domain.proxy

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference

class VkTokenScraperTest {

    @Test
    fun parsesPermanentTokenFromFragment() {
        val payload = VkTokenScraper.parseFragment(
            "https://oauth.vk.ru/blank.html#access_token=vk1.a.token&expires_in=0&user_id=42"
        )
        assertEquals("vk1.a.token", payload?.token)
        assertEquals(42L, payload?.userId)
        assertEquals(0L, payload?.expiresIn)
    }

    @Test
    fun parsesTokenFromQueryWhenFragmentIsAbsent() {
        val payload = VkTokenScraper.parseFragment(
            "https://oauth.vk.ru/blank.html?access_token=vk1.a.token&expires_in=86400&user_id=7"
        )
        assertEquals("vk1.a.token", payload?.token)
        assertEquals(7L, payload?.userId)
        assertEquals(86_400L, payload?.expiresIn)
    }

    @Test
    fun decodesUrlEncodedToken() {
        val payload = VkTokenScraper.parseFragment(
            "https://oauth.vk.ru/blank.html#access_token=vk1.a%2Bb%2Fc&expires_in=0&user_id=1"
        )
        assertEquals("vk1.a+b/c", payload?.token)
    }

    @Test
    fun preservesLiteralPlusInToken() {
        val payload = VkTokenScraper.parseFragment(
            "https://oauth.vk.ru/blank.html#access_token=vk1.a+b&expires_in=0&user_id=1"
        )
        assertEquals("vk1.a+b", payload?.token)
    }

    @Test
    fun rejectsPagesWithoutAccessToken() {
        assertNull(VkTokenScraper.parseFragment("https://oauth.vk.ru/blank.html#error=access_denied"))
        assertNull(VkTokenScraper.parseFragment("https://oauth.vk.ru/blank.html"))
        assertNull(VkTokenScraper.parseFragment("https://oauth.vk.ru/blank.html#access_token=&user_id=1"))
    }

    @Test
    fun detectsSilentTokenPayload() {
        val fragment = "payload=%7B%22type%22%3A%22silent_token%22%2C%22token%22%3A%22x%22%7D"
        assertTrue(VkTokenScraper.parseSilentPayload(fragment))
        assertFalse(VkTokenScraper.parseSilentPayload("payload=%7B%22type%22%3A%22other%22%7D"))
        assertFalse(VkTokenScraper.parseSilentPayload("access_token=x"))
    }

    @Test
    fun oauthUrlUsesImplicitFlowAndPermanentToken() {
        val fallback = VkTokenScraper.OAUTH_AUTH_URL
        assertTrue(fallback.startsWith("https://oauth.vk.ru/authorize?"))
        assertTrue(fallback.contains("response_type=token"))
        assertTrue(fallback.contains("revoke=1"))
        assertTrue(fallback.contains("client_id=7793118"))
        assertTrue(fallback.contains("scope=1073737727"))
        assertTrue(fallback.contains("display=page"))

        val scraper = VkTokenScraper.OAUTH_SCRAPE_URL
        assertTrue(scraper.startsWith("https://oauth.vk.com/authorize?"))
        assertTrue(scraper.contains("display=mobile"))
        assertTrue(scraper.contains("response_type=token"))
        assertTrue(scraper.contains("revoke=1"))
    }

    @Test
    fun followsRedirectAndParsesPermanentToken() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/start") { exchange ->
            val tokenUrl = "http://127.0.0.1:${server.address.port}/token" +
                "#access_token=vk1.a.permanent&expires_in=0&user_id=5"
            exchange.responseHeaders.add("Location", tokenUrl)
            exchange.sendResponseHeaders(302, -1)
        }
        server.start()
        try {
            val result = VkTokenScraper.scrapeFrom(
                startUrl = "http://127.0.0.1:${server.address.port}/start",
                cookies = "remixsid=session_token_123456",
                userAgent = "TestUA/1.0",
            )
            val payload = result.getOrThrow()
            assertEquals("vk1.a.permanent", payload.token)
            assertEquals(5L, payload.userId)
            assertEquals(0L, payload.expiresIn)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun followsJavaScriptLocationAndDoesNotLeakCookiesToForeignHost() = runTest {
        val cookieHeader = AtomicReference<String?>(null)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/start") { exchange ->
            cookieHeader.set(exchange.requestHeaders.getFirst("Cookie"))
            val html = """<html><script>location.href = "/token#access_token=vk1.a.js&expires_in=0&user_id=6";</script></html>"""
            val bytes = html.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val result = VkTokenScraper.scrapeFrom(
                startUrl = "http://127.0.0.1:${server.address.port}/start",
                cookies = "remixsid=session_token_123456",
                userAgent = "TestUA/1.0",
            )
            val payload = result.getOrThrow()
            assertEquals("vk1.a.js", payload.token)
            assertEquals(6L, payload.userId)
            assertNull(cookieHeader.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun failsWhenHtmlHasNoRedirect() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/start") { exchange ->
            val bytes = "<html>no redirect</html>".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val result = VkTokenScraper.scrapeFrom(
                startUrl = "http://127.0.0.1:${server.address.port}/start",
                cookies = "",
                userAgent = "TestUA/1.0",
            )
            assertTrue(result.isFailure)
        } finally {
            server.stop(0)
        }
    }
}
