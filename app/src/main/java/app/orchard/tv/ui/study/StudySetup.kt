package app.orchard.tv.ui.study

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.orchard.tv.R
import app.orchard.tv.study.CardPacks
import app.orchard.tv.study.Games
import app.orchard.tv.study.Questions
import app.orchard.tv.study.WordPacks
import app.orchard.tv.apps.AppEntry
import app.orchard.tv.study.Study
import app.orchard.tv.guard.UninstallGuard
import app.orchard.tv.study.StudyWatch
import app.orchard.tv.ui.components.Pressable
import app.orchard.tv.ui.components.consumeTaps
import app.orchard.tv.ui.components.liquidGlass
import app.orchard.tv.ui.components.smoothBackground
import app.orchard.tv.ui.theme.Glyph
import app.orchard.tv.ui.theme.GlyphIcon
import app.orchard.tv.ui.theme.Motion
import app.orchard.tv.ui.theme.Palette
import app.orchard.tv.ui.theme.Type

/**
 * The study gate's settings for a parent (fork addition), reached from Personalize behind the PIN:
 * whether every app is gated or only the ones ticked here, the two children's minutes today, and
 * the list of apps a tick gates. Each change is kept at once; Back returns to Personalize.
 */
@Composable
fun StudySetupSheet(visible: Boolean, candidates: List<AppEntry>, onDismiss: () -> Unit) {
    BackHandler(enabled = visible, onBack = onDismiss)
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200, easing = Motion.EaseOut)) + scaleIn(tween(300, easing = Motion.Drawer), initialScale = 0.94f),
        exit = fadeOut(tween(150, easing = Motion.EaseOut)) + scaleOut(tween(150, easing = Motion.EaseOut), targetScale = 0.97f),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
            Row(
                Modifier
                    .width(912.dp)
                    .height(500.dp)
                    .consumeTaps()
                    .liquidGlass(28.dp)
                    .padding(start = 28.dp, end = 20.dp, top = 24.dp, bottom = 16.dp),
            ) {
                Settings(onDismiss, Modifier.width(480.dp).fillMaxHeight())
                Spacer(Modifier.width(24.dp))
                AppList(candidates, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun Settings(onDismiss: () -> Unit, modifier: Modifier) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    // The gate lives outside Compose's state: these mirrors redraw the sheet as it is edited.
    var gateAll by remember { mutableStateOf(Study.gateAll) }
    var tick by remember { mutableStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    val cleared = stringResource(R.string.study_set_reset_done)
    val kidsHint = stringResource(R.string.study_set_kids_hint)
    val added = stringResource(R.string.study_set_kid_added)
    val removed = stringResource(R.string.study_set_kid_removed)
    val lastKid = stringResource(R.string.study_set_kid_last)
    val gradeChanged = stringResource(R.string.study_set_kid_grade)
    val langChanged = stringResource(R.string.study_set_game_lang_note)
    val voiceNote = stringResource(R.string.study_set_voice_note)
    val sfxNote = stringResource(R.string.study_set_sfx_note)
    val cardPresets = listOf(
        Triple(3, 15, stringResource(R.string.study_card_preset_std)),
        Triple(5, 20, stringResource(R.string.study_card_preset_friendly)),
        Triple(1, 8, stringResource(R.string.study_card_preset_rare)),
    )
    // Arcade options live in Study too; mirrors redraw the chips when a parent taps one.
    var gameLang by remember { mutableStateOf(Study.gameLang) }
    var voiceEn by remember { mutableStateOf(Study.voiceEnglish) }
    var sfxOn by remember { mutableStateOf(Study.sfxOn) }
    var rate by remember { mutableStateOf(Study.pointsPerMinute) }
    var cardSsr by remember { mutableStateOf(Study.cardSsrRate) }
    var cardSr by remember { mutableStateOf(Study.cardSrRate) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var packs by remember { mutableStateOf(CardPacks.list(context)) }
    val packPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val msg = runCatching { CardPacks.install(context, uri) }.getOrElse { context.getString(R.string.card_pack_err_file) }
            packs = CardPacks.list(context)
            note = msg
        }
    }
    var wordPacks by remember { mutableStateOf(WordPacks.list(context)) }
    val wordPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val msg = runCatching { WordPacks.install(context, uri) }.getOrElse { context.getString(R.string.memory_pack_err_file) }
            wordPacks = WordPacks.list(context)
            note = msg
        }
    }
    var kids by remember { mutableStateOf(Study.kids) }
    var admin by remember { mutableStateOf(UninstallGuard.isActive(context)) }
    val adminEnabled = stringResource(R.string.study_set_admin_enabled)
    val adminDisabled = stringResource(R.string.study_set_admin_disabled)
    val adminAsk = stringResource(R.string.study_set_admin_ask)
    val adminFailed = stringResource(R.string.study_set_admin_failed)
    // The system confirmation page is another app: refresh the flag when this page is back on top.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = UninstallGuard.isActive(context)
                if (now != admin) {
                    admin = now
                    note = if (now) adminEnabled else null
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    Column(modifier.verticalScroll(rememberScrollState())) {
        BasicText(stringResource(R.string.study_set_title), style = Type.LargeTitle)
        BasicText(stringResource(R.string.study_set_hint), style = Type.Callout, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
        Column(Modifier.fillMaxWidth().smoothBackground(Color.White.copy(alpha = 0.05f), 16.dp)) {
            SetupRow(
                R.string.study_set_scope,
                stringResource(if (gateAll) R.string.study_set_scope_hint else R.string.study_set_scope_picked_hint),
                { note = it },
                first = true,
            ) {
                SmallChip(stringResource(R.string.study_set_scope_all), gateAll, first) {
                    gateAll = true; Study.chooseGateAll(true); StudyWatch.poke()
                }
                SmallChip(stringResource(R.string.study_set_scope_picked), !gateAll) {
                    gateAll = false; Study.chooseGateAll(false); StudyWatch.poke()
                }
            }
            // Read out, tick by tick: the minutes are plain memory and not Compose state.
            for (kid in kids) {
                val pts = remember(tick, rate) { Study.pointsOf(kid.id) }
                val left = remember(tick, rate) { Study.minutesLeft(kid.id) }
                val earned = remember(tick, rate) { Study.earnedToday(kid.id) }
                SetupRow(R.string.study_set_quota, stringResource(R.string.study_set_quota_hint), { note = it }) {
                    BasicText(
                        stringResource(R.string.study_set_kid_stat, kid.name, pts, left, earned, Study.DAILY_CAP),
                        style = Type.Callout.copy(color = Palette.Label),
                        maxLines = 1,
                    )
                }
            }
            // Profiles: add one (up to the row's fit), switch a profile's grade, remove one.
            Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(1.dp).background(Palette.Hairline))
            Row(
                Modifier.fillMaxWidth().height(50.dp).padding(start = 16.dp, end = 8.dp)
                    .onFocusChanged { if (it.hasFocus) note = kidsHint },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(stringResource(R.string.study_set_kids), style = Type.Body, modifier = Modifier.weight(1f), maxLines = 1)
                if (kids.size < Study.MAX_KIDS) {
                    SmallChip(stringResource(R.string.study_set_add_kid), false) {
                        if (Study.addKid() != null) {
                            kids = Study.kids; tick++; StudyWatch.poke(); note = added
                        }
                    }
                } else {
                    BasicText(stringResource(R.string.study_set_kids_max), style = Type.Caption)
                }
            }
            for (kid in kids) {
                val subj = Study.effectiveSubject(context, kid)
                val termNow = Study.effectiveTerm(context, kid, subj)
                val bankCount = remember(kid.grade, subj, termNow) { Questions.bank(context, kid.grade, subj, termNow).size }
                val subjBank = stringResource(R.string.study_set_kid_bank_note, subjectName(subj), termLabel(termNow), bankCount)
                Column(
                    Modifier.fillMaxWidth().padding(bottom = 4.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().height(42.dp).padding(start = 16.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(kid.name, style = Type.Body, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            SmallChip(Study.gradeLabel(2), kid.grade == 2) {
                                Study.setKidGrade(kid.id, 2); Study.sanitizeKid(context, kid.id)
                                kids = Study.kids; tick++; note = gradeChanged
                            }
                            SmallChip(Study.gradeLabel(6), kid.grade == 6) {
                                Study.setKidGrade(kid.id, 6); Study.sanitizeKid(context, kid.id)
                                kids = Study.kids; tick++; note = gradeChanged
                            }
                            Pressable(
                                onClick = {
                                    if (Study.removeKid(context, kid.id)) {
                                        kids = Study.kids; tick++; StudyWatch.poke(); note = removed
                                    } else note = lastKid
                                },
                                enabled = kids.size > 1,
                                focusedScale = 1.06f,
                            ) { state ->
                                Box(
                                    Modifier.size(32.dp).clip(RoundedCornerShape(50))
                                        .background(if (state.focused) Palette.Focus else Palette.Fill),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    GlyphIcon(Glyph.Trash, if (state.focused) Palette.OnFocus else Palette.TertiaryLabel, 15.dp)
                                }
                            }
                        }
                    }
                    // Question-bank subject for this child.
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 1.dp, bottom = 1.dp)
                            .onFocusChanged { if (it.hasFocus) note = subjBank },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(stringResource(R.string.study_set_kid_bank), style = Type.Caption, modifier = Modifier.width(62.dp), maxLines = 1)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            for (sub in Questions.subjects[kid.grade].orEmpty()) {
                                val avail = remember(kid.grade, sub) { Questions.has(context, kid.grade, sub) }
                                TinyChip(subjectName(sub), sub == subj, enabled = avail) {
                                    if (avail && sub != kid.subject) {
                                        Study.setKidSubject(kid.id, sub); Study.sanitizeKid(context, kid.id)
                                        kids = Study.kids; tick++
                                        note = context.getString(R.string.study_set_kid_bank_note, subjectName(sub), termLabel(Study.kids.firstOrNull { it.id == kid.id }?.term ?: ""), Questions.bank(context, kid.grade, sub).size)
                                    }
                                }
                            }
                        }
                    }
                    // Semester range for this child's subject.
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 1.dp, bottom = 1.dp)
                            .onFocusChanged { if (it.hasFocus) note = subjBank },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(stringResource(R.string.study_set_kid_term), style = Type.Caption, modifier = Modifier.width(62.dp), maxLines = 1)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            for (t in listOf("", "上", "下")) {
                                val avail = remember(kid.grade, subj, t) {
                                    if (t.isEmpty()) Questions.bank(context, kid.grade, subj).isNotEmpty() else Questions.has(context, kid.grade, subj, t)
                                }
                                TinyChip(termLabel(t), termNow == t, enabled = avail) {
                                    if (avail && kid.term != t) {
                                        Study.setKidTerm(kid.id, t); Study.sanitizeKid(context, kid.id)
                                        kids = Study.kids; tick++
                                        note = context.getString(R.string.study_set_kid_bank_note, subjectName(subj), termLabel(t), if (t.isEmpty()) Questions.bank(context, kid.grade, subj).size else Questions.bank(context, kid.grade, subj, t).size)
                                    }
                                }
                            }
                        }
                    }
                    // Arcade cabinets opened for this child (at least one stays open).
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 1.dp, bottom = 5.dp)
                            .onFocusChanged { if (it.hasFocus) note = kidsHint },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(stringResource(R.string.study_set_kid_games), style = Type.Caption, modifier = Modifier.width(62.dp), maxLines = 1)
                        // Seven cabinets: four on the first line, three on the second, so none clip.
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (line in Games.all.chunked(4)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    for (g in line) {
                                        val on = g.id in kid.games
                                        TinyChip(gameShort(g.id), on) {
                                            if (Study.toggleKidGame(kid.id, g.id)) {
                                                kids = Study.kids; tick++; note = kidsHint
                                            } else {
                                                note = context.getString(R.string.study_set_kid_games_last)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(1.dp).background(Palette.Hairline))
                }
            }
            // Exchange rate: how many points a minute of watching costs. Parent-only, like the rest.
            SetupRow(R.string.study_set_rate, stringResource(R.string.study_set_rate_hint), { note = it }) {
                for (n in Study.RATE_CHOICES) {
                    SmallChip(stringResource(R.string.study_rate_chip, n), rate == n) {
                        if (rate != n) {
                            Study.setPointsPerMinute(n)
                            rate = Study.pointsPerMinute
                            tick++
                            note = context.getString(R.string.study_set_rate_note, rate)
                        }
                    }
                }
            }
            // Card Legend gacha rates: SSR / SR percentages; R takes the rest. Parent-only.
            SetupRow(R.string.study_set_card_rate, stringResource(R.string.study_set_card_rate_hint), { note = it }) {
                for (preset in cardPresets) {
                    SmallChip(preset.third, cardSsr == preset.first && cardSr == preset.second) {
                        if (cardSsr != preset.first || cardSr != preset.second) {
                            Study.setCardRates(preset.first, preset.second)
                            cardSsr = Study.cardSsrRate
                            cardSr = Study.cardSrRate
                            note = context.getString(R.string.study_set_card_rate_note, cardSsr, cardSr, 100 - cardSsr - cardSr)
                        }
                    }
                }
            }
            // Custom card packs: upload a ZIP that adds a new gacha series to Card Legend.
            SetupRow(R.string.study_set_card_pack, stringResource(R.string.study_set_card_pack_hint), { note = it }) {
                WideButton(stringResource(R.string.study_card_pack_upload), Glyph.Play) {
                    runCatching { packPicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }
                        .onFailure { note = context.getString(R.string.card_pack_err_file) }
                }
                for (p in packs) {
                    SmallChip(p.name + " ×", false) {
                        CardPacks.delete(context, p.id)
                        packs = CardPacks.list(context)
                        note = context.getString(R.string.card_pack_deleted, p.name)
                    }
                }
            }
            // Custom Memory Flip word packs: upload a ZIP with pictures, words, sentences and audio.
            SetupRow(R.string.study_set_memory_pack, stringResource(R.string.study_set_memory_pack_hint), { note = it }) {
                WideButton(stringResource(R.string.memory_pack_upload), Glyph.Play) {
                    runCatching { wordPicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }
                        .onFailure { note = context.getString(R.string.memory_pack_err_file) }
                }
                for (p in wordPacks) {
                    SmallChip(p.name + " ×", false) {
                        WordPacks.delete(context, p.id)
                        wordPacks = WordPacks.list(context)
                        note = context.getString(R.string.memory_pack_deleted, p.name)
                    }
                }
            }
            // Arcade text language: Chinese or English, picked here by a parent.
            SetupRow(R.string.study_set_game_lang, stringResource(R.string.study_set_game_lang_hint), { note = it }) {
                SmallChip(stringResource(R.string.study_lang_zh), gameLang == "zh") {
                    if (gameLang != "zh") {
                        Study.setGameLang("zh"); gameLang = Study.gameLang; note = langChanged
                    }
                }
                SmallChip(stringResource(R.string.study_lang_en), gameLang == "en") {
                    if (gameLang != "en") {
                        Study.setGameLang("en"); gameLang = Study.gameLang; note = langChanged
                    }
                }
            }
            SetupRow(R.string.study_set_voice, stringResource(R.string.study_set_voice_hint), { note = it }) {
                SmallChip(stringResource(R.string.study_on), voiceEn) {
                    if (!voiceEn) { Study.setVoiceEnglish(true); voiceEn = Study.voiceEnglish; note = voiceNote }
                }
                SmallChip(stringResource(R.string.study_off), !voiceEn) {
                    if (voiceEn) { Study.setVoiceEnglish(false); voiceEn = Study.voiceEnglish; note = voiceNote }
                }
            }
            SetupRow(R.string.study_set_sfx, stringResource(R.string.study_set_sfx_hint), { note = it }) {
                SmallChip(stringResource(R.string.study_on), sfxOn) {
                    if (!sfxOn) { Study.setSfxOn(true); sfxOn = Study.sfxOn; note = sfxNote }
                }
                SmallChip(stringResource(R.string.study_off), !sfxOn) {
                    if (sfxOn) { Study.setSfxOn(false); sfxOn = Study.sfxOn; note = sfxNote }
                }
            }
            SetupRow(R.string.study_set_reset, stringResource(R.string.study_set_reset_hint), { note = it }) {
                WideButton(stringResource(R.string.study_set_reset), Glyph.Trash) {
                    Study.resetToday(); tick++; StudyWatch.poke(); note = cleared
                }
            }
            SetupRow(
                R.string.study_set_admin,
                stringResource(if (admin) R.string.study_set_admin_hint_on else R.string.study_set_admin_hint),
                { note = it },
            ) {
                WideButton(
                    stringResource(if (admin) R.string.study_set_admin_on else R.string.study_set_admin_off),
                    Glyph.Shield,
                ) {
                    if (admin) {
                        UninstallGuard.remove(context)
                        admin = UninstallGuard.isActive(context)
                        note = if (admin) null else adminDisabled
                    } else {
                        val started = runCatching { context.startActivity(UninstallGuard.requestIntent(context)) }.isSuccess
                        note = if (started) adminAsk else adminFailed
                    }
                }
            }
        }
        Box(Modifier.height(38.dp).padding(start = 16.dp, top = 7.dp)) {
            note?.let { BasicText(it, style = Type.Caption.copy(color = Palette.TertiaryLabel), maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        WideButton(stringResource(R.string.study_memory_free), Glyph.Play) {
            runCatching { context.startActivity(Intent(context, MemoryActivity::class.java)) }
        }
        Spacer(Modifier.height(8.dp))
        WideButton(stringResource(R.string.study_back), Glyph.ChevronLeft) { onDismiss() }
        Spacer(Modifier.height(12.dp))
    }
}

/** A setting's row: its name, then its chips (or what it shows). */
@Composable
private fun SetupRow(label: Int, hint: String?, note: (String?) -> Unit, first: Boolean = false, trailing: @Composable () -> Unit) {
    if (!first) Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(1.dp).background(Palette.Hairline))
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(start = 16.dp, end = 8.dp)
            .onFocusChanged { if (it.hasFocus) note(hint) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(stringResource(label), style = Type.Body, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { trailing() }
    }
}

@Composable
private fun SmallChip(label: String, on: Boolean, focusRequester: FocusRequester? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Pressable(onClick = onClick, focusRequester = focusRequester, enabled = enabled, focusedScale = 1.06f) { state ->
        val bg by animateColorAsState(
            when {
                state.focused -> Palette.Focus
                on -> Palette.FillStrong
                else -> Palette.Fill
            },
            tween(140, easing = Motion.EaseOut), label = "study-chip",
        )
        val fg = if (state.focused) Palette.OnFocus else Palette.Label
        Row(
            Modifier.clip(RoundedCornerShape(50)).drawBehind { drawRect(bg) }.height(36.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (on) GlyphIcon(Glyph.Check, fg, 12.dp)
            BasicText(label, style = Type.Callout.copy(color = fg), maxLines = 1)
        }
    }
}

@Composable
private fun TinyChip(label: String, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Pressable(onClick = onClick, enabled = enabled, focusedScale = 1.04f) { state ->
        val bg = when {
            !enabled -> Palette.Fill.copy(alpha = 0.35f)
            state.focused -> Palette.Focus
            on -> Palette.FillStrong
            else -> Palette.Fill
        }
        val fg = when {
            !enabled -> Palette.TertiaryLabel.copy(alpha = 0.55f)
            state.focused -> Palette.OnFocus
            else -> Palette.Label
        }
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(bg).height(30.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (on) GlyphIcon(Glyph.Check, fg, 10.dp)
            BasicText(label, style = Type.Caption.copy(color = fg), maxLines = 1)
        }
    }
}

/** Short game names for the seven open-game toggles (laid out four + three in the settings column). */
private fun gameShort(id: String): String = when (id) {
    "monopoly" -> "大富翁"
    "tower" -> "塔防"
    "match" -> "消消乐"
    "cards" -> "卡牌"
    "pet" -> "宠物"
    "pie" -> "馅饼"
    "memory" -> "记忆"
    else -> id
}

/** Subject labels match the question banks, which stay Chinese on every TV language. */
private fun subjectName(key: String): String = when (key) {
    "chinese" -> "语文"
    "math" -> "数学"
    "english" -> "英语"
    "morality" -> "道法"
    "science" -> "科学"
    else -> key
}

private fun termLabel(term: String): String = when (term) {
    "" -> "全部"
    "上" -> "上册"
    "下" -> "下册"
    else -> term
}

@Composable
private fun WideButton(label: String, glyph: Glyph, onClick: () -> Unit) {
    Pressable(onClick = onClick, focusedScale = 1.04f) { state ->
        val bg by animateColorAsState(if (state.focused) Palette.Focus else Palette.FillStrong, tween(140, easing = Motion.EaseOut), label = "study-button")
        val fg = if (state.focused) Palette.OnFocus else Palette.Label
        Row(
            Modifier.smoothBackground({ bg }, 14.dp).height(48.dp).padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlyphIcon(glyph, fg, 18.dp)
            BasicText(label, style = Type.Headline.copy(color = fg), maxLines = 1)
        }
    }
}

/** The apps a tick gates; they matter when the scope is "Only picked". */
@Composable
private fun AppList(candidates: List<AppEntry>, modifier: Modifier) {
    var listed by remember { mutableStateOf(Study.listed) }
    var gateAll by remember { mutableStateOf(Study.gateAll) }
    Column(modifier) {
        BasicText(stringResource(R.string.study_set_apps, listed.size), style = Type.Headline)
        BasicText(
            stringResource(R.string.study_set_apps_hint),
            style = Type.Caption.copy(color = if (gateAll) Palette.Orange else Palette.SecondaryLabel),
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
        )
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            candidates.forEach { app ->
                val picked = app.packageName in listed
                Pressable(onClick = {
                    Study.toggleListed(app.packageName); listed = Study.listed; StudyWatch.poke()
                }, focusedScale = 1.02f) { state ->
                    val bg by animateColorAsState(
                        when {
                            state.focused -> Palette.Focus
                            picked -> Palette.FillStrong
                            else -> Palette.Fill
                        },
                        tween(140, easing = Motion.EaseOut), label = "study-app-row",
                    )
                    val fg = if (state.focused) Palette.OnFocus else Palette.Label
                    Row(
                        Modifier.fillMaxWidth().smoothBackground({ bg }, 12.dp).height(42.dp).padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(app.label, style = Type.Callout.copy(color = fg), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (picked) {
                            Box(Modifier.size(20.dp).clip(CircleShape).background(if (state.focused) Palette.OnFocus else Palette.Green), contentAlignment = Alignment.Center) {
                                GlyphIcon(Glyph.Check, if (state.focused) Palette.Focus else Color.White, 12.dp)
                            }
                        } else {
                            BasicText(
                                stringResource(R.string.study_set_not_picked),
                                style = Type.Caption.copy(color = if (state.focused) Palette.OnFocus else Palette.TertiaryLabel),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}