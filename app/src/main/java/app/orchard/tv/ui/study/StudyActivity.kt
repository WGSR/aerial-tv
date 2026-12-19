package app.orchard.tv.ui.study

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.orchard.tv.R
import app.orchard.tv.study.Cards
import app.orchard.tv.study.Game
import app.orchard.tv.study.Games
import app.orchard.tv.study.Questions
import app.orchard.tv.study.Study
import app.orchard.tv.ui.components.Pressable
import app.orchard.tv.ui.theme.Palette
import app.orchard.tv.ui.theme.Type
import app.orchard.tv.ui.theme.canvasDensity

/**
 * The questions a child answers before watching (fork addition): who is answering, which subject,
 * which game, then the round itself and what it won. Opening the app that was asked for closes it,
 * so the gate is never a dead end.
 */
class StudyActivity : ComponentActivity() {
    companion object {
        const val EXTRA_PKG = "app.orchard.tv.study.PKG"
        const val EXTRA_LABEL = "app.orchard.tv.study.LABEL"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Study.init(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // MainActivity hides the bars itself; without this the questions would sit under them.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val pkg = intent.getStringExtra(EXTRA_PKG)
        val label = intent.getStringExtra(EXTRA_LABEL) ?: ""
        setContent {
            val metrics = resources.displayMetrics
            val canvas = Density(canvasDensity(metrics), LocalDensity.current.fontScale)
            androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides canvas) {
                StudyFlow(pkg, label)
            }
        }
    }
}

private enum class Step { Who, Subject, Game, Round, Done }

private enum class Picked { None, Right, Wrong }

@Composable
private fun StudyFlow(pkg: String?, label: String) {
    val context = LocalContext.current
    var step by remember { mutableStateOf(Step.Who) }
    var kid by remember { mutableStateOf<Study.Kid?>(null) }
    var subject by remember { mutableStateOf<String?>(null) }
    var term by remember { mutableStateOf(Questions.TERM_ALL) }
    var game by remember { mutableStateOf(Games.all.first()) }
    var won by remember { mutableStateOf(0) }
    var added by remember { mutableStateOf(0) }

    // The arcade game paints its own full-screen cabinet; the Compose pages keep their padding.
    val who = kid
    val subj = subject
    if (step == Step.Round && (game.id == "monopoly" || game.id == "tower" || game.id == "match" || game.id == "cards" || game.id == "pet") && who != null && subj != null) {
        val onFinishedRound: (Int, Int, Int) -> Unit = { correct, earned, wanted ->
            won = wanted
            added = earned
            step = Step.Done
        }
        when (game.id) {
            "monopoly" -> MonopolyArcadeScreen(
                kidId = who.id, kidName = who.name, grade = who.grade,
                subject = subj, term = term,
                onFinished = onFinishedRound, onBack = { step = Step.Game },
            )
            "tower" -> TowerArcadeScreen(
                kidId = who.id, kidName = who.name, grade = who.grade,
                subject = subj, term = term,
                onFinished = onFinishedRound, onBack = { step = Step.Game },
            )
            "cards" -> CardsArcadeScreen(
                kidId = who.id, kidName = who.name, grade = who.grade,
                subject = subj, term = term,
                onFinished = onFinishedRound, onBack = { step = Step.Game },
            )
            "pet" -> PetArcadeScreen(
                kidId = who.id, kidName = who.name, grade = who.grade,
                subject = subj, term = term,
                onFinished = onFinishedRound, onBack = { step = Step.Game },
            )
            else -> MatchArcadeScreen(
                kidId = who.id, kidName = who.name, grade = who.grade,
                subject = subj, term = term,
                onFinished = onFinishedRound, onBack = { step = Step.Game },
            )
        }
        return
    }
    Column(
        Modifier.fillMaxSize().background(Palette.Background).padding(horizontal = 40.dp, vertical = 28.dp),
    ) {
        when (step) {
            Step.Who -> WhoScreen(
                onPick = { kid = it; step = Step.Subject },
                onCancel = { (context as? Activity)?.finish() },
            )
            Step.Subject -> SubjectScreen(
                kid = kid,
                term = term,
                onTerm = { term = it },
                onPick = { subject = it; step = Step.Game },
                onBack = { step = Step.Who },
            )
            Step.Game -> GameScreen(
                subject = subject,
                onPick = { game = it; step = Step.Round },
                onBack = { step = Step.Subject },
            )
            Step.Round -> RoundScreen(
                kid = kid,
                subject = subject,
                term = term,
                game = game,
                onRoundDone = { correct ->
                    // Games pay points; points turn into watching minutes at the parent's rate.
                    won = Study.roundPoints(correct)
                    added = kid?.let { Study.grantPoints(it.id, won) } ?: 0
                    step = Step.Done
                },
                onBack = { step = Step.Game },
            )
            Step.Done -> DoneScreen(
                kid = kid,
                added = added,
                wanted = won,
                appLabel = label,
                onWatch = {
                    val a = context as? Activity
                    openTarget(context, pkg)
                    a?.finish()
                },
                onHome = { (context as? Activity)?.finish() },
            )
        }
    }
}

