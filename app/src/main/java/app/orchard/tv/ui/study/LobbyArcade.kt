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
import app.orchard.tv.study.Game
import app.orchard.tv.study.Games
import app.orchard.tv.study.Questions
import app.orchard.tv.study.Study
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Arcade Hall (fork addition): after picking a child the app lands here, showing only the
 * cabinets a parent opened for that child. The page is a full-screen WebView driven by the remote
 * through [LobbyBridge]; picking a cabinet returns its id to the Compose flow.
 */
@Composable
fun LobbyArcadeScreen(
    kidId: String,
    kidName: String,
    grade: Int,
    onPick: (Game) -> Unit,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val audio = remember { ArcadeAudio(context) }
    DisposableEffect(Unit) { onDispose { audio.release() } }

    val bridge = remember { LobbyBridge(context, audio) }
    bridge.onPick = { id -> onPick(Games.named(id)) }
    bridge.onExit = onExit

    val webRef = remember { arrayOfNulls<WebView>(1) }
    val focus = remember { FocusRequester() }
    val configJson = remember(kidId, grade) { lobbyConfig(context, kidId, kidName, grade) }

    bridge.onStart = {
        webRef[0]?.evaluateJavascript("window.startGame(" + JSONObject.quote(configJson) + ");", null)
    }

    fun sendKey(code: String) {
        webRef[0]?.evaluateJavascript("window.gameKey('$code');", null)
    }

    BackHandler { onExit() }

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
                    settings.mediaPlaybackRequiresUserGesture = false
                    webViewClient = WebViewClient()
                    addJavascriptInterface(bridge, "Android")
                    webRef[0] = this
                    loadUrl("file:///android_asset/study/lobby.html")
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

private fun subjectLabel(key: String): String = when (key) {
    "chinese" -> "语文"
    "math" -> "数学"
    "english" -> "英语"
    "morality" -> "道德与法治"
    "science" -> "科学"
    else -> key
}

private fun termLabel(term: String): String = when (term) {
    "" -> "全部"
    "上" -> "上册"
    "下" -> "下册"
    else -> term
}

private fun lobbyConfig(context: Context, kidId: String, kidName: String, grade: Int): String {
    val kid = Study.kids.firstOrNull { it.id == kidId }
    val opened = if (kid != null) Study.enabledGames(kid) else Games.all
    val subject = if (kid != null) Study.effectiveSubject(context, kid) else "math"
    val term = if (kid != null) Study.effectiveTerm(context, kid, subject) else Questions.TERM_ALL
    val count = Questions.bank(context, grade, subject, term).size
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
    root.put("subject", subject)
    root.put("subjectLabel", subjectLabel(subject))
    root.put("termLabel", termLabel(term))
    root.put("bankCount", count)
    val arr = JSONArray()
    for (g in opened) {
        val o = JSONObject()
        o.put("id", g.id)
        o.put("name", g.name)
        o.put("bankCount", count)
        o.put("subjectLabel", subjectLabel(subject))
        arr.put(o)
    }
    root.put("games", arr)
    return root.toString()
}

class LobbyBridge(
    context: Context,
    private val audio: ArcadeAudio,
) {
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    var onStart: (() -> Unit)? = null

    @Volatile
    var onPick: ((String) -> Unit)? = null

    @Volatile
    var onExit: (() -> Unit)? = null

    @JavascriptInterface
    fun ready() {
        main.postDelayed({ onStart?.invoke() }, 260)
    }

    @JavascriptInterface
    fun pick(id: String) {
        main.post { onPick?.invoke(id) }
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
}