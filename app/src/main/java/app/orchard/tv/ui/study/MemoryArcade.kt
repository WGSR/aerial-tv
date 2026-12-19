package app.orchard.tv.ui.study

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import app.orchard.tv.study.Study
import app.orchard.tv.study.WordPacks
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/**
 * The screen of Memory Flip (fork addition): three stages (4x3, 4x4, 5x4) of 3D card flips with
 * picture + English word + Chinese faces. Matching a pair speaks the word then the example
 * sentence through the bundled word-bank audio while 小豆 mirrors the text in the HUD marquee.
 * Pictures/words/sentences/audio come from the built-in bank plus parent-uploaded word packs.
 */
@Composable
fun MemoryArcadeScreen(
    kidId: String,
    kidName: String,
    grade: Int,
    onFinished: (correct: Int, earned: Int, wanted: Int) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val audio = remember { ArcadeAudio(context) }
    DisposableEffect(Unit) { onDispose { audio.release() } }

    val bridge = remember { MemoryBridge(context, kidId, audio) }
    bridge.onFinished = onFinished
    bridge.onExit = onBack

    val webRef = remember { arrayOfNulls<WebView>(1) }
    val focus = remember { FocusRequester() }
    val configJson = remember(kidId) { memoryConfig(context, kidId, kidName, grade) }

    bridge.onStart = {
        webRef[0]?.evaluateJavascript("window.startGame(" + JSONObject.quote(configJson) + ");", null)
    }
    bridge.onAudioEvent = { idx ->
        webRef[0]?.evaluateJavascript("window.memoryAudio($idx);", null)
    }

    fun sendKey(code: String) {
        webRef[0]?.evaluateJavascript("window.gameKey('$code');", null)
    }

    BackHandler { onBack() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070318))
            .focusRequester(focus)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val native = event.nativeKeyEvent
                val code = when (native.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> "left"
                    KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
                    KeyEvent.KEYCODE_DPAD_UP -> "up"
                    KeyEvent.KEYCODE_DPAD_DOWN -> "down"
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
                    KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_SPACE -> "ok"
                    KeyEvent.KEYCODE_Q, KeyEvent.KEYCODE_ESCAPE -> "q"
                    else -> null
                } ?: return@onPreviewKeyEvent false
                if (native.repeatCount == 0) sendKey(code)
                true
            }
            .focusable()
            .pointerInput(Unit) { detectTapGestures { runCatching { focus.requestFocus() } } }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(android.graphics.Color.rgb(7, 3, 24))
                    isFocusable = false
                    isFocusableInTouchMode = false
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = true
                    @Suppress("DEPRECATION")
                    settings.allowFileAccessFromFileURLs = true
                    @Suppress("DEPRECATION")
                    settings.allowUniversalAccessFromFileURLs = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webViewClient = WebViewClient()
                    addJavascriptInterface(bridge, "Android")
                    webRef[0] = this
                    loadUrl("file:///android_asset/study/memory.html")
                }
            },
            update = { webRef[0] = it },
        )
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { focus.requestFocus() }
        if (Study.sfxOn) audio.bgmStart()
    }
}

private fun memoryConfig(context: Context, kidId: String, kidName: String, grade: Int): String {
    val root = JSONObject()
    root.put("lang", Study.gameLang)
    root.put("sfx", Study.sfxOn)
    root.put("voice", Study.voiceEnglish)
    root.put("kid", kidId)
    root.put("kidName", kidName)
    root.put("grade", grade)
    root.put("points", Study.pointsOf(kidId))
    root.put("minutes", Study.minutesLeft())
    root.put("rate", Study.pointsPerMinute)
    root.put("earnedPoints", Study.earnedPointsToday(kidId))
    root.put("perRight", Study.POINTS_PER_RIGHT)
    val arr = JSONArray()
    var seq = 0
    for ((w, packId) in WordPacks.allWords(context)) {
        seq++
        val o = JSONObject()
        o.put("id", packId + "_" + w.id)
        o.put("emoji", w.emoji)
        o.put("img", w.img)
        o.put("word", w.word)
        o.put("zh", w.zh)
        o.put("sentence", w.sentence)
        o.put("sentenceZh", w.sentenceZh)
        o.put("wordAudio", w.wordAudio)
        o.put("sentenceAudio", w.sentenceAudio)
        o.put("order", seq)
        arr.put(o)
    }
    root.put("words", arr)
    return root.toString()
}

class MemoryBridge(
    context: Context,
    private val kidId: String,
    private val audio: ArcadeAudio,
) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val pairCount = AtomicInteger(0)
    private val wantedTotal = AtomicInteger(0)
    private val earnedTotal = AtomicInteger(0)

    @Volatile
    var onStart: (() -> Unit)? = null

    @Volatile
    var onFinished: ((correct: Int, earned: Int, wanted: Int) -> Unit)? = null

    @Volatile
    var onExit: (() -> Unit)? = null

    @Volatile
    var onAudioEvent: ((Int) -> Unit)? = null

    @JavascriptInterface
    fun ready() {
        main.postDelayed({ onStart?.invoke() }, 260)
    }

    @JavascriptInterface
    fun exitGame() {
        main.post { onExit?.invoke() }
    }

    @JavascriptInterface
    fun sfx(name: String) {
        audio.sfx(name)
    }

    @JavascriptInterface
    fun voice(key: String) {
        audio.voice(key)
    }

    @JavascriptInterface
    fun bgm(on: Boolean) {
        if (on) audio.bgmStart() else audio.bgmStop()
    }

    /** A pair was matched: count it and pay [pts]. Returns JSON with points/minutes/gained. */
    @JavascriptInterface
    fun addPoints(pts: Int): String {
        val want = pts.coerceIn(0, 120)
        pairCount.incrementAndGet()
        wantedTotal.addAndGet(want)
        val gained = Study.grantPoints(kidId, want)
        earnedTotal.addAndGet(gained)
        val out = JSONObject()
        out.put("gained", gained)
        out.put("points", Study.pointsOf(kidId))
        out.put("minutes", Study.minutesLeft(kidId))
        out.put("rate", Study.pointsPerMinute)
        return out.toString()
    }

    /**
     * Plays the word clip then the sentence clip on the single voice channel and tells the page
     * when each part starts (0 word, 1 sentence) and when the queue ends (2). If a path is empty
     * the native side skips it; the page still shows the matching subtitle.
     */
    @JavascriptInterface
    fun speakPair(wordPath: String?, sentencePath: String?) {
        val paths = listOf(wordPath ?: "", sentencePath ?: "")
        audio.playSequence(
            paths,
            onPart = { idx -> main.post { onAudioEvent?.invoke(idx) } },
            onDone = { main.post { onAudioEvent?.invoke(2) } },
        )
    }

    @JavascriptInterface
    fun finishRound() {
        val c = pairCount.get()
        val e = earnedTotal.get()
        val w = wantedTotal.get()
        main.post { onFinished?.invoke(c, e, w) }
    }
}