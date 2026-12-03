package com.vkturn.proxy.domain.proxy

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLDecoder

/**
 * Данные постоянного VK access token, полученного через OAuth implicit flow.
 *
 * `expiresIn == 0` означает бессрочный токен — именно такой выдаёт VK при
 * `revoke=1` для доверенного приложения.
 */
internal data class VkTokenPayload(
    val token: String,
    val userId: Long,
    val expiresIn: Long,
)

/**
 * Получает access token VK по уже авторизованной веб-сессии.
 *
 * Метод повторяет браузерную цепочку из `csqtt`: OAuth implicit flow с
 * `response_type=token`, переходы по `Location`/`location.href` и разбор
 * `access_token` из fragment. Cookie и User-Agent берутся из WebView, поэтому
 * дополнительный ввод пароля не требуется.
 */
internal object VkTokenScraper {
    /**
     * OAuth-приложение VK Calls. Scope и `revoke=1` важны: без них VK может
     * выдать короткоживущий токен вместо постоянного.
     */
    internal const val OAUTH_AUTH_URL =
        "https://oauth.vk.ru/authorize" +
            "?client_id=7793118" +
            "&scope=1073737727" +
            "&redirect_uri=https%3A%2F%2Foauth.vk.ru%2Fblank.html" +
            "&display=page" +
            "&response_type=token" +
            "&revoke=1" +
            "&v=5.199"

    /**
     * Стартовый URL для HTTP-скрапера. В отличие от WebView-фолбэка использует
     * мобильную страницу VK, которая чаще сразу отдаёт redirect без клика.
     */
    internal const val OAUTH_SCRAPE_URL =
        "https://oauth.vk.com/authorize" +
            "?client_id=7793118" +
            "&display=mobile" +
            "&redirect_uri=https%3A%2F%2Foauth.vk.ru%2Fblank.html" +
            "&response_type=token" +
            "&scope=1073737727" +
            "&v=5.199" +
            "&revoke=1"

    private const val MAX_OAUTH_HOPS = 15
    private const val TIMEOUT_MS = 15_000
    private const val MAX_BODY_BYTES = 512 * 1024

    private val JS_LOCATION_REGEX = Regex("location\\.href\\s*=\\s*[\"']([^\"']+)[\"']")
    private val OAUTH_GRANT_REGEX =
        Regex("(https://login\\.vk\\.(?:com|ru)/\\?act=grant_access[^\"'\\s<]+)")

    suspend fun scrape(cookies: String, userAgent: String): Result<VkTokenPayload> =
        scrapeFrom(OAUTH_SCRAPE_URL, cookies, userAgent)

    /** Тот же обход редиректов, но с явным стартовым URL — используется в тестах. */
    internal suspend fun scrapeFrom(
        startUrl: String,
        cookies: String,
        userAgent: String,
    ): Result<VkTokenPayload> =
        withContext(Dispatchers.IO) {
            var endpoint = startUrl
            try {
                repeat(MAX_OAUTH_HOPS) {
                    val connection = (URI(endpoint).toURL().openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        instanceFollowRedirects = false
                        connectTimeout = TIMEOUT_MS
                        readTimeout = TIMEOUT_MS
                        setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        setRequestProperty("User-Agent", userAgent)
                        if (cookies.isNotBlank() && isVkHost(endpoint)) {
                            setRequestProperty("Cookie", cookies)
                        }
                    }

                    try {
                        when (val code = connection.responseCode) {
                            in 300..399 -> {
                                val location = connection.getHeaderField("Location")
                                    ?: return@withContext Result.failure(
                                        IllegalStateException("OAuth redirect without Location")
                                    )
                                val next = resolve(endpoint, location)
                                parseFragment(next)?.let { return@withContext Result.success(it) }
                                endpoint = next
                            }

                            HttpURLConnection.HTTP_OK -> {
                                val body = readLimited(connection)
                                val jsTarget = JS_LOCATION_REGEX.find(body)?.groupValues?.get(1)
                                if (jsTarget != null) {
                                    val next = resolve(endpoint, jsTarget)
                                    parseFragment(next)?.let { return@withContext Result.success(it) }
                                    endpoint = next
                                } else {
                                    val grantTarget = OAUTH_GRANT_REGEX.find(body)
                                        ?.groupValues
                                        ?.get(1)
                                        ?.replace("&amp;", "&")
                                    if (grantTarget == null) {
                                        return@withContext Result.failure(
                                            IllegalStateException("OAuth response has no redirect")
                                        )
                                    }
                                    endpoint = resolve(endpoint, grantTarget)
                                }
                            }

                            else -> return@withContext Result.failure(
                                IllegalStateException("OAuth HTTP $code")
                            )
                        }
                    } finally {
                        connection.disconnect()
                    }
                }
                Result.failure(IllegalStateException("Too many OAuth redirects"))
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    /** Разбирает `access_token` из URL fragment или query. */
    internal fun parseFragment(rawUrl: String): VkTokenPayload? {
        if (!rawUrl.contains("access_token=")) return null
        val fragment = runCatching { URI(rawUrl).rawFragment }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: rawUrl.substringAfter('#', "").ifEmpty { rawUrl.substringAfter('?', "") }
        if (fragment.isBlank()) return null

        val params = fragment.split('&').mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val key = decodeComponent(part.substring(0, eq))
            val value = decodeComponent(part.substring(eq + 1))
            key to value
        }.toMap()

        val token = params["access_token"]?.trim().orEmpty()
        if (token.isEmpty()) return null
        return VkTokenPayload(
            token = token,
            userId = params["user_id"]?.toLongOrNull() ?: 0L,
            expiresIn = params["expires_in"]?.toLongOrNull() ?: 0L,
        )
    }

    /** Разбирает OAuth `payload=` (silent_token), которым VK иногда отвечает вместо токена. */
    internal fun parseSilentPayload(fragment: String): Boolean {
        if (!fragment.startsWith("payload=", ignoreCase = true)) return false
        val raw = fragment.substringAfter('=', "")
        val json = runCatching { decodeComponent(raw) }.getOrNull() ?: return false
        return runCatching {
            org.json.JSONObject(json).optString("type")
                .equals("silent_token", ignoreCase = true)
        }.getOrDefault(false)
    }

    /**
     * Декодирует percent-encoding, но не превращает литеральный `+` в пробел:
     * во fragment URL плюс является частью токена, а не form-encoded пробелом.
     */
    private fun decodeComponent(raw: String): String =
        runCatching {
            URLDecoder.decode(raw.replace("+", "%2B"), Charsets.UTF_8.name())
        }.getOrDefault(raw)

    private fun resolve(base: String, location: String): String =
        runCatching { URI(base).resolve(location).toString() }.getOrDefault(location)

    /** Не отправляем VK-куки на сторонние редиректы OAuth. */
    private fun isVkHost(url: String): Boolean {
        val host = runCatching { URI(url).host }.getOrNull()
            ?.lowercase()
            ?.trimEnd('.')
            ?: return false
        return host == "vk.ru" || host.endsWith(".vk.ru") ||
            host == "vk.com" || host.endsWith(".vk.com")
    }

    private fun readLimited(connection: HttpURLConnection): String {
        val stream = connection.inputStream ?: return ""
        return stream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            while (out.size() < MAX_BODY_BYTES) {
                val read = input.read(buffer, 0, minOf(buffer.size, MAX_BODY_BYTES - out.size()))
                if (read <= 0) break
                out.write(buffer, 0, read)
            }
            out.toString(Charsets.UTF_8.name())
        }
    }
}
