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
            rateUnavailable = { rate -> main.post { onError("${rate}x playback is not available for this YouTube video.") } }
        )
    }
    val videoId = playback.videoId ?: ""
    val html = remember(videoId) {
        """
        <!doctype html>
        <html>
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <style>
        html,body,#player{margin:0;padding:0;width:100%;height:100%;background:#05050a;overflow:hidden}
        iframe{width:100%!important;height:100%!important;border:0}
        </style>
        </head>
        <body>
        <div id="player"></div>
        <script>
        var tag = document.createElement('script');
        tag.src = "https://www.youtube.com/iframe_api";
        document.head.appendChild(tag);
        var player;
        function onYouTubeIframeAPIReady() {
          player = new YT.Player('player', {
            videoId: '$videoId',
            playerVars: { autoplay: 1, playsinline: 1, modestbranding: 1, rel: 0, controls: 1 },
            events: {
              onReady: function(){ if(window.CenimaNative) CenimaNative.onReady(); },
              onError: function(e){ if(window.CenimaNative) CenimaNative.onError('YouTube error ' + e.data, e.data); }
            }
          });
        }
        window.cenimaSync = function(state){
          if(!player || !player.loadVideoById) return;
          var id = state.videoId;
          if(id && player.getVideoData && player.getVideoData().video_id !== id){
            player.loadVideoById({videoId: id, startSeconds: state.position || 0});
          }
          if(state.playing) player.playVideo(); else player.pauseVideo();
          if(typeof state.position === 'number' && Math.abs((player.getCurrentTime()||0) - state.position) > 2){
            player.seekTo(state.position, true);
          }
          if(state.rate) player.setPlaybackRate(state.rate);
        };
        window.cenimaSetLocalAudio = function(vol, muted, duck){
          if(!player || !player.setVolume) return;
          var v = Math.round((muted ? 0 : vol * (duck ? 0.3 : 1)) * 100);
          player.setVolume(v);
          if(muted) player.mute(); else player.unMute();
        };
        window.cenimaPlayFromGesture = function(){ if(player) player.playVideo(); };
        </script>
        </body>
        </html>
        """.trimIndent()
    }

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
                settings.userAgentString = settings.userAgentString + " CenimaApp"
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
                    "https://www.youtube.com/",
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
