package com.arflix.tv.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.LayoutInflater
import android.view.MotionEvent
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.arflix.tv.R
import com.arflix.tv.data.api.InAppYouTubeExtractor
import com.arflix.tv.data.api.YoutubeChunkedDataSourceFactory
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val TAG = "TrailerDebug"
private const val NATIVE_START_TIMEOUT_MS = 15_000L
private const val EMBED_START_TIMEOUT_MS = 20_000L
private const val EMBED_REVEAL_DELAY_MS = 300L
private const val EMBED_PRELOAD_LEAD_MS = 1_500L
private val YOUTUBE_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

private enum class TrailerMode { LOADING, NATIVE, EMBED, FAILED }

/**
 * YouTube trailer player. It first tries a direct HLS/progressive stream through ExoPlayer. Many trailers cannot be
 * streamed that way any more (YouTube answers 403 after the first chunk without a PO token), so everything else, and
 * every stream that fails or never starts, plays through YouTube's own embedded player in a WebView instead.
 * Waits [delayMs] before resolving and playing (shows the static backdrop first). [onUnavailable] is called when
 * neither way works.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface TrailerPlayerEntryPoint {
    fun inAppYouTubeExtractor(): InAppYouTubeExtractor
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun TrailerPlayer(
    youtubeKey: String,
    modifier: Modifier = Modifier,
    delayMs: Long = 0L,
    volume: Float = 0f,
    onPlayingChanged: (Boolean) -> Unit = {},
    onUnavailable: () -> Unit = {},
    onFinished: () -> Unit = {}
) {
    val context = LocalContext.current
    val currentOnFinished by rememberUpdatedState(onFinished)
    val currentOnPlayingChanged by rememberUpdatedState(onPlayingChanged)
    val currentOnUnavailable by rememberUpdatedState(onUnavailable)

    var mode by remember(youtubeKey) { mutableStateOf(TrailerMode.LOADING) }
    var finished by remember(youtubeKey) { mutableStateOf(false) }
    var nativeStarted by remember(youtubeKey) { mutableStateOf(false) }
    var embedRevealed by remember(youtubeKey) { mutableStateOf(false) }
    var preloadEmbed by remember(youtubeKey) { mutableStateOf(false) }
    var videoUrl by remember(youtubeKey) { mutableStateOf<String?>(null) }
    var audioUrl by remember(youtubeKey) { mutableStateOf<String?>(null) }

    val entryPoint = remember {
        EntryPointAccessors.fromApplication(context, TrailerPlayerEntryPoint::class.java)
    }
    val extractor = remember { entryPoint.inAppYouTubeExtractor() }

    fun fail() {
        if (mode == TrailerMode.FAILED) return
        mode = TrailerMode.FAILED
        currentOnPlayingChanged(false)
        currentOnUnavailable()
    }

    // Extraction and the embedded player load during the configured wait; only the first picture waits for it.
    val delayElapsedAtMs = remember(youtubeKey) { android.os.SystemClock.elapsedRealtime() + delayMs }
    var delayElapsed by remember(youtubeKey) { mutableStateOf(delayMs <= 0L) }
    LaunchedEffect(youtubeKey) {
        if (delayMs > 0L) delay(delayMs)
        delayElapsed = true
    }

    // The embedded player takes a few seconds to load, so it starts hidden shortly before the wait is over.
    // Not from the very start: quickly scrolling past cards must not load a player for every one of them.
    LaunchedEffect(youtubeKey) {
        delay((delayMs - EMBED_PRELOAD_LEAD_MS).coerceAtLeast(0L))
        preloadEmbed = true
    }

    LaunchedEffect(youtubeKey) {
        val source = withContext(Dispatchers.IO) {
            try {
                extractor.extractPlaybackSource("https://www.youtube.com/watch?v=$youtubeKey")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "YouTube source extraction failed key=$youtubeKey: ${e.message}")
                null
            }
        }
        if (source != null && !source.adaptive && !embedRevealed && mode != TrailerMode.FAILED) {
            Log.d(TAG, "YouTube stream extracted key=$youtubeKey")
            videoUrl = source.videoUrl
            audioUrl = source.audioUrl
            mode = TrailerMode.NATIVE
        } else if (mode == TrailerMode.LOADING) {
            mode = TrailerMode.EMBED
        }
    }

    // A stream that never starts must not leave a black or empty frame behind.
    LaunchedEffect(youtubeKey, mode, delayElapsed) {
        if (mode != TrailerMode.NATIVE || !delayElapsed) return@LaunchedEffect
        delay(NATIVE_START_TIMEOUT_MS)
        if (!nativeStarted && mode == TrailerMode.NATIVE) {
            Log.w(TAG, "Direct stream did not start key=$youtubeKey")
            extractor.markUnplayable(youtubeKey)
            mode = TrailerMode.EMBED
        }
    }

    // TextureView (set via XML) means the view is transparent during the fade-in,
    // so the backdrop image shows through while ExoPlayer buffers. No black flash.
    AnimatedVisibility(
        visible = mode == TrailerMode.NATIVE && delayElapsed && !finished && videoUrl != null,
        enter = fadeIn(animationSpec = tween(800)),
        exit = fadeOut(),
        modifier = modifier
    ) {
        val player = remember(youtubeKey) {
            ExoPlayer.Builder(context).build().apply {
                repeatMode = Player.REPEAT_MODE_OFF
                playWhenReady = true
            }
        }

        LaunchedEffect(volume) {
            player.volume = volume.coerceIn(0f, 1f)
        }

        LaunchedEffect(videoUrl, audioUrl, youtubeKey) {
            val vUrl = videoUrl ?: return@LaunchedEffect
            if (!audioUrl.isNullOrBlank()) {
                val factory = DefaultMediaSourceFactory(YoutubeChunkedDataSourceFactory())
                val videoSource = factory.createMediaSource(MediaItem.fromUri(vUrl))
                val audioSource = factory.createMediaSource(MediaItem.fromUri(audioUrl!!))
                player.setMediaSource(MergingMediaSource(videoSource, audioSource))
            } else {
                player.setMediaItem(MediaItem.fromUri(vUrl))
            }
            player.prepare()
        }

        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner, player) {
            val listener = object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    Log.w(TAG, "ExoPlayer failed key=$youtubeKey: ${error.errorCodeName} ${error.message}")
                    extractor.markUnplayable(youtubeKey)
                    currentOnPlayingChanged(false)
                    mode = TrailerMode.EMBED
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (isPlaying) nativeStarted = true
                }
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) {
                        finished = true
                        currentOnPlayingChanged(false)
                        currentOnFinished()
                    }
                }
            }
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> player.pause()
                    Lifecycle.Event.ON_RESUME -> if (mode == TrailerMode.NATIVE) player.play()
                    else -> {}
                }
            }
            player.addListener(listener)
            lifecycleOwner.lifecycle.addObserver(observer)
            currentOnPlayingChanged(true)
            if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                player.pause()
            }
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                player.removeListener(listener)
                currentOnPlayingChanged(false)
                player.stop()
                player.release()
            }
        }

        AndroidView(
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.trailer_player_view, null) as PlayerView).apply {
                    this.player = player
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    keepScreenOn = true
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
            },
            modifier = Modifier.fillMaxSize().clipToBounds()
        )
    }

    if ((mode == TrailerMode.EMBED || (mode == TrailerMode.LOADING && preloadEmbed)) && !finished) {
        TrailerEmbedPlayer(
            youtubeKey = youtubeKey,
            volume = volume,
            revealNotBeforeMs = delayElapsedAtMs,
            modifier = modifier,
            onPlayingChanged = {
                embedRevealed = it
                currentOnPlayingChanged(it)
            },
            onEnded = {
                finished = true
                currentOnPlayingChanged(false)
                currentOnFinished()
            },
            onFailed = { fail() }
        )
    }
}

/** A WebView that never takes touches or focus, so the card or overlay around it keeps handling its own input. */
private class TrailerWebView(context: Context) : WebView(context) {
    init {
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = false
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean = false
}

private class TrailerEmbedBridge(
    private val onState: (Int) -> Unit,
    private val onError: (Int) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onState(state: Int) {
        main.post { onState.invoke(state) }
    }

    @JavascriptInterface
    fun onError(code: Int) {
        main.post { onError.invoke(code) }
    }
}

private fun trailerEmbedHtml(videoId: String, muted: Boolean): String = """
<!DOCTYPE html>
<html><head><meta name="viewport" content="width=device-width,initial-scale=1,minimum-scale=1,maximum-scale=1,user-scalable=no">
<style>
html,body{margin:0;width:100%;height:100%;overflow:hidden;background:transparent}
#p{position:absolute;border:0;pointer-events:none}
</style></head>
<body><div id="p"></div>
<script src="https://www.youtube.com/iframe_api"></script>
<script>
var player;
var wantVolume=${if (muted) 0 else 100};
var soundAllowed=false;
var manualPause=false;
// Fills the view like a zoomed 16:9 video; the oversize pushes YouTube's title and logo bars out of view.
function layoutPlayer(){
  var f=document.getElementById('p');
  if(!f)return;
  var w=window.innerWidth||document.documentElement.clientWidth;
  var h=window.innerHeight||document.documentElement.clientHeight;
  if(!w||!h)return;
  var ph=Math.max(h*1.22,w*9/16);
  var pw=ph*16/9;
  var s=f.style;
  s.setProperty('width',pw+'px','important');
  s.setProperty('height',ph+'px','important');
  s.setProperty('left',((w-pw)/2)+'px','important');
  s.setProperty('top',((h-ph)/2)+'px','important');
  s.setProperty('transform','none','important');
}
function applyVolume(){
  if(!player||!player.setVolume)return;
  if(wantVolume<=0||!soundAllowed){player.mute();}else{player.unMute();player.setVolume(wantVolume);}
}
window.addEventListener('resize',layoutPlayer);
// Some WebViews report a zero size until after the first layout pass.
var layoutTicks=0;
var layoutTimer=setInterval(function(){layoutPlayer();if(++layoutTicks>=20)clearInterval(layoutTimer);},500);
function onYouTubeIframeAPIReady(){
  player=new YT.Player('p',{
    videoId:'$videoId',
    host:'https://www.youtube-nocookie.com',
    playerVars:{autoplay:1,mute:1,controls:0,playsinline:1,rel:0,modestbranding:1,
      iv_load_policy:3,disablekb:1,fs:0,loop:0,origin:'https://www.youtube-nocookie.com'},
    events:{
      onReady:function(e){layoutPlayer();applyVolume();e.target.playVideo();},
      onStateChange:function(e){
        layoutPlayer();
        // Only show the iframe while it really plays; paused, cued and buffering states draw YouTube's own overlay.
        var f=document.getElementById('p');
        if(f)f.style.visibility=(e.data===1)?'visible':'hidden';
        if(e.data===1||e.data===3)applyVolume();
        // A paused or cued embed shows YouTube's overlay, so keep it running unless the app paused it.
        if((e.data===2||e.data===5)&&!manualPause)e.target.playVideo();
        StreamNetTrailer.onState(e.data);
      },
      onError:function(e){StreamNetTrailer.onError(e.data);}
    }
  });
  layoutPlayer();
}
function setTrailerVolume(p){wantVolume=p;applyVolume();}
function revealTrailer(){soundAllowed=true;applyVolume();}
function pauseTrailer(){manualPause=true;if(player&&player.pauseVideo)player.pauseVideo();}
function resumeTrailer(){manualPause=false;if(player&&player.playVideo)player.playVideo();}
</script></body></html>
""".trimIndent()

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun TrailerEmbedPlayer(
    youtubeKey: String,
    volume: Float,
    revealNotBeforeMs: Long,
    modifier: Modifier,
    onPlayingChanged: (Boolean) -> Unit,
    onEnded: () -> Unit,
    onFailed: () -> Unit,
) {
    val context = LocalContext.current
    val currentOnPlayingChanged by rememberUpdatedState(onPlayingChanged)
    val currentOnEnded by rememberUpdatedState(onEnded)
    val currentOnFailed by rememberUpdatedState(onFailed)
    var playing by remember(youtubeKey) { mutableStateOf(false) }
    var revealed by remember(youtubeKey) { mutableStateOf(false) }
    val alpha by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(400),
        label = "trailerEmbedAlpha"
    )