/** Opens the app that was waiting for the questions, through the same intents a tile uses. */
private fun openTarget(context: Context, pkg: String?) {
    if (pkg == null) return
    runCatching {
        val pm = context.packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
}

@Composable
private fun Heading(title: String, subtitle: String? = null) {
    BasicText(title, style = Type.LargeTitle)
    if (subtitle != null) {
        Spacer(Modifier.height(6.dp))
        BasicText(subtitle, style = Type.Callout)
    }
    Spacer(Modifier.height(22.dp))
}

@Composable
private fun WhoScreen(onPick: (Study.Kid) -> Unit, onCancel: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Heading(stringResource(R.string.study_who), stringResource(R.string.study_who_hint))
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Study.kids.forEachIndexed { i, kid ->
            Pressable(
                onClick = { onPick(kid) },
                modifier = Modifier.width(260.dp).height(150.dp),
                focusRequester = if (i == 0) first else null,
            ) { ps ->
                Column(
                    Modifier.fillMaxSize()
                        .background(if (ps.focused) Palette.Focus else Palette.Glass, RoundedCornerShape(18.dp))
                        .padding(20.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    BasicText(kid.name, style = Type.LargeTitle.copy(color = if (ps.focused) Palette.OnFocus else Palette.Label))
                    Spacer(Modifier.height(4.dp))
                    // A parent-added profile keeps its own name, so the grade it answers is shown too.
                    if (kid.name != Study.gradeLabel(kid.grade)) {
                        BasicText(
                            Study.gradeLabel(kid.grade),
                            style = Type.Caption.copy(color = if (ps.focused) Palette.OnFocus else Palette.SecondaryLabel),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        stringResource(R.string.study_wallet_who, Study.pointsOf(kid.id), Study.minutesLeft(kid.id)),
                        style = Type.Callout.copy(color = if (ps.focused) Palette.OnFocus else Palette.SecondaryLabel),
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(20.dp))
    val context = LocalContext.current
    TextButton(stringResource(R.string.study_memory_free), {
        runCatching { context.startActivity(Intent(context, MemoryActivity::class.java)) }
    })
    Spacer(Modifier.height(12.dp))
    TextButton(stringResource(R.string.study_cancel), onCancel)
}

@Composable
private fun SubjectScreen(
    kid: Study.Kid?,
    term: String,
    onTerm: (String) -> Unit,
    onPick: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val subjects = remember(kid) { kid?.let { Questions.available(context, it.grade) } ?: emptyList() }
    val first = remember { FocusRequester() }
    LaunchedEffect(kid) { runCatching { first.requestFocus() } }
    Heading(stringResource(R.string.study_subject), kid?.let { stringResource(R.string.study_answering, it.name) })
    // Semester filter: every question carries a term ("上" / "下"); All is the default.
    val options = listOf(
        Questions.TERM_ALL to R.string.study_term_all,
        Questions.terms[0] to R.string.study_term_first,
        Questions.terms[1] to R.string.study_term_second,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(stringResource(R.string.study_term), style = Type.Caption.copy(color = Palette.SecondaryLabel))
        Spacer(Modifier.width(4.dp))
        options.forEachIndexed { i, (value, label) ->
            TermChip(
                label = stringResource(label),
                selected = term == value,
                onClick = { onTerm(value) },
                requester = if (i == 0) first else null,
            )
        }
    }
    Spacer(Modifier.height(16.dp))
    if (subjects.isEmpty()) {
        BasicText(stringResource(R.string.study_no_bank), style = Type.Body)
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            subjects.forEachIndexed { i, key ->
                val games = Games.forSubject(key)
                val count = remember(kid, term, key) { Questions.bank(context, kid?.grade ?: 2, key, term).size }
                Pressable(
                    onClick = { if (games.isNotEmpty() && count > 0) onPick(key) },
                    enabled = games.isNotEmpty() && count > 0,
                    modifier = Modifier.width(160.dp).height(120.dp),
                ) { ps ->
                    Column(
                        Modifier.fillMaxSize()
                            .background(if (ps.focused) Palette.Focus else Palette.Glass, RoundedCornerShape(18.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        BasicText(
                            subjectName(key),
                            style = Type.Title.copy(color = if (ps.focused) Palette.OnFocus else Palette.Label),
                        )
                        Spacer(Modifier.height(6.dp))
                        BasicText(
                            if (games.isEmpty()) stringResource(R.string.study_coming) else stringResource(R.string.study_question_count, count),
                            style = Type.Caption.copy(color = if (ps.focused) Palette.OnFocus else Palette.SecondaryLabel),
                        )
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(24.dp))
    TextButton(stringResource(R.string.study_back), onBack)
}

@Composable
private fun GameScreen(subject: String?, onPick: (Game) -> Unit, onBack: () -> Unit) {
    val games = remember(subject) { subject?.let { Games.forSubject(it) } ?: emptyList() }
    val first = remember { FocusRequester() }
    LaunchedEffect(games) { runCatching { first.requestFocus() } }
    Heading(stringResource(R.string.study_pick_game))
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        games.forEachIndexed { i, g ->
            Pressable(
                onClick = { onPick(g) },
                modifier = Modifier.width(200.dp).height(110.dp),
                focusRequester = if (i == 0) first else null,
            ) { ps ->
                Column(
                    Modifier.fillMaxSize()
                        .background(if (ps.focused) Palette.Focus else Palette.Glass, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    BasicText(subjectName(subject ?: ""), style = Type.Caption.copy(color = if (ps.focused) Palette.OnFocus else Palette.SecondaryLabel))
                    Spacer(Modifier.height(6.dp))
                    BasicText(g.name, style = Type.Title.copy(color = if (ps.focused) Palette.OnFocus else Palette.Label))
                }
            }
        }
    }
    Spacer(Modifier.height(24.dp))
    TextButton(stringResource(R.string.study_back), onBack)
}

/**
 * The round: a question at a time under the strip of the picked game ([GameHud]). A right answer
 * moves the game forward, a wrong one holds it back, and both show the explanation before the
 * next question.
 */
@Composable
private fun RoundScreen(
    kid: Study.Kid?,
    subject: String?,
    term: String,
    game: Game,
    onRoundDone: (Int) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val grade = kid?.grade ?: 2
    val kidId = kid?.id ?: Study.kids.first().id
    // Spaced repetition: questions whose review is due come first, then unseen ones, then the
    // ones scheduled furthest out; the order is drawn when the round starts.
    val questions = remember(kid, subject, term) {
        val bank = subject?.let { Questions.bank(context, grade, it, term) } ?: emptyList()
        Cards.order(context, kidId, bank, System.currentTimeMillis(), Study.ROUND)
    }
    var index by remember { mutableStateOf(0) }
    var correct by remember { mutableStateOf(0) }
    var wrong by remember { mutableStateOf(0) }
    var picked by remember { mutableStateOf(Picked.None) }
    var chosen by remember { mutableStateOf(-1) }
    if (questions.isEmpty()) {
        Heading(stringResource(R.string.study_no_bank))
        TextButton(stringResource(R.string.study_back), onBack)
        return
    }
    val q = questions[index.coerceIn(0, questions.lastIndex)]
    // The sample banks put the right answer first; the order on screen is drawn fresh each time.
    val order = remember(q.id) { q.options.indices.shuffled() }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            stringResource(R.string.study_progress, index + 1, questions.size),
            style = Type.Headline,
        )
        Spacer(Modifier.width(16.dp))
        BasicText(game.name, style = Type.Caption)
        Spacer(Modifier.weight(1f))
        BasicText(
            stringResource(R.string.study_score, kid?.name ?: "", correct),
            style = Type.Caption,
        )
    }
    Spacer(Modifier.height(8.dp))
    GameHud(game, correct, wrong, questions.size, Modifier.fillMaxWidth())
    Spacer(Modifier.height(14.dp))
    BasicText(q.stem, style = Type.LargeTitle)
    Spacer(Modifier.height(18.dp))
    val letters = listOf("A", "B", "C", "D")
    val first = remember(q.id) { FocusRequester() }
    LaunchedEffect(q.id) { runCatching { first.requestFocus() } }
    // Once an answer is in, the four options stop taking focus: without this the remote would
    // have nowhere to go and the round could not be continued.
    val nextFocus = remember { FocusRequester() }
    LaunchedEffect(picked != Picked.None) {
        if (picked != Picked.None) runCatching { nextFocus.requestFocus() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (row in 0 until 2) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                for (col in 0 until 2) {
                    val at = row * 2 + col
                    if (at >= order.size) continue
                    val original = order[at]
                    val state = when {
                        picked == Picked.None -> Picked.None
                        original == q.answer -> Picked.Right
                        original == chosen -> Picked.Wrong
                        else -> Picked.None
                    }
                    OptionCard(
                        label = letters.getOrElse(at) { "" },
                        text = q.options[original],
                        state = state,
                        enabled = picked == Picked.None,
                        requester = if (at == 0) first else null,
                        // The memory game hides the options face down: the focused card turns over.
                        conceal = game.id == "memory" && picked == Picked.None,
                        onClick = {
                            if (picked != Picked.None) return@OptionCard
                            chosen = original
                            val right = original == q.answer
                            picked = if (right) Picked.Right else Picked.Wrong
                            Cards.record(context, kidId, q.id, right, System.currentTimeMillis())
                            if (right) correct += 1 else wrong += 1
                        },
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    Box(Modifier.fillMaxWidth().height(60.dp)) {
        if (picked != Picked.None) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    BasicText(
                        if (picked == Picked.Right) stringResource(R.string.study_right) else stringResource(R.string.study_wrong, q.options[q.answer]),
                        style = Type.Headline.copy(color = if (picked == Picked.Right) Palette.Green else Palette.Orange),
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(q.explain, style = Type.Callout)
                }
                Spacer(Modifier.width(16.dp))
                TextButton(
                    if (index == questions.lastIndex) stringResource(R.string.study_finish) else stringResource(R.string.study_next),
                    onClick = {
                        picked = Picked.None
                        chosen = -1
                        if (index == questions.lastIndex) onRoundDone(correct) else index += 1
                    },
                    requester = nextFocus,
                )
            }
        }
    }
}

@Composable
private fun OptionCard(
    label: String,
    text: String,
    state: Picked,
    enabled: Boolean,
    requester: FocusRequester?,
    conceal: Boolean = false,
    onClick: () -> Unit,
) {
    Pressable(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.width(420.dp).height(58.dp),
        focusRequester = requester,
    ) { ps ->
        val background = when {
            state == Picked.Right -> Palette.Green
            state == Picked.Wrong -> Palette.Red
            ps.focused -> Palette.Focus
            else -> Palette.Glass
        }
        val ink = if (ps.focused && state == Picked.None) Palette.OnFocus else Palette.Label
        Row(
            Modifier.fillMaxSize().background(background, RoundedCornerShape(14.dp)).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(label, style = Type.Headline.copy(color = ink))
            Spacer(Modifier.width(12.dp))
            BasicText(if (conceal && !ps.focused) "?" else text, style = Type.Body.copy(color = ink), maxLines = 2)
        }
    }
}

@Composable
private fun DoneScreen(
    kid: Study.Kid?,
    added: Int,
    wanted: Int,
    appLabel: String,
    onWatch: () -> Unit,
    onHome: () -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Heading(stringResource(R.string.study_done_title), kid?.let { stringResource(R.string.study_answering, it.name) })
    BasicText(stringResource(R.string.study_done_earned, added), style = Type.LargeTitle.copy(color = Palette.Orange))
    Spacer(Modifier.height(8.dp))
    if (added < wanted) {
        BasicText(stringResource(R.string.study_done_capped), style = Type.Callout)
        Spacer(Modifier.height(4.dp))
    }
    BasicText(
        stringResource(
            R.string.study_done_wallet,
            kid?.let { Study.pointsOf(it.id) } ?: 0,
            kid?.let { Study.minutesLeft(it.id) } ?: 0,
        ),
        style = Type.Callout,
    )
    Spacer(Modifier.height(4.dp))
    BasicText(stringResource(R.string.study_done_rate, Study.pointsPerMinute), style = Type.Caption.copy(color = Palette.SecondaryLabel))
    Spacer(Modifier.height(26.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        TextButton(
            if (appLabel.isEmpty()) stringResource(R.string.study_watch) else stringResource(R.string.study_watch_app, appLabel),
            onWatch,
            requester = first,
        )
        TextButton(stringResource(R.string.study_home), onHome)
    }
}

@Composable
private fun TermChip(label: String, selected: Boolean, onClick: () -> Unit, requester: FocusRequester? = null) {
    Pressable(
        onClick = onClick,
        modifier = Modifier.height(44.dp).width(140.dp),
        focusRequester = requester,
    ) { ps ->
        Box(
            Modifier.fillMaxSize().background(
                when {
                    ps.focused -> Palette.Focus
                    selected -> Palette.Blue
                    else -> Palette.Fill
                },
                RoundedCornerShape(12.dp),
            ),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(label, style = Type.Headline.copy(color = if (ps.focused) Palette.OnFocus else Palette.Label))
        }
    }
}

@Composable
private fun TextButton(label: String, onClick: () -> Unit, requester: FocusRequester? = null) {
    Pressable(
        onClick = onClick,
        modifier = Modifier.height(52.dp).width(220.dp),
        focusRequester = requester,
    ) { ps ->
        Box(
            Modifier.fillMaxSize()
                .background(if (ps.focused) Palette.Focus else Palette.Fill, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(label, style = Type.Headline.copy(color = if (ps.focused) Palette.OnFocus else Palette.Label))
        }
    }
}

/** Subject names are part of the questions, which are Chinese whatever the TV's language. */
private fun subjectName(key: String): String = when (key) {
    "chinese" -> "语文"
    "math" -> "数学"
    "english" -> "英语"
    "morality" -> "道德与法治"
    "science" -> "科学"
    else -> key
}
