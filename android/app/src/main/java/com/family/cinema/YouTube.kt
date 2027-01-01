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
            rateUnavailable = { rate -> main.post { onError("${rate}x not available") } }
        )
    }
    val videoId = playback.videoId ?: ""
    val start = playback.position.toInt().coerceAtLeast(0)
    val embedUrl = "https://www.youtube.com/embed/$videoId?autoplay=1&playsinline=1&modestbranding=1&rel=0&start=$start&enablejsapi=1"

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(AndroidColor.rgb(5, 5, 10))
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.allowFileAccess = true
                settings.allowContentAccess = true
                settings.javaScriptCanOpenWindowsAutomatically = true
                settings.setSupportMultipleWindows(false)
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                settings.userAgentString = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                addJavascriptInterface(bridge, "CenimaNative")
                webChromeClient = CenimaYouTubeChromeClient(activity, this)
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        pageLoaded = true
                        main.post { onReady() }
                    }
                }
                keepScreenOn = true
                loadUrl(embedUrl)
                webView = this
            }
        },
        update = { view ->
            webView = view
            val current = view.url ?: ""
            if (!current.contains(videoId) && videoId.isNotBlank()) {
                view.loadUrl("https://www.youtube.com/embed/$videoId?autoplay=1&playsinline=1&modestbranding=1&rel=0&start=${playback.position.toInt().coerceAtLeast(0)}&enablejsapi=1")
            }
        },
        onRelease = { view ->
            (view.webChromeClient as? CenimaYouTubeChromeClient)?.hideCustomView()
            view.stopLoading()
            view.removeJavascriptInterface("CenimaNative")
            view.destroy()
            if (webView === view) webView = null
        }
    )

    LaunchedEffect(pageLoaded, playback.playing, playback.position, volume, muted, ducking, webView) {
        val view = webView
        if (pageLoaded && view != null) {
            val vol = if (muted) 0 else (volume * if (ducking) 0.3f else 1f) * 100
            view.evaluateJavascript(
                """
                (function(){
                  var iframe = document.querySelector('iframe');
                  if(iframe && iframe.contentWindow){
                    iframe.contentWindow.postMessage(JSON.stringify({event:'command',func:'${if (playback.playing && !playback.stopped) "playVideo" else "pauseVideo"}',args:''}),'*');
                    iframe.contentWindow.postMessage(JSON.stringify({event:'command',func:'setVolume',args:[$vol]}),'*');
                    ${if (playback.playing && !playback.stopped) "iframe.contentWindow.postMessage(JSON.stringify({event:'command',func:'seekTo',args:[" + playback.position + ",true]}),'*');" else ""}
                  }
                })();
                """.trimIndent(),
                null
            )
            onPlayAction {
                view.evaluateJavascript(
                    "document.querySelector('iframe')?.contentWindow?.postMessage(JSON.stringify({event:'command',func:'playVideo',args:''}),'*');",
                    null
                )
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
