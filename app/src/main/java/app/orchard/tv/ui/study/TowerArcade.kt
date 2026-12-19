package app.orchard.tv.ui.study

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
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
import org.json.JSONObject

/**
 * The screen of the arcade Tower Defender game (fork addition): a full-screen WebView running
 * `assets/study/tower.html` over the approved 3D cabinet artwork, driven by the TV remote (or the
 * test-build virtual remote on phones). Questions, points, wallet and the exchange rate come from
 * the native side through the shared [MonopolyBridge]; the page only animates, shoots and asks.
 */
@Composable
fun TowerArcadeScreen(
    kidId: String,
    kidName: String,
    grade: Int,
    subject: String?,
    term: String?,
    onFinished: (correct: Int, earned: Int, wanted: Int) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val questions = remember(kidId, grade, subject, term) { prepareRound(context, kidId, grade, subject, term) }

    if (questions.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val audio = remember { ArcadeAudio(context) }
    DisposableEffect(Unit) { onDispose { audio.release() } }

    val bridge = remember(questions) { MonopolyBridge(context, kidId, questions, audio) }
    bridge.onFinished = onFinished
    bridge.onExit = onBack

    val webRef = remember { arrayOfNulls<WebView>(1) }
    val focus = remember { FocusRequester() }

    // Everything the page needs to configure itself; read once per round.
    val configJson = remember(questions) {
        // buildConfig is file-private in MonopolyArcade.kt; reuse the same payload shape via a local copy.
        val root = JSONObject()
        root.put("lang", Study.gameLang)
        root.put("sfx", Study.sfxOn)
        root.put("voice", Study.voiceEnglish)
        root.put("kid", kidId)
        root.put("grade", grade)
        root.put("rate", Study.pointsPerMinute)
        root.put("points", Study.pointsOf(kidId))
        root.put("minutes", Study.minutesLeft())
        root.put("earnedPoints", Study.earnedPointsToday(kidId))
        root.put("kidName", kidName)
        root.put("total", questions.size)
        root.put("perRight", Study.POINTS_PER_RIGHT)
        val arr = org.json.JSONArray()
        for (q in questions) {
            val o = JSONObject()
            o.put("stem", q.stem)
            o.put("answer", q.answer)
            val opts = org.json.JSONArray()
            for (t in q.options) opts.put(t)
            o.put("options", opts)
            o.put("explain", q.explain)
            arr.put(o)
        }
        root.put("questions", arr)
        root.toString()
    }

    bridge.onStart = {
        val code = "window.startGame(" + JSONObject.quote(configJson) + ");"
        webRef[0]?.evaluateJavascript(code, null)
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
                    else -> null
                } ?: return@onPreviewKeyEvent false
                if (native.repeatCount == 0) sendKey(code)
                true
            }
            .focusable()
            .pointerInput(Unit) {
                detectTapGestures { runCatching { focus.requestFocus() } }
            }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(android.graphics.Color.rgb(7, 3, 24))
                    isFocusable = false
                    isFocusableInTouchMode = false
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = false
                    settings.allowFileAccess = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webViewClient = WebViewClient()
                    addJavascriptInterface(bridge, "Android")
                    webRef[0] = this
                    loadUrl("file:///android_asset/study/tower.html")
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
