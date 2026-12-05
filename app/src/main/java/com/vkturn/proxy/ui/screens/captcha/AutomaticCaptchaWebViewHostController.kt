package com.vkturn.proxy.ui.screens.captcha

import android.annotation.SuppressLint
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import java.net.URI
import java.util.Locale

internal fun isLocalCaptchaUrl(url: String): Boolean = runCatching {
    val uri = URI(url)
    val host = uri.host?.lowercase(Locale.ROOT)
    uri.scheme?.lowercase(Locale.ROOT) == "http" &&
        uri.rawUserInfo == null &&
        uri.port == 8765 &&
        (host == "127.0.0.1" || host == "localhost")
}.getOrDefault(false)

// WebView живёт только пока foreground-сервис держит сессию; teardown его уничтожает.
@SuppressLint("StaticFieldLeak")
object AutomaticCaptchaWebViewHostController {
    private val main = Handler(Looper.getMainLooper())
    private var webView: WebView? = null
    private var loadedChallengeId = Long.MIN_VALUE

    fun show(context: android.content.Context, url: String, challengeId: Long) {
        val safeUrl = url.takeIf(::isLocalCaptchaUrl).orEmpty()
        main.post {
            if (safeUrl.isBlank()) return@post
            if (loadedChallengeId == challengeId) return@post
            destroyWebView()
            loadedChallengeId = challengeId
            clearCaptchaCookies {
                if (loadedChallengeId == challengeId) {
                    webView = createCaptchaWebView(context.applicationContext).also { view ->
                        view.onResume()
                        view.loadUrl(safeUrl)
                    }
                }
            }
        }
    }

    fun clear() {
        main.post {
            loadedChallengeId = Long.MIN_VALUE
            destroyWebView()
            clearCaptchaCookies()
        }
    }

    private fun destroyWebView() {
        webView?.apply {
            stopLoading()
            loadUrl("about:blank")
            onPause()
            destroy()
        }
        webView = null
    }

    private fun clearCaptchaCookies(onCleared: () -> Unit = {}) {
        // У прокси капчи свой cookie jar. Вход в аккаунт VK использует общий
        // cookie store Android, который должен пережить очистку капчи.
        onCleared()
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createCaptchaWebView(context: android.content.Context) = WebView(context).apply {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        // Держим renderer привязанным к приложению, пока жив foreground-сервис VPN,
        // хотя скрытый WebView капчи не на экране.
        setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, false)
    }
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.allowContentAccess = false
    settings.allowFileAccess = false
    settings.userAgentString = settings.userAgentString.replace("; wv)", ")")
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: android.webkit.WebResourceRequest
        ): Boolean = !isLocalCaptchaUrl(request.url.toString())
    }
}
