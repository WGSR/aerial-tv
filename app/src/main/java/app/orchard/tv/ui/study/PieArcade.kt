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
import app.orchard.tv.study.ArcadeQuestion
import app.orchard.tv.study.Cards
import app.orchard.tv.study.Questions
import app.orchard.tv.study.Study
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/**
 * The screen of the arcade Pie Rain game (fork addition, 天上掉馅饼): a full-screen WebView running
 * `assets/study/pie.html`. The existing question bank of the child's chosen subject/term feeds the
 * round through [prepareRound]; a hungry 2D kitten at the bottom catches falling answer pies.
 * The native bridge checks answers, records spacing repetition, pays points and plays the bundled
 * answer / example-sentence audio clips shipped under `assets/study/pie/audio/`.
 */
@Composable
fun PieArcadeScreen(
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

    val bridge = remember(questions) { PieBridge(context, kidId, questions, audio) }
    bridge.onFinished = onFinished
    bridge.onExit = onBack

    val webRef = remember { arrayOfNulls<WebView>(1) }
    val focus = remember { FocusRequester() }
    val configJson = remember(questions) { buildPieConfig(context, kidId, kidName, grade, subject, term, questions) }

    bridge.onStart = {
        val code = "window.startGame(" + JSONObject.quote(configJson) + ");"
        webRef[0]?.evaluateJavascript(code, null)
    }
    bridge.onPieAudio = { part ->
        webRef[0]?.evaluateJavascript("window.pieAudio($part);", null)
    }

    fun sendKey(code: String) {
        webRef[0]?.evaluateJavascript("window.gameKey('$code');", null)
    }

    BackHandler { onBack() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF080D1F))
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
                // Left/right repeat while held so the kitten glides across the stage.
                if (native.repeatCount == 0 || code == "left" || code == "right") sendKey(code)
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
                    setBackgroundColor(android.graphics.Color.rgb(8, 13, 31))
                    isFocusable = false
                    isFocusableInTouchMode = false
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = false
                    settings.allowFileAccess = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webViewClient = WebViewClient()
                    addJavascriptInterface(bridge, "Android")
                    webRef[0] = this
                    loadUrl("file:///android_asset/study/pie.html")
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

private fun pieGradeLabel(grade: Int): String = if (grade == 2) "二年级" else "六年级"

private fun pieSubjectLabel(subject: String?): String = when (subject) {
    "chinese" -> "语文"
    "math" -> "数学"
    "english" -> "英语"
    "morality" -> "道法"
    "science" -> "科学"
    else -> "综合"
}

/** "全学期" / "上学期" / "下学期"; mirrors the parent-side term chips. */
private fun pieTermLabel(term: String?): String = when (term) {
    "上" -> "上学期"
    "下" -> "下学期"
    else -> "全学期"
}

/** Everything the Pie Rain page needs for one round, including bundled answer audio paths. */
internal fun buildPieConfig(
    context: Context,
    kidId: String,
    kidName: String,
    grade: Int,
    subject: String?,
    term: String?,
    questions: List<ArcadeQuestion>,
): String {
    val audioFiles = runCatching { context.assets.list("study/pie/audio")?.toSet() ?: emptySet() }.getOrDefault(emptySet())
    val withAudio = Study.sfxOn && Study.voiceEnglish && audioFiles.isNotEmpty()
    val bankCount = Questions.bank(context, grade, subject ?: "math", term ?: "").size
    val root = JSONObject()
    root.put("lang", Study.gameLang)
    root.put("sfx", Study.sfxOn)
    root.put("voice", Study.voiceEnglish)
    root.put("kid", kidId)
    root.put("grade", grade)
    root.put("gradeLabel", pieGradeLabel(grade))
    root.put("subjectLabel", pieSubjectLabel(subject))
    root.put("termLabel", pieTermLabel(term))
    root.put("bankCount", bankCount)
    root.put("rate", Study.pointsPerMinute)
    root.put("points", Study.pointsOf(kidId))
    root.put("minutes", Study.minutesLeft())
    root.put("earnedPoints", Study.earnedPointsToday(kidId))
    root.put("kidName", kidName)
    root.put("total", questions.size)
    root.put("perRight", Study.POINTS_PER_RIGHT)
    val arr = JSONArray()
    for (q in questions) {
        val o = JSONObject()
        o.put("id", q.id)
        o.put("stem", q.stem)
        o.put("answer", q.answer)
        val opts = JSONArray()
        for (t in q.options) opts.put(t)
        o.put("options", opts)
        o.put("explain", q.explain)
        val clips = JSONArray()
        if (withAudio) {
            val a = "study/pie/audio/${q.id}_a.ogg"
            val e = "study/pie/audio/${q.id}_e.ogg"
            if (a.substringAfterLast('/') in audioFiles) clips.put("asset:$a")
            if (e.substringAfterLast('/') in audioFiles) clips.put("asset:$e")
        }
        o.put("audio", clips)
        arr.put(o)
    }
    root.put("questions", arr)
    return root.toString()
}

