@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)

package com.vkturn.proxy.ui.screens.vkauth

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.os.Build
import android.util.Log
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import androidx.activity.compose.BackHandler
import com.vkturn.proxy.BuildConfig
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vkturn.proxy.R
import com.vkturn.proxy.domain.proxy.findPhysicalNetwork
import com.vkturn.proxy.ui.components.BusyProgressIndicator
import com.vkturn.proxy.ui.components.InlineErrorCard
import com.vkturn.proxy.ui.theme.Spacing
import com.vkturn.proxy.ui.util.HapticUtil
import com.vkturn.proxy.viewmodel.proxy.VkAuthError

/**
 * Полноэкранный M3 диалог входа в учётную запись VK через встроенный WebView.
 *
 * После появления `remixsid` автоматически получает постоянный access token
 * (OAuth implicit flow, как в `csqtt`), проверяет профиль и закрывает окно.
 * Куки сессии сохраняются для ядра, поэтому существующий relay-флоу не меняется.
 */
@Composable
fun VkAuthWebViewDialog(
    expiredNotice: Boolean,
    submitting: Boolean,
    authError: VkAuthError?,
    bindPhysicalNetwork: Boolean,
    onTokenCaptured: (
        token: String,
        userId: Long,
        expiresIn: Long,
        cookies: String,
        userAgent: String,
    ) -> Unit,
    onCookiesCaptured: (cookies: String, userAgent: String, manual: Boolean) -> Unit,
    onOpenManualCookies: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val surfaceArgb = MaterialTheme.colorScheme.surface.toArgb()
    var progress by remember { mutableFloatStateOf(0f) }
    var hasSessionCookie by remember { mutableStateOf(false) }
    var pageLoadFailed by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var phase by remember { mutableStateOf(VkLoginPhase.LOGIN) }
    var loginError by remember { mutableStateOf<VkLoginError?>(null) }

    val latestOnCaptured by rememberUpdatedState(onCookiesCaptured)
    val latestOnToken by rememberUpdatedState(onTokenCaptured)
    val session = remember {
        VkLoginSession(
            onPhaseChange = { phase = it },
            onSessionCookie = { hasSessionCookie = it },
            onToken = { result ->
                latestOnToken(
                    result.payload.token,
                    result.payload.userId,
                    result.payload.expiresIn,
                    result.cookies,
                    result.userAgent,
                )
            },
            onError = { loginError = it },
        )
    }

    DisposableEffect(session) {
        onDispose { session.stop() }
    }

    // Пока туннель ждёт авторизации (auth_required), трафик самого приложения уходил бы
    // в пустой tun. Привязываем процесс к физической сети ровно на время окна входа.
    DisposableEffect(bindPhysicalNetwork) {
        if (!bindPhysicalNetwork) return@DisposableEffect onDispose {}
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val physical = findPhysicalNetwork(cm)
        if (physical != null) {
            try {
                cm.bindProcessToNetwork(physical)
            } catch (_: Exception) {
            }
        }
        onDispose {
            try {
                cm.bindProcessToNetwork(null)
            } catch (_: Exception) {
            }
        }
    }

    fun tryManualConfirm() {
        session.detach()
        val cm = CookieManager.getInstance()
        cm.flush()
        val cookies = extractVkCookiesFromManager(cm)
        val ua = webViewRef?.settings?.userAgentString.orEmpty()
        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
        latestOnCaptured(cookies, ua, true)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        BackHandler(enabled = webViewRef?.canGoBack() == true) {
            webViewRef?.goBack()
        }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    navigationIcon = {
                        IconButton(
                            shapes = IconButtonDefaults.shapes(),
                            onClick = {
                                session.stop()
                                onDismiss()
                            }
                        ) {
                            Icon(
                                painterResource(R.drawable.close_24px),
                                contentDescription = stringResource(R.string.vk_auth_close)
                            )
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = stringResource(R.string.vk_auth_title),
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(
                                    when {
                                        submitting -> R.string.vk_auth_verifying
                                        phase == VkLoginPhase.TOKEN -> R.string.vk_auth_token_phase
                                        else -> R.string.vk_auth_subtitle
                                    }
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            shapes = IconButtonDefaults.shapes(),
                            onClick = {
                                HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                                pageLoadFailed = false
                                loginError = null
                                webViewRef?.let { view ->
                                    session.restart(view)
                                    view.reload()
                                }
                            }
                        ) {
                            Icon(
                                painterResource(R.drawable.refresh_24px),
                                contentDescription = stringResource(R.string.vk_auth_reload)
                            )
                        }
                        if (hasSessionCookie) {
                            TextButton(
                                shapes = ButtonDefaults.shapes(),
                                enabled = !submitting,
                                onClick = ::tryManualConfirm
                            ) {
                                Text(stringResource(R.string.vk_auth_done))
                            }
                        } else {
                            IconButton(
                                shapes = IconButtonDefaults.shapes(),
                                onClick = {
                                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                                    onOpenManualCookies()
                                }
                            ) {
                                Icon(
                                    painterResource(R.drawable.code_24px),
                                    contentDescription = stringResource(R.string.vk_auth_manual_action)
                                )
                            }
                        }
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                if (expiredNotice) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                        ) {
                            Icon(
                                painterResource(R.drawable.info_24px),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.vk_auth_expired_banner),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }

                val authErrorText = when (authError) {
                    VkAuthError.NotAuthorized -> stringResource(R.string.vk_auth_not_finished_error)
                    VkAuthError.Network -> stringResource(R.string.vk_auth_network_error)
                    VkAuthError.InvalidFormat -> stringResource(R.string.vk_auth_manual_invalid)
                    null -> null
                }
                val loginErrorText = when (loginError) {
                    VkLoginError.NETWORK -> stringResource(R.string.vk_auth_network_error)
                    VkLoginError.TOKEN_FAILED -> stringResource(R.string.vk_auth_token_failed)
                    VkLoginError.TOKEN_LIMITED -> stringResource(R.string.vk_auth_token_limited)
                    VkLoginError.TIMEOUT -> stringResource(R.string.vk_auth_timeout)
                    VkLoginError.OAUTH -> stringResource(R.string.vk_auth_not_finished_error)
                    null -> null
                }
                val errorText = authErrorText ?: loginErrorText
                if (errorText != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
                    ) {
                        InlineErrorCard(errorText)
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    VkLoginWebView(
                        surfaceArgb = surfaceArgb,
                        onWebViewChanged = { view ->
                            webViewRef = view
                            if (view != null) {
                                session.attach(view)
                            } else {
                                session.detach()
                            }
                        },
                        onProgress = { progress = it },
                        onPageError = { pageLoadFailed = it },
                        onNavigate = session::handleNavigation,
                        onPageChanged = session::onPageChanged,
                    )

                    if (pageLoadFailed) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(Spacing.xxl),
                                verticalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterVertically),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    painterResource(R.drawable.error_24px),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(40.dp)
                                )
                                Text(
                                    text = stringResource(R.string.vk_auth_page_load_error),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                FilledTonalButton(
                                    shapes = ButtonDefaults.shapes(),
                                    onClick = {
                                        pageLoadFailed = false
                                        loginError = null
                                        webViewRef?.let { view ->
                                            session.restart(view)
                                            view.loadUrl(VK_LOGIN_URL)
                                        }
                                    }
                                ) {
                                    Text(stringResource(R.string.setup_retry))
                                }
                            }
                        }
                    }

                    val tokenBusy = submitting ||
                        (phase == VkLoginPhase.TOKEN && loginError == null)
                    if (authError == null && loginError == null && tokenBusy) {
                        BusyProgressIndicator(modifier = Modifier.align(Alignment.TopCenter))
                    } else if (authError == null && loginError == null && progress < 1f) {
                        BusyProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun VkLoginWebView(
    surfaceArgb: Int,
    onWebViewChanged: (WebView?) -> Unit,
    onProgress: (Float) -> Unit,
    onPageError: (Boolean) -> Unit,
    onNavigate: (String) -> Boolean,
    onPageChanged: (WebView, String?) -> Unit,
) {
    val context = LocalContext.current
    var released by remember { mutableStateOf(false) }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = {
            released = false
            val cm = CookieManager.getInstance()
            val webView = WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(surfaceArgb)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                }
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                @Suppress("DEPRECATION")
                settings.databaseEnabled = true
                settings.loadsImagesAutomatically = true
                settings.javaScriptCanOpenWindowsAutomatically = true
                settings.setSupportMultipleWindows(false)
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                settings.allowContentAccess = false
                settings.allowFileAccess = false
                applyChromeClientIdentity(settings)

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView, newProgress: Int) {
                        onProgress(newProgress / 100f)
                    }

                    override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                        if (BuildConfig.DEBUG) {
                            Log.d(
                                VK_LOG_TAG,
                                "console[${consoleMessage.messageLevel()}] ${consoleMessage.message()} " +
                                    "(${redactUrl(consoleMessage.sourceId())}:${consoleMessage.lineNumber()})"
                            )
                        }
                        return super.onConsoleMessage(consoleMessage)
                    }
                }
                webViewClient = object : WebViewClient() {
                    private var mainFrameFailed = false

                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest
                    ): Boolean {
                        val rawUrl = request.url.toString()
                        if (request.isForMainFrame && onNavigate(rawUrl)) {
                            return true
                        }
                        val action = resolveVkNavigation(rawUrl)
                        if (BuildConfig.DEBUG) {
                            Log.d(
                                VK_LOG_TAG,
                                "nav main=${request.isForMainFrame} redir=${request.isRedirect} " +
                                    "gesture=${request.hasGesture()} action=$action url=${redactUrl(rawUrl)}"
                            )
                        }
                        return when (action) {
                            VkNavAction.Allow -> false
                            is VkNavAction.LoadFallback -> {
                                view.loadUrl(action.url)
                                true
                            }
                            VkNavAction.Block -> true
                        }
                    }

                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        mainFrameFailed = false
                        if (BuildConfig.DEBUG) {
                            Log.d(VK_LOG_TAG, "onPageStarted url=${redactUrl(url)}")
                        }
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        super.onPageFinished(view, url)
                        if (BuildConfig.DEBUG) {
                            Log.d(VK_LOG_TAG, "onPageFinished url=${redactUrl(url)} failed=$mainFrameFailed")
                        }
                        if (!mainFrameFailed) {
                            onPageError(false)
                            onPageChanged(view, url)
                        }
                    }

                    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                        super.doUpdateVisitedHistory(view, url, isReload)
                        if (BuildConfig.DEBUG) {
                            Log.d(VK_LOG_TAG, "history reload=$isReload url=${redactUrl(url)}")
                        }
                        if (!mainFrameFailed) onPageChanged(view, url)
                    }

                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError
                    ) {
                        super.onReceivedError(view, request, error)
                        if (BuildConfig.DEBUG) {
                            Log.w(
                                VK_LOG_TAG,
                                "error main=${request.isForMainFrame} code=${error.errorCode} " +
                                    "desc=${error.description} url=${redactUrl(request.url.toString())}"
                            )
                        }
                        if (request.isForMainFrame) {
                            mainFrameFailed = true
                            onPageError(true)
                        }
                    }

                    override fun onReceivedHttpError(
                        view: WebView,
                        request: WebResourceRequest,
                        errorResponse: WebResourceResponse
                    ) {
                        super.onReceivedHttpError(view, request, errorResponse)
                        if (BuildConfig.DEBUG) {
                            Log.w(
                                VK_LOG_TAG,
                                "httpError main=${request.isForMainFrame} status=${errorResponse.statusCode} " +
                                    "url=${redactUrl(request.url.toString())}"
                            )
                        }
                    }
                }
            }
            if (BuildConfig.DEBUG) {
                Log.d(VK_LOG_TAG, "factory created webView hash=${System.identityHashCode(webView)}")
            }
            // Чистим старые куки перед новым входом, чтобы WebView не зациклился на протухшей сессии.
            // Сессию подключаем только после очистки: иначе старая remixsid сразу запустит token flow.
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(webView, true)
            cm.removeAllCookies {
                cm.flush()
                if (released) return@removeAllCookies
                if (BuildConfig.DEBUG) {
                    Log.d(VK_LOG_TAG, "cookies cleared -> loadUrl($VK_LOGIN_URL)")
                }
                onWebViewChanged(webView)
                webView.loadUrl(VK_LOGIN_URL)
            }
            webView
        },
        onRelease = { view ->
            released = true
            if (BuildConfig.DEBUG) {
                Log.d(VK_LOG_TAG, "onRelease webView hash=${System.identityHashCode(view)}")
            }
            onWebViewChanged(null)
            view.stopLoading()
            view.loadUrl("about:blank")
            view.destroy()
        }
    )
}

