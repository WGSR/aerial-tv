package app.orchard.tv.ui.study

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.orchard.tv.R
import app.orchard.tv.study.MemoryGame
import app.orchard.tv.ui.components.Pressable
import app.orchard.tv.ui.theme.Glyph
import app.orchard.tv.ui.theme.GlyphIcon
import app.orchard.tv.ui.theme.Palette
import app.orchard.tv.ui.theme.Type
import app.orchard.tv.ui.theme.canvasDensity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max

/**
 * Memory Match (fork addition): the classic Concentration card game, played on its own and not
 * tied to any question. All cards lie face down; each turn flips two, a pair stays up, a miss
 * turns back after a moment. Three board sizes, best moves/time kept per board.
 */
class MemoryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContent {
            val metrics = resources.displayMetrics
            val canvas = Density(canvasDensity(metrics), LocalDensity.current.fontScale)
            CompositionLocalProvider(LocalDensity provides canvas) {
                MemoryScreen()
            }
        }
    }
}

private val CardColors = listOf(
    Color(0xFFE85D75), Color(0xFFF2994A), Color(0xFFD9B52B), Color(0xFF5BBF7A), Color(0xFF2AB7A9),
    Color(0xFF4FA8E8), Color(0xFF5B7FE8), Color(0xFF9B6BFF), Color(0xFFD46BC8), Color(0xFFE07A5F),
)

private val CardSize = 80.dp
private val CardGap = 9.dp
private const val MISMATCH_MS = 900L

private fun nextLevel(level: MemoryGame.Level): MemoryGame.Level {
    val all = MemoryGame.Level.values()
    return all[(level.ordinal + 1) % all.size]
}

