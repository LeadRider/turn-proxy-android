package com.vkturn.proxy.ui.screens.vkauth

import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import com.vkturn.proxy.domain.proxy.VkTokenPayload
import com.vkturn.proxy.domain.proxy.VkTokenScraper
import com.vkturn.proxy.domain.proxy.hasAuthorizedVkCookie
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.net.URI

internal enum class VkLoginPhase { LOGIN, TOKEN }

internal enum class VkLoginError {
    NETWORK,
    TOKEN_FAILED,
    TOKEN_LIMITED,
    TIMEOUT,
    OAUTH,
}

internal data class VkLoginResult(
    val payload: VkTokenPayload,
    val cookies: String,
    val userAgent: String,
)

/**
 * Состояние входа в VK: логин в WebView, ожидание `remixsid`, затем автоматическое
 * получение постоянного access token по OAuth implicit flow (метод `csqtt`).
 *
 * Класс не создаёт WebView сам — диалог передаёт ему уже настроенный экземпляр.
 */
internal class VkLoginSession(
    private val onPhaseChange: (VkLoginPhase) -> Unit,
    private val onSessionCookie: (Boolean) -> Unit,
    private val onToken: (VkLoginResult) -> Unit,
    private val onError: (VkLoginError) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var webView: WebView? = null
    private var scrapeJob: Job? = null
    private var finished = false
    private var phase = VkLoginPhase.LOGIN
    private var startedAt = 0L
    private var lastUrl: String? = null
    private var oauthFallbackLoaded = false
    private var nonPermanentRetried = false
    private var silentRetried = false

    fun attach(view: WebView) {
        webView = view
        startedAt = System.currentTimeMillis()
        updateSessionCookie()
        if (isVkLoggedIn()) {
            switchToTokenPhase(view)
        } else {
            phase = VkLoginPhase.LOGIN
            onPhaseChange(phase)
        }
        scheduleMonitor()
    }

    fun detach() {
        mainHandler.removeCallbacksAndMessages(null)
        scrapeJob?.cancel()
        scrapeJob = null
        webView = null
    }

    fun stop() {
        finished = true
        detach()
        scope.cancel()
    }

    /** Сбрасывает состояние после ошибки, чтобы можно было повторить вход. */
    fun restart(view: WebView) {
        mainHandler.removeCallbacksAndMessages(null)
        scrapeJob?.cancel()
        scrapeJob = null
        finished = false
        phase = VkLoginPhase.LOGIN
        startedAt = System.currentTimeMillis()
        lastUrl = null
        oauthFallbackLoaded = false
        nonPermanentRetried = false
        silentRetried = false
        webView = view
        updateSessionCookie()
        onPhaseChange(phase)
        scheduleMonitor()
    }

    /** Вызывается диалогом после загрузки страницы и изменения истории. */
    fun onPageChanged(view: WebView, url: String?) {
        if (finished || view !== webView) return
        val authorized = updateSessionCookie()
        when (phase) {
            VkLoginPhase.LOGIN -> if (authorized) switchToTokenPhase(view)
            VkLoginPhase.TOKEN -> handleUrl(url ?: view.url)
        }
    }

    /**
     * Перехватывает финальный OAuth-redirect с `access_token`, чтобы WebView
     * не уходил на пустую страницу.
     *
     * @return true, если переход обработан и его нужно заблокировать.
     */
    fun handleNavigation(url: String): Boolean {
        if (finished || phase != VkLoginPhase.TOKEN || !isVkOAuthUrl(url)) return false
        val fragment = fragmentOf(url) ?: return false
        val tokenRelated = fragment.contains("access_token=") ||
            fragment.startsWith("payload=", ignoreCase = true) ||
            fragment.contains("error=")
        if (!tokenRelated) return false
        handleUrl(url)
        return true
    }

    private fun switchToTokenPhase(view: WebView) {
        if (finished || phase == VkLoginPhase.TOKEN) return
        phase = VkLoginPhase.TOKEN
        onPhaseChange(phase)
        lastUrl = null
        view.stopLoading()
        startScrape(view)
    }

    private fun startScrape(view: WebView) {
        scrapeJob?.cancel()
        val cookies = collectCookies()
        val userAgent = view.settings.userAgentString.orEmpty()
        scrapeJob = scope.launch {
            VkTokenScraper.scrape(cookies, userAgent).fold(
                onSuccess = { payload ->
                    if (!finished && webView === view) {
                        handlePayload(view, payload, cookies, userAgent)
                    }
                },
                onFailure = {
                    if (!finished && webView === view) {
                        loadOAuthFallback(view)
                    }
                },
            )
        }
    }

    private fun loadOAuthFallback(view: WebView) {
        if (finished || view !== webView) return
        if (oauthFallbackLoaded) return
        oauthFallbackLoaded = true
        lastUrl = null
        view.loadUrl(VkTokenScraper.OAUTH_AUTH_URL)
    }

    private fun handleUrl(rawUrl: String?) {
        if (finished || rawUrl.isNullOrBlank() || !isVkOAuthUrl(rawUrl)) return
        val fragment = fragmentOf(rawUrl) ?: return
        when {
            fragment.contains("access_token=") -> {
                val payload = VkTokenScraper.parseFragment(rawUrl)
                if (payload == null) {
                    fail(VkLoginError.TOKEN_FAILED)
                } else {
                    val view = webView ?: return
                    handlePayload(view, payload, collectCookies(), view.settings.userAgentString.orEmpty())
                }
            }

            fragment.startsWith("payload=", ignoreCase = true) -> handleSilentPayload(fragment)
            fragment.contains("error=") -> fail(VkLoginError.OAUTH)
        }
    }

    private fun handlePayload(
        view: WebView,
        payload: VkTokenPayload,
        cookies: String,
        userAgent: String,
    ) {
        if (finished || view !== webView) return
        if (payload.token.isBlank()) {
            fail(VkLoginError.TOKEN_FAILED)
            return
        }
        if (payload.expiresIn > 0L) {
            if (!nonPermanentRetried) {
                nonPermanentRetried = true
                oauthFallbackLoaded = false
                loadOAuthFallback(view)
            } else {
                fail(VkLoginError.TOKEN_LIMITED)
            }
            return
        }
        finish(VkLoginResult(payload = payload, cookies = cookies, userAgent = userAgent))
    }

    private fun handleSilentPayload(fragment: String) {
        if (silentRetried) return
        if (!VkTokenScraper.parseSilentPayload(fragment)) return
        silentRetried = true
        val view = webView ?: return
        mainHandler.postDelayed({
            if (!finished) {
                oauthFallbackLoaded = false
                loadOAuthFallback(view)
            }
        }, SILENT_RETRY_DELAY_MS)
    }

    private fun finish(result: VkLoginResult) {
        if (finished) return
        finished = true
        mainHandler.removeCallbacksAndMessages(null)
        scrapeJob?.cancel()
        scrapeJob = null
        runCatching { CookieManager.getInstance().flush() }
        onToken(result)
    }

    private fun fail(error: VkLoginError) {
        if (finished) return
        finished = true
        mainHandler.removeCallbacksAndMessages(null)
        scrapeJob?.cancel()
        scrapeJob = null
        onError(error)
    }

    private fun scheduleMonitor() {
        mainHandler.removeCallbacks(monitorTick)
        if (!finished) {
            mainHandler.postDelayed(monitorTick, MONITOR_INTERVAL_MS)
        }
    }

    private val monitorTick = object : Runnable {
        override fun run() {
            if (finished) return
            val view = webView ?: return
            if (System.currentTimeMillis() - startedAt > AUTH_TIMEOUT_MS) {
                fail(VkLoginError.TIMEOUT)
                return
            }

            when (phase) {
                VkLoginPhase.LOGIN -> {
                    if (isVkLoggedIn()) {
                        switchToTokenPhase(view)
                    } else {
                        val url = view.url.orEmpty()
                        if (pathOf(url).startsWith("/feed")) {
                            switchToTokenPhase(view)
                        } else {
                            view.evaluateJavascript(BODY_LOGGED_IN_JS) { result ->
                                if (result == "true" && phase == VkLoginPhase.LOGIN) {
                                    switchToTokenPhase(view)
                                }
                            }
                        }
                    }
                }

                VkLoginPhase.TOKEN -> {
                    val url = view.url.orEmpty()
                    if (url != lastUrl && url.isNotBlank()) {
                        lastUrl = url
                        handleUrl(url)
                    }
                }
            }
            scheduleMonitor()
        }
    }

    private fun updateSessionCookie(): Boolean {
        val authorized = isVkLoggedIn()
        onSessionCookie(authorized)
        return authorized
    }

    private fun isVkLoggedIn(): Boolean = hasAuthorizedVkCookie(collectCookies())

    private fun collectCookies(): String {
        val manager = CookieManager.getInstance()
        runCatching { manager.flush() }
        return runCatching { extractVkCookiesFromManager(manager) }.getOrDefault("")
    }

    private fun fragmentOf(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return runCatching { URI(url).rawFragment }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: url.substringAfter('#', "").takeIf { it.isNotBlank() }
    }

    private fun pathOf(url: String): String =
        runCatching { URI(url).path.orEmpty() }.getOrDefault("")

    /** Токен принимаем только с VK-хостов, чтобы сторонний redirect не подменил его. */
    private fun isVkOAuthUrl(url: String): Boolean {
        val host = runCatching { URI(url).host }.getOrNull()
            ?.lowercase()
            ?.trimEnd('.')
            ?: return false
        return host == "vk.ru" || host.endsWith(".vk.ru") ||
            host == "vk.com" || host.endsWith(".vk.com") ||
            host == "vkhost.github.io"
    }

    private companion object {
        const val AUTH_TIMEOUT_MS = 300_000L
        const val MONITOR_INTERVAL_MS = 200L
        const val SILENT_RETRY_DELAY_MS = 1_500L

        const val BODY_LOGGED_IN_JS =
            "(function() { return document.body && " +
                "(document.body.innerText.indexOf('Мессенджер') >= 0 || " +
                "document.body.innerText.indexOf('Лента') >= 0); })();"
    }
}