    // Some devices ship without a WebView; the trailer is then simply unavailable.
    val webView = remember(youtubeKey) {
        if (!YOUTUBE_ID_REGEX.matches(youtubeKey)) null else runCatching { TrailerWebView(context) }.getOrNull()
    }
    if (webView == null) {
        LaunchedEffect(youtubeKey) { currentOnFailed() }
        return
    }

    DisposableEffect(webView) {
        val bridge = TrailerEmbedBridge(
            onState = { state ->
                when (state) {
                    1 -> {
                        if (!playing) playing = true
                    }
                    0 -> currentOnEnded()
                }
            },
            onError = { code ->
                Log.w(TAG, "Embedded player error key=$youtubeKey code=$code")
                currentOnFailed()
            }
        )
        webView.apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            // Without this the WebView zooms out to fit the oversized iframe and the video ends up too small.
            settings.useWideViewPort = false
            settings.loadWithOverviewMode = false
            settings.setSupportZoom(false)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            webChromeClient = WebChromeClient()
            addJavascriptInterface(bridge, "StreamNetTrailer")
            loadDataWithBaseURL(
                "https://www.youtube-nocookie.com",
                trailerEmbedHtml(youtubeKey, muted = volume <= 0f),
                "text/html",
                "utf-8",
                null
            )
        }
        onDispose { currentOnPlayingChanged(false) }
    }

    LaunchedEffect(webView, volume, playing) {
        webView.evaluateJavascript("setTrailerVolume(${(volume.coerceIn(0f, 1f) * 100).toInt()})", null)
    }

    // Runs hidden and muted until the first frames are playing, then the picture and the sound come in together.
    LaunchedEffect(webView, playing) {
        if (!playing) return@LaunchedEffect
        val revealAt = maxOf(android.os.SystemClock.elapsedRealtime() + EMBED_REVEAL_DELAY_MS, revealNotBeforeMs)
        delay((revealAt - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        revealed = true
        currentOnPlayingChanged(true)
    }

    LaunchedEffect(webView, revealed) {
        if (revealed) webView.evaluateJavascript("revealTrailer()", null)
    }

    LaunchedEffect(youtubeKey) {
        delay(EMBED_START_TIMEOUT_MS)
        if (!playing) {
            Log.w(TAG, "Embedded player did not start key=$youtubeKey")
            currentOnFailed()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, webView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    webView.evaluateJavascript("pauseTrailer()", null)
                    webView.onPause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    webView.onResume()
                    webView.evaluateJavascript("resumeTrailer()", null)
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AndroidView(
        factory = { webView },
        onRelease = { view ->
            runCatching {
                view.stopLoading()
                view.removeJavascriptInterface("StreamNetTrailer")
                view.destroy()
            }
        },
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .graphicsLayer { this.alpha = alpha }
    )
}