@Suppress("DEPRECATION")
@SuppressLint("RequiresFeature")
private fun applyChromeClientIdentity(settings: WebSettings) {
    val existingMetadata = if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
        runCatching { WebSettingsCompat.getUserAgentMetadata(settings) }.getOrNull()
    } else {
        null
    }

    val rawUa = settings.userAgentString
    val cleanUa = sanitizeWebViewUserAgent(rawUa)
    settings.userAgentString = cleanUa
    if (BuildConfig.DEBUG) {
        Log.d(VK_LOG_TAG, "UA raw=$rawUa")
        Log.d(VK_LOG_TAG, "UA clean=$cleanUa")
    }

    // Без поддержки фичи WebSettingsCompat бросает исключение, его перехватывает catch.
    try {
        WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
    } catch (_: Exception) {
    }

    if (existingMetadata != null) {
        try {
            val (major, full) = extractChromeVersion(cleanUa) ?: ("146" to "146.0.0.0")
            val updatedBrands = existingMetadata.brandVersionList
                .map { bv ->
                    if (bv.brand.equals("Android WebView", ignoreCase = true)) {
                        UserAgentMetadata.BrandVersion.Builder(bv)
                            .setBrand("Google Chrome")
                            .build()
                    } else {
                        bv
                    }
                }
                .ifEmpty {
                    listOf(
                        UserAgentMetadata.BrandVersion.Builder()
                            .setBrand("Google Chrome")
                            .setMajorVersion(major)
                            .setFullVersion(full)
                            .build(),
                        UserAgentMetadata.BrandVersion.Builder()
                            .setBrand("Chromium")
                            .setMajorVersion(major)
                            .setFullVersion(full)
                            .build(),
                        UserAgentMetadata.BrandVersion.Builder()
                            .setBrand("Not)A;Brand")
                            .setMajorVersion("24")
                            .setFullVersion("24.0.0.0")
                            .build(),
                    )
                }
            val metadata = UserAgentMetadata.Builder(existingMetadata)
                .setBrandVersionList(updatedBrands)
                .setMobile(true)
                .setPlatform("Android")
                .build()
            if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
                WebSettingsCompat.setUserAgentMetadata(settings, metadata)
            }
            if (BuildConfig.DEBUG) {
                val brands = updatedBrands.joinToString { "${it.brand}/${it.majorVersion}" }
                Log.d(VK_LOG_TAG, "UA metadata applied brands=[$brands]")
            }
        } catch (_: Exception) {
        }
    }
}

private const val VK_LOG_TAG = "VkAuthWebView"

/** Оставляет scheme://host/path и имена query-параметров (без значений) для безопасного debug-лога. */
private fun redactUrl(raw: String?): String {
    if (raw.isNullOrBlank()) return "<empty>"
    val uri = runCatching { java.net.URI(raw) }.getOrNull() ?: return raw.take(40)
    val base = buildString {
        if (!uri.scheme.isNullOrBlank()) append(uri.scheme).append("://")
        if (!uri.host.isNullOrBlank()) append(uri.host)
        if (!uri.path.isNullOrBlank()) append(uri.path)
    }.ifBlank { raw.take(40) }
    val keys = uri.rawQuery
        ?.split('&')
        ?.mapNotNull { it.substringBefore('=').takeIf(String::isNotBlank) }
        ?.distinct()
        ?.joinToString(",")
    return if (keys.isNullOrEmpty()) base else "$base?keys=[$keys]"
}