/**
 * Pie Rain bridge. Unlike the one-shot quiz cabinets, the result screen can replay wrong words or
 * start another round without leaving the WebView, so each submitted wave is recorded as it comes
 * (the page calls [submitAnswer] exactly once per resolved question). [submitAnswer] also returns
 * `fresh` (true when the card had never been seen) so the page can count "new words".
 */
class PieBridge(
    context: Context,
    private val kidId: String,
    private val questions: List<ArcadeQuestion>,
    private val audio: ArcadeAudio,
) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val correctCount = AtomicInteger(0)
    private val earnedTotal = AtomicInteger(0)
    private val wantedTotal = AtomicInteger(0)
    private val recordLock = Any()

    /** Bundled answer / explanation clip paths per question index (empty for non-English banks). */
    val clipPaths: Map<Int, List<String>> = run {
        val files = runCatching { app.assets.list("study/pie/audio")?.toSet() ?: emptySet() }.getOrDefault(emptySet())
        val map = HashMap<Int, List<String>>()
        if (Study.sfxOn && Study.voiceEnglish) {
            for ((i, q) in questions.withIndex()) {
                val list = ArrayList<String>(2)
                if ("${q.id}_a.ogg" in files) list.add("asset:study/pie/audio/${q.id}_a.ogg")
                if ("${q.id}_e.ogg" in files) list.add("asset:study/pie/audio/${q.id}_e.ogg")
                if (list.isNotEmpty()) map[i] = list
            }
        }
        map
    }

    @Volatile
    var onStart: (() -> Unit)? = null

    @Volatile
    var onFinished: ((correct: Int, earned: Int, wanted: Int) -> Unit)? = null

    @Volatile
    var onExit: (() -> Unit)? = null

    /** Called on the main thread with 0/1 for each clip part, 2 when the sequence finishes. */
    @Volatile
    var onPieAudio: ((part: Int) -> Unit)? = null

    @JavascriptInterface
    fun exitGame() {
        audio.stopSequence()
        main.post { onExit?.invoke() }
    }

    @JavascriptInterface
    fun ready() {
        main.postDelayed({ onStart?.invoke() }, 260)
    }

    @JavascriptInterface
    fun sfx(name: String) {
        audio.sfx(name)
    }

    @JavascriptInterface
    fun voice(key: String) {
        // A wrong/miss line must cut any answer clip still playing.
        if (key.endsWith("_wrong")) audio.voiceInterrupt(key) else audio.voice(key)
    }

    @JavascriptInterface
    fun bgm(on: Boolean) {
        if (on) audio.bgmStart() else audio.bgmStop()
    }

    /** Plays the bundled "answer + explanation" clips for question [index]. */
    @JavascriptInterface
    fun speakPie(index: Int) {
        val paths = clipPaths[index]
        if (paths.isNullOrEmpty()) {
            main.post { onPieAudio?.invoke(2) }
            return
        }
        audio.playSequence(
            paths,
            onPart = { part -> main.post { onPieAudio?.invoke(part) } },
            onDone = { main.post { onPieAudio?.invoke(2) } },
        )
    }

    /**
     * Checks [choice] for question [index], records spacing repetition and pays [basePoints] when
     * right (plus a bonus every fifth right answer). Returns JSON: correct, answer, explain,
     * gained, bonus, points, minutes, rate, fresh.
     */
    @JavascriptInterface
    fun submitAnswer(index: Int, choice: Int, basePoints: Int): String {
        val q = questions.getOrNull(index)
        val out = JSONObject()
        if (q == null) {
            out.put("correct", false)
            out.put("answer", -1)
            out.put("explain", "")
            out.put("gained", 0)
            out.put("bonus", 0)
            out.put("points", 0)
            out.put("minutes", 0)
            out.put("rate", Study.pointsPerMinute)
            out.put("fresh", false)
            return out.toString()
        }
        val right = choice == q.answer
        var gained = 0
        var bonus = 0
        var fresh = false
        synchronized(recordLock) {
            fresh = runCatching {
                Cards.record(app, kidId, q.id, right, System.currentTimeMillis())
            }.getOrDefault(false)
            if (right) {
                val count = correctCount.incrementAndGet()
                val base = basePoints.coerceIn(0, 100)
                bonus = if (count % Study.STREAK_EVERY == 0) Study.STREAK_BONUS else 0
                wantedTotal.addAndGet(base + bonus)
                gained = Study.grantPoints(kidId, base + bonus)
                earnedTotal.addAndGet(gained)
            }
        }
        out.put("correct", right)
        out.put("answer", q.answer)
        out.put("explain", q.explain)
        out.put("gained", gained)
        out.put("bonus", bonus)
        out.put("points", Study.pointsOf(kidId))
        out.put("minutes", Study.minutesLeft())
        out.put("rate", Study.pointsPerMinute)
        out.put("fresh", fresh)
        return out.toString()
    }

    /** Kept for bridge parity; the Pie Rain page manages its own result screen. */
    @JavascriptInterface
    fun finishRound() {
        val c = correctCount.get()
        val e = earnedTotal.get()
        val w = wantedTotal.get()
        main.post { onFinished?.invoke(c, e, w) }
    }
}