@Composable
private fun MemoryScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var level by remember { mutableStateOf(MemoryGame.Level.Normal) }
    var order by remember { mutableStateOf(MemoryGame.deal(level)) }
    var matched by remember { mutableStateOf(emptySet<Int>()) }
    var open by remember { mutableStateOf(emptyList<Int>()) }
    var lock by remember { mutableStateOf(false) }
    var moves by remember { mutableStateOf(0) }
    var seconds by remember { mutableStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(true) }
    var previewLeft by remember { mutableStateOf(3) }
    var newRecord by remember { mutableStateOf(false) }
    var best by remember { mutableStateOf(MemoryGame.best(context, level)) }
    var gen by remember { mutableStateOf(0) }
    val startAt = remember { mutableStateOf(0L) }
    val cellFocus = remember(order.size) { List(order.size) { FocusRequester() } }
    val againFocus = remember { FocusRequester() }

    fun reset(newLevel: MemoryGame.Level) {
        gen += 1
        level = newLevel
        order = MemoryGame.deal(newLevel)
        matched = emptySet()
        open = emptyList()
        lock = false
        moves = 0
        seconds = 0
        running = false
        done = false
        preview = true
        previewLeft = 3
        newRecord = false
        startAt.value = 0L
        best = MemoryGame.best(context, newLevel)
    }

    fun flip(i: Int) {
        if (preview || lock || done || i in matched || i in open) return
        if (!running) {
            startAt.value = SystemClock.elapsedRealtime()
            seconds = 0
            running = true
        }
        val now = open + i
        if (now.size < 2) {
            open = now
            return
        }
        open = now
        moves += 1
        val g = gen
        if (order[now[0]] == order[now[1]]) {
            matched = matched + now[0] + now[1]
            open = emptyList()
            if (matched.size == order.size) {
                running = false
                done = true
                val took = max(1, ((SystemClock.elapsedRealtime() - startAt.value + 999) / 1000).toInt())
                seconds = took
                val hadBest = best != null
                val saved = MemoryGame.record(context, level, moves, took)
                best = MemoryGame.best(context, level)
                newRecord = saved && hadBest
            }
        } else {
            lock = true
            scope.launch {
                delay(MISMATCH_MS)
                // A restart or a new board bumps gen: an old timer must not clear the new board.
                if (gen == g) {
                    open = emptyList()
                    lock = false
                }
            }
        }
    }

    // Show every card face up for a few seconds first so the child can memorize them, then turn
    // them all face down and hand focus to the first card. A restart bumps gen to cancel this.
    LaunchedEffect(order, gen) {
        val total = when (level) {
            MemoryGame.Level.Easy -> 3
            MemoryGame.Level.Normal -> 3
            MemoryGame.Level.Hard -> 4
        }
        val g = gen
        preview = true
        for (n in total downTo 1) {
            previewLeft = n
            delay(1000)
        }
        if (gen == g) {
            preview = false
            // Let the cards become focusable again before asking for focus.
            delay(80)
            withFrameNanosCompat()
            runCatching { cellFocus[0].requestFocus() }
        }
    }
    // Timer: starts with the first flip, stops when the board is cleared or restarted.
    LaunchedEffect(running, gen) {
        if (!running) return@LaunchedEffect
        while (running && !done) {
            delay(250)
            if (!running || done) break
            seconds = ((SystemClock.elapsedRealtime() - startAt.value) / 1000).toInt()
        }
    }
    // The result panel takes focus when the board is cleared.
    LaunchedEffect(done) {
        if (!done) return@LaunchedEffect
        withFrameNanosCompat()
        runCatching { againFocus.requestFocus() }
    }

    Box(Modifier.fillMaxSize().background(Palette.Background)) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 36.dp, vertical = 18.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PillButton(
                    label = stringResource(R.string.memory_back),
                    glyph = Glyph.ChevronLeft,
                    enabled = !done,
                    onClick = { (context as? Activity)?.finish() },
                )
                BasicText(
                    stringResource(R.string.memory_title),
                    style = Type.Title.copy(color = Palette.Label),
                    modifier = Modifier.padding(start = 4.dp),
                )
                Spacer(Modifier.weight(1f))
                MemoryGame.Level.values().forEach { lv ->
                    val name = when (lv) {
                        MemoryGame.Level.Easy -> stringResource(R.string.memory_level_easy)
                        MemoryGame.Level.Normal -> stringResource(R.string.memory_level_normal)
                        MemoryGame.Level.Hard -> stringResource(R.string.memory_level_hard)
                    }
                    ChoiceChip(
                        label = "$name ${lv.cols}×${lv.rows}",
                        selected = lv == level,
                        enabled = !done,
                        onClick = { if (lv != level) reset(lv) },
                    )
                }
                PillButton(
                    label = stringResource(R.string.memory_restart),
                    glyph = Glyph.Play,
                    enabled = !done,
                    onClick = { reset(level) },
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().padding(start = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                StatText(stringResource(R.string.memory_moves), "$moves")
                StatText(stringResource(R.string.memory_pairs), "${matched.size / 2}/${order.size / 2}")
                StatText(stringResource(R.string.memory_time), MemoryGame.formatTime(seconds))
                val bestText = best?.let {
                    stringResource(R.string.memory_best_fmt, it.moves, MemoryGame.formatTime(it.seconds))
                } ?: stringResource(R.string.memory_best_none)
                StatText(stringResource(R.string.memory_best), bestText)
                if (preview) {
                    BasicText(
                        stringResource(R.string.memory_preview_count, previewLeft),
                        style = Type.Headline.copy(color = Palette.Orange),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(verticalArrangement = Arrangement.spacedBy(CardGap)) {
                    val rows = order.chunked(level.cols)
                    rows.forEachIndexed { r, row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(CardGap)) {
                            row.forEachIndexed { c, symbol ->
                                val index = r * level.cols + c
                                val isOpen = preview || index in matched || index in open
                                val isMatched = index in matched
                                MemoryCard(
                                    symbol = MemoryGame.symbols[symbol % MemoryGame.symbols.size],
                                    color = CardColors[symbol % CardColors.size],
                                    faceUp = isOpen,
                                    matched = isMatched,
                                    enabled = !done && !preview,
                                    focusRequester = cellFocus[index],
                                    onClick = { flip(index) },
                                    onKey = { e ->
                                        if (e.type != KeyEventType.KeyDown) return@MemoryCard false
                                        val rowsCount = rows.size
                                        val target = when (e.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_LEFT ->
                                                r * level.cols + (c - 1 + level.cols) % level.cols
                                            KeyEvent.KEYCODE_DPAD_RIGHT ->
                                                r * level.cols + (c + 1) % level.cols
                                            KeyEvent.KEYCODE_DPAD_DOWN ->
                                                ((r + 1) % rowsCount) * level.cols + c
                                            else -> -1
                                        }
                                        if (target < 0) return@MemoryCard false
                                        runCatching { cellFocus[target].requestFocus() }
                                        true
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        if (done) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.78f)),
                contentAlignment = Alignment.Center,
            ) {
                val pairs = order.size / 2
                val stars = MemoryGame.stars(pairs, moves)
                Column(
                    Modifier.width(480.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Palette.Glass)
                        .border(1.dp, Palette.Hairline, RoundedCornerShape(24.dp))
                        .padding(horizontal = 28.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BasicText(stringResource(R.string.memory_done_title), style = Type.Title.copy(color = Palette.Label))
                    Spacer(Modifier.height(8.dp))
                    BasicText(
                        "★".repeat(stars.coerceIn(0, 3)) + "☆".repeat((3 - stars).coerceIn(0, 3)),
                        style = Type.LargeTitle.copy(color = Palette.Orange, letterSpacing = 6.sp),
                    )
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        stringResource(R.string.memory_done_stats, moves, MemoryGame.formatTime(seconds)),
                        style = Type.Body.copy(color = Palette.SecondaryLabel),
                    )
                    if (newRecord) {
                        Spacer(Modifier.height(6.dp))
                        BasicText(stringResource(R.string.memory_new_record), style = Type.Headline.copy(color = Palette.Green))
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        ChoiceChip(
                            label = stringResource(R.string.memory_play_again),
                            selected = true,
                            enabled = true,
                            focusRequester = againFocus,
                            onClick = { reset(level) },
                        )
                        ChoiceChip(
                            label = stringResource(R.string.memory_next_level),
                            selected = false,
                            enabled = true,
                            onClick = { reset(nextLevel(level)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatText(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText(label, style = Type.Caption.copy(color = Palette.SecondaryLabel))
        BasicText(value, style = Type.Headline.copy(color = Palette.Label))
    }
}

@Composable
private fun PillButton(
    label: String,
    glyph: Glyph,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Pressable(onClick = onClick, enabled = enabled, focusedScale = 1.05f, label = label) { ps ->
        val bg = if (ps.focused) Palette.Focus else Palette.FillStrong
        val fg = if (ps.focused) Palette.OnFocus else Palette.Label
        Row(
            Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(bg).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            GlyphIcon(glyph, fg, 15.dp)
            BasicText(label, style = Type.Callout.copy(color = fg, fontWeight = FontWeight.Medium), maxLines = 1)
        }
    }
}

@Composable
private fun ChoiceChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    Pressable(
        onClick = onClick,
        enabled = enabled,
        focusRequester = focusRequester,
        focusedScale = 1.05f,
        label = label,
    ) { ps ->
        val bg = when {
            ps.focused -> Palette.Focus
            selected -> Palette.Orange
            else -> Palette.FillStrong
        }
        val fg = if (ps.focused) Palette.OnFocus else Palette.Label
        Box(
            Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(bg).padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                label,
                style = Type.Callout.copy(color = fg, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MemoryCard(
    symbol: String,
    color: Color,
    faceUp: Boolean,
    matched: Boolean,
    enabled: Boolean,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    onKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean,
) {
    val turn by animateFloatAsState(if (faceUp) 1f else 0f, tween(200), label = "card-flip")
    Pressable(
        onClick = onClick,
        enabled = enabled,
        focusRequester = focusRequester,
        focusedScale = 1.08f,
        label = if (faceUp) symbol else "?",
        onKey = onKey,
        modifier = Modifier.size(CardSize),
    ) { ps ->
        val border = when {
            ps.focused -> BorderStroke(3.dp, Palette.Focus)
            matched -> BorderStroke(2.dp, Palette.Green)
            else -> BorderStroke(1.dp, Palette.Hairline)
        }
        val showFace = turn > 0.5f
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    rotationY = 180f * turn
                    cameraDistance = 12f * density
                }
                .clip(RoundedCornerShape(14.dp))
                .background(if (showFace) color else Palette.FillStrong)
                .border(border, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (showFace) {
                Box(Modifier.graphicsLayer { rotationY = 180f }, contentAlignment = Alignment.Center) {
                    BasicText(
                        symbol,
                        style = Type.LargeTitle.copy(color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold),
                    )
                }
            } else {
                BasicText(
                    "?",
                    style = Type.Title.copy(color = Palette.SecondaryLabel, fontWeight = FontWeight.Bold),
                )
            }
        }
    }
}

private suspend fun withFrameNanosCompat() {
    androidx.compose.runtime.withFrameNanos { }
}
