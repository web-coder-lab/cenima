package com.family.cinema

import android.app.Activity
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject

/**
 * Official YouTube IFrame Player API surface for Android WebView.
 * The base URL is the Android package ID, as required for the HTTP Referer identity.
 * Nothing is drawn over the YouTube iframe: all Cenima controls/status stay outside it.
 */
@Composable
fun YouTubePlayerSurface(
    playback: Playback,
    volume: Float,
    muted: Boolean,
    ducking: Boolean,
    onError: (String) -> Unit,
    onAutoplayBlocked: () -> Unit,
    onReady: () -> Unit,
    onPlayAction: (() -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    var webView by remember { mutableStateOf<WebView?>(null) }
    var pageLoaded by remember { mutableStateOf(false) }
    val main = remember { Handler(Looper.getMainLooper()) }
    val bridge = remember {
        CenimaYouTubeBridge(
            ready = { main.post { onReady() } },
            error = { message -> main.post { onError(message) } },
            autoplayBlocked = { main.post { onAutoplayBlocked() } },
            rateUnavailable = { rate -> main.post { onError("${rate}x playback is not available for this YouTube video.") } }
        )
    }
    val html = remember {
        val template = context.assets.open("youtube-player.html").bufferedReader().use { it.readText() }
        val api = context.assets.open("cenima-youtube.js").bufferedReader().use { it.readText() }
        template.replace("<!-- CENIMA_YOUTUBE_API_ADAPTER -->", "<script>\n$api\n</script>")
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(AndroidColor.rgb(5, 5, 10))
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.setSupportMultipleWindows(false)
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.setSupportZoom(false)
                settings.builtInZoomControls = false
                settings.displayZoomControls = false
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                addJavascriptInterface(bridge, "CenimaNative")
                webChromeClient = CenimaYouTubeChromeClient(activity, this)
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        pageLoaded = true
                    }
                }
                keepScreenOn = true
                loadDataWithBaseURL(
                    "https://com.family.cinema/",
                    html,
                    "text/html",
                    "UTF-8",
                    null
                )
                webView = this
            }
        },
        update = { view -> webView = view },
        onRelease = { view ->
            (view.webChromeClient as? CenimaYouTubeChromeClient)?.hideCustomView()
            view.stopLoading()
            view.removeJavascriptInterface("CenimaNative")
            view.destroy()
            if (webView === view) webView = null
        }
    )

    LaunchedEffect(pageLoaded, playback, volume, muted, ducking, webView) {
        val view = webView
        if (pageLoaded && view != null) {
            val state = JSONObject()
                .put("type", "youtube")
                .put("url", playback.url ?: "")
                .put("videoId", playback.videoId ?: "")
                .put("position", playback.position)
                .put("rate", playback.rate.toDouble())
                .put("playing", playback.playing)
                .put("countdown", playback.countdownMs)
                .put("stopped", playback.stopped)
                .put("at", playback.atServerMs)
                .put("serverTime", playback.serverTimeMs)
                .put("revision", playback.revision)
            view.evaluateJavascript("window.cenimaSync && window.cenimaSync(${state});", null)
            view.evaluateJavascript(
                "window.cenimaSetLocalAudio && window.cenimaSetLocalAudio(${volume.coerceIn(0f, 1f)}, ${muted}, ${ducking});",
                null
            )
            onPlayAction {
                view.evaluateJavascript("window.cenimaPlayFromGesture && window.cenimaPlayFromGesture();", null)
            }
        }
    }

    DisposableEffect(webView) {
        onDispose { webView?.onPause() }
    }
}

private class CenimaYouTubeBridge(
    private val ready: () -> Unit,
    private val error: (String) -> Unit,
    private val autoplayBlocked: () -> Unit,
    private val rateUnavailable: (Double) -> Unit
) {
    @JavascriptInterface fun onReady() = ready()
    @JavascriptInterface fun onError(message: String, code: Int) = error(message)
    @JavascriptInterface fun onAutoplayBlocked() = autoplayBlocked()
    @JavascriptInterface fun onRateUnavailable(rate: Double) = rateUnavailable(rate)
}

private class CenimaYouTubeChromeClient(
    private val activity: Activity?,
    private val webView: WebView
) : WebChromeClient() {
    private var customView: View? = null
    private var customViewCallback: CustomViewCallback? = null

    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
        val host = activity?.window?.decorView as? ViewGroup
        if (host == null || customView != null) {
            callback.onCustomViewHidden()
            return
        }
        (view.parent as? ViewGroup)?.removeView(view)
        customView = view
        customViewCallback = callback
        webView.visibility = View.GONE
        host.addView(view, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
    }

    override fun onHideCustomView() = hideCustomView()

    fun hideCustomView() {
        val view = customView ?: return
        (view.parent as? ViewGroup)?.removeView(view)
        customView = null
        webView.visibility = View.VISIBLE
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
    }
}
