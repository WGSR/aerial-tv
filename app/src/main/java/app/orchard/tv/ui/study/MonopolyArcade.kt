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
import app.orchard.tv.study.Cards
import app.orchard.tv.study.Questions
import app.orchard.tv.study.Study
import app.orchard.tv.study.CardPacks
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/** One prepared question of an arcade round: options already shuffled, [answer] indexes them. */
class ArcadeQuestion(
    val id: String,
    val stem: String,
    val options: List<String>,
    val answer: Int,
    val explain: String,
)

/**
 * The screen of the arcade Monopoly game (fork addition): a full-screen WebView running
 * `assets/study/monopoly.html` over the cabinet artwork, driven by the TV remote through
 * [MonopolyBridge]. Questions, points and the exchange rate come from the native side; the page
 * only animates and asks.
 */
@Composable
fun MonopolyArcadeScreen(
    kidId: String,
    kidName: String,
    grade: Int,
    subject: String?,
    term: String?,
    onFinished: (correct: Int, earned: Int, wanted: Int) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val questions = remember(kidId, grade, subject, term) { prepareMonopolyRound(context, kidId, grade, subject, term) }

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
    val configJson = remember(questions) { buildConfig(context, kidId, kidName, grade, questions, subject) }

    bridge.onStart = {
        val code = "window.startGame(" + JSONObject.quote(configJson) + ");"
        webRef[0]?.evaluateJavascript(code, null)
    }
    bridge.onAudio = { part ->
        webRef[0]?.evaluateJavascript("window.gameAudio($part);", null)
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
                    loadUrl("file:///android_asset/study/monopoly.html")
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

/** Shuffles options of each drawn question and remembers where the right one went. */
internal fun prepareRound(context: Context, kidId: String, grade: Int, subject: String?, term: String?): List<ArcadeQuestion> {
    if (subject == null) return emptyList()
    val bank = Questions.bank(context, grade, subject, term)
    if (bank.isEmpty()) return emptyList()
    val picked = Cards.order(context, kidId, bank, System.currentTimeMillis(), Study.ROUND)
    return picked.map { q ->
        val order = q.options.indices.shuffled()
        val answer = order.indexOf(q.answer).let { if (it < 0) 0 else it }
        ArcadeQuestion(
            id = q.id,
            stem = q.stem,
            options = order.map { q.options[it] },
            answer = answer,
            explain = q.explain,
        )
    }
}

/**
 * Monopoly-specific round: one question before every roll. For English, half of the round is
 * built from the five word-tiles on the board (Letter Hill / Word Bay / Sentence Bridge /
 * Tense Street / Dialogue Bay) so the quiz, the tile bubbles and the spoken clips reinforce the
 * same vocabulary; the rest comes from the normal (spaced-repetition ordered) subject bank.
 * Other subjects use the bank as-is since every property tile carries the kid's subject.
 */
internal fun prepareMonopolyRound(context: Context, kidId: String, grade: Int, subject: String?, term: String?): List<ArcadeQuestion> {
    val base = prepareRound(context, kidId, grade, subject, term)
    if (base.isEmpty() || subject != "english") return base
    val words = listOf(
        arrayOf("letter", "字母；信", "Write the letter on the line. 把这个字母写在横线上。"),
        arrayOf("word", "单词", "Say the new word out loud. 大声读出这个新单词。"),
        arrayOf("sentence", "句子", "Read the sentence with me. 和我一起读这个句子。"),
        arrayOf("tense", "时态", "Use the right tense in the sentence. 在句子里用正确的时态。"),
        arrayOf("dialogue", "对话", "Let us practice this dialogue together. 让我们一起练习这段对话。"),
    )
    val out = ArrayList<ArcadeQuestion>()
    var wi = 0
    var bi = 0
    val total = maxOf(base.size, 10)
    while (out.size < total && (wi < words.size || bi < base.size)) {
        if (wi < words.size && (out.size % 2 == 0 || bi >= base.size)) {
            val w = words[wi]
            val right = w[1]
            val opts = ArrayList<String>()
            opts.add(right)
            for (other in words) if (other[1] != right && opts.size < 4) opts.add(other[1])
            val shuffled = opts.shuffled()
            out.add(
                ArcadeQuestion(
                    id = "monopoly_word_" + w[0],
                    stem = "单词 “" + w[0] + "” 是什么意思？",
                    options = shuffled,
                    answer = shuffled.indexOf(right).let { if (it < 0) 0 else it },
                    explain = w[0] + "：" + right + "。例句：" + w[2],
                )
            )
            wi += 1
        } else if (bi < base.size) {
            out.add(base[bi]); bi += 1
        }
    }
    return out
}

/** The configuration handed to the page as `window.startGame(cfg)`. */
internal fun buildConfig(context: Context, kidId: String, kidName: String, grade: Int, questions: List<ArcadeQuestion>, subject: String? = null): String {
    val root = JSONObject()
    root.put("subject", subject ?: "math")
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
    root.put("ssrRate", Study.cardSsrRate)
    root.put("srRate", Study.cardSrRate)
    root.put("customPacks", CardPacks.manifest(context))
    val arr = JSONArray()
    for (q in questions) {
        val o = JSONObject()
        o.put("stem", q.stem)
        o.put("answer", q.answer)
        val opts = JSONArray()
        for (t in q.options) opts.put(t)
        o.put("options", opts)
        o.put("explain", q.explain)
        arr.put(o)
    }
    root.put("questions", arr)
    return root.toString()
}

/**
 * Bridges the page and the app. Lives on the JS bridge thread when the page calls it: answers are
 * checked and paid here (where the question bank, the spaced repetition record and the points
 * wallet live), the page is only told the result. Kept by the release build through the ProGuard
 * rule for this class name and its `@JavascriptInterface` methods.
 */
class MonopolyBridge(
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
    private val recorded = BooleanArray(questions.size)
    private val recordLock = Any()

    @Volatile
    var onStart: (() -> Unit)? = null

    @Volatile
    var onFinished: ((correct: Int, earned: Int, wanted: Int) -> Unit)? = null

    /** The page's virtual remote asked to leave (its Q button), same as the remote's Back key. */
    @Volatile
    var onExit: (() -> Unit)? = null

    /** Called on the main thread with 0/1 while a word/sentence clip starts and 2 when done. */
    @Volatile
    var onAudio: ((part: Int) -> Unit)? = null

    /** Clip names bundled under assets/study/monopoly/audio (tile_*.ogg, word_*.ogg, sen_*.ogg). */
    private val clipFiles: Set<String> = runCatching {
        app.assets.list("study/monopoly/audio")?.toSet() ?: emptySet()
    }.getOrDefault(emptySet())

    @JavascriptInterface
    fun exitGame() {
        audio.stopSequence()
        audio.stopVoice()
        main.post { onExit?.invoke() }
    }

    /** The page has loaded and is waiting for its configuration. */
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
        audio.voice(key)
    }

    /**
     * Plays the bundled English clip(s) for "tile:<idx>" (tile English name, plus word + example
     * sentence for the five English properties) or "en:<idx>". The sequence owns the speech
     * channel: announcer clips are paused while it plays and BGM is ducked, so English audio wins.
     */
    @JavascriptInterface
    fun speak(key: String) {
        if (!Study.voiceEnglish || !Study.sfxOn) {
            main.post { onAudio?.invoke(2) }
            return
        }
        val parts = key.split(":")
        val idx = parts.getOrNull(1)?.toIntOrNull()
        val type = parts.getOrNull(0)
        val paths = ArrayList<String>()
        if (idx != null) {
            fun add(name: String) {
                if ("$name.ogg" in clipFiles) paths.add("asset:study/monopoly/audio/$name.ogg")
            }
            if (type == "tile") {
                add("tile_$idx")
                if ("word_$idx.ogg" in clipFiles || "sen_$idx.ogg" in clipFiles) {
                    add("word_$idx"); add("sen_$idx")
                }
            } else if (type == "en") {
                add("word_$idx"); add("sen_$idx")
            }
        }
        if (paths.isEmpty()) {
            main.post { onAudio?.invoke(2) }
            return
        }
        audio.playSequence(
            paths,
            onPart = { part -> main.post { onAudio?.invoke(part) } },
            onDone = { main.post { onAudio?.invoke(2) } },
        )
    }

    /** Stops any running tile clip / sequence (used when a new turn or round starts). */
    @JavascriptInterface
    fun stopSpeech() {
        audio.stopSequence()
        audio.stopVoice()
    }

    @JavascriptInterface
    fun bgm(on: Boolean) {
        if (on) audio.bgmStart() else audio.bgmStop()
    }

    /**
     * Checks the chosen option of question [index] and pays [basePoints] when it is right (plus
     * the streak bonus every fifth right answer in a row). Returns a JSON string with `correct`,
     * `answer`, `explain`, `gained`, `bonus`, `points`, `minutes`, `rate`.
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
            return out.toString()
        }
        val right = choice == q.answer
        val fresh = synchronized(recordLock) {
            if (recorded[index]) false else {
                recorded[index] = true
                true
            }
        }
        var gained = 0
        var bonus = 0
        if (fresh) {
            runCatching { Cards.record(app, kidId, q.id, right, System.currentTimeMillis()) }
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
        return out.toString()
    }

    /** The page has shown its result screen for the last question. */
    @JavascriptInterface
    fun finishRound() {
        audio.stopSequence()
        val c = correctCount.get()
        val e = earnedTotal.get()
        val w = wantedTotal.get()
        main.post { onFinished?.invoke(c, e, w) }
    }
}