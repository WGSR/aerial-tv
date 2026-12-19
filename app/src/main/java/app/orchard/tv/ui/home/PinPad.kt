package app.orchard.tv.ui.home

import android.view.KeyEvent as NativeKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.orchard.tv.R
import app.orchard.tv.settings.AerialSettings
import app.orchard.tv.ui.components.Pressable
import app.orchard.tv.ui.components.consumeTaps
import app.orchard.tv.ui.components.dismissOnTap
import app.orchard.tv.ui.components.liquidGlass
import app.orchard.tv.ui.components.smoothBackground
import app.orchard.tv.ui.theme.Glyph
import app.orchard.tv.ui.theme.GlyphIcon
import app.orchard.tv.ui.theme.Motion
import app.orchard.tv.ui.theme.Palette
import app.orchard.tv.ui.theme.Type

/** [Verify] checks the PIN without unlocking the rest for a while (Kids mode: leaving it, more time). */
enum class PinMode { Unlock, Verify, Create }

private const val PIN_LENGTH = 6
private const val RECOVERY_LENGTH = 8

/**
 * The parental PIN (issue #10): six digits, from the remote's number keys or the keypad on screen
 * (most remotes here have no number keys), or six arrow keys (AerialSettings.pinArrows). Fork
 * addition: every new PIN comes with an 8-digit recovery code shown once, which resets a forgotten PIN.
 * [PinMode.Create] asks which kind, then asks twice and stores it.
 */
@Composable
fun PinPad(visible: Boolean, mode: PinMode?, onDone: () -> Unit, onCancel: () -> Unit) {
    BackHandler(enabled = visible, onBack = onCancel)
    // The mode is gone once the overlay changes; keep the last one while the panel fades out.
    var shown by remember { mutableStateOf(mode) }
    if (mode != null) shown = mode
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200, easing = Motion.EaseOut)) + scaleIn(tween(300, easing = Motion.Drawer), initialScale = 0.94f),
        exit = fadeOut(tween(150, easing = Motion.EaseOut)) + scaleOut(tween(150, easing = Motion.EaseOut), targetScale = 0.97f),
        modifier = Modifier.fillMaxSize(),
    ) {
        // Each opening starts empty: the panel leaves composition while hidden.
        shown?.let { PinPanel(it, onDone, onCancel) }
    }
}

@Composable
private fun PinPanel(mode: PinMode, onDone: () -> Unit, onCancel: () -> Unit) {
    var entered by remember { mutableStateOf("") }
    var first by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    var info by remember { mutableStateOf<Int?>(null) }
    // Null while a new PIN's kind is still to be chosen.
    var arrows by remember { mutableStateOf(if (mode != PinMode.Create) AerialSettings.pinArrows else null) }
    // Fork addition: recovery code entry, and the "PIN was reset" step that falls through to Create.
    var recovering by remember { mutableStateOf(false) }
    var recovered by remember { mutableStateOf(false) }
    var showingCode by remember { mutableStateOf(false) }
    val effectiveMode = if (recovered) PinMode.Create else mode
    val arrowInput = arrows == true && !recovering
    val digitsOnly = arrows == false || recovering
    val length = if (recovering) RECOVERY_LENGTH else PIN_LENGTH
    val one = remember { FocusRequester() }
    val choice = remember { FocusRequester() }
    val pad = remember { FocusRequester() }
    val forgot = remember { FocusRequester() }
    val codeOk = remember { FocusRequester() }
    LaunchedEffect(arrows, recovering, recovered, showingCode) {
        withFrameNanos { }
        runCatching {
            when {
                showingCode -> codeOk.requestFocus()
                arrows == null -> choice.requestFocus()
                recovering -> one.requestFocus()
                arrows == true -> pad.requestFocus()
                else -> one.requestFocus()
            }
        }
    }

    fun complete(pin: String) {
        if (recovering) {
            if (AerialSettings.recoverWith(pin)) {
                recovered = true
                recovering = false
                arrows = null
                first = null
                error = null
                info = R.string.pin_recovery_reset
            } else {
                error = R.string.pin_recovery_wrong
            }
            entered = ""
            return
        }
        when (effectiveMode) {
            PinMode.Unlock -> if (AerialSettings.unlock(pin)) onDone() else error = R.string.pin_wrong
            PinMode.Verify -> if (AerialSettings.pinMatches(pin)) onDone() else error = R.string.pin_wrong
            PinMode.Create -> when (val earlier = first) {
                null -> { first = pin; error = null; info = null }
                pin -> {
                    AerialSettings.choosePin(pin, arrows = arrows == true)
                    showingCode = true
                }
                else -> { first = null; error = R.string.pin_mismatch }
            }
        }
        entered = ""
    }

    fun type(digit: Char) {
        if (entered.length >= length) return
        entered += digit
        if (entered.length == length) complete(entered)
    }

    fun erase() { entered = entered.dropLast(1) }

    val title = when {
        showingCode -> R.string.pin_recovery_title
        recovering -> R.string.pin_recovery_enter
        effectiveMode != PinMode.Create -> R.string.pin_enter
        first == null -> R.string.pin_create
        else -> R.string.pin_confirm
    }
    val hint = when {
        showingCode -> R.string.pin_recovery_hint
        info != null -> info!!
        error != null -> error!!
        recovering -> R.string.pin_recovery_enter_hint
        arrows == null -> R.string.pin_kind_hint
        arrowInput -> if (effectiveMode == PinMode.Create) R.string.pin_arrows_create_hint else R.string.pin_arrows_hint
        effectiveMode == PinMode.Create -> R.string.pin_create_hint
        else -> R.string.pin_enter_hint
    }

    Box(
        Modifier
            .fillMaxSize()
            .dismissOnTap(onCancel)
            .background(Color.Black.copy(alpha = 0.45f))
            .onPreviewKeyEvent { e ->
                val code = e.nativeKeyEvent.keyCode
                if (arrowInput) {
                    val enterKey = code == NativeKeyEvent.KEYCODE_DPAD_CENTER || code == NativeKeyEvent.KEYCODE_ENTER
                    // Long press OK on an arrow PIN opens recovery code entry, the only way in when the
                    // arrow sequence was forgotten and the remote has no other focus path out.
                    if (enterKey && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount >= 3 && AerialSettings.hasRecovery) {
                        recovering = true; entered = ""; error = null; info = null
                        return@onPreviewKeyEvent true
                    }
                    // Every arrow is an entry, never a move; OK does nothing. Ups go too, so no
                    // control below sees a key it did not see go down.
                    val symbol = ARROWS[code]
                    if (symbol == null && !enterKey) return@onPreviewKeyEvent false
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 && symbol != null) type(symbol)
                    return@onPreviewKeyEvent true
                }
                if (e.type != KeyEventType.KeyDown || !digitsOnly) return@onPreviewKeyEvent false
                when (code) {
                    in NativeKeyEvent.KEYCODE_0..NativeKeyEvent.KEYCODE_9 -> { type('0' + (code - NativeKeyEvent.KEYCODE_0)); true }
                    NativeKeyEvent.KEYCODE_DEL -> { erase(); true }
                    else -> false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .consumeTaps()
                // The arrows stay among the keys: what lies under the panel can be focused too, and
                // was nearer than 8 for 5, 7 and 9, so focus went out of sight and a second press
                // was needed (Hisense E7Q, Android 14, leaving Kids mode, issue #1766).
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup()
                .liquidGlass(28.dp)
                .padding(horizontal = 36.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicText(stringResource(title), style = Type.Title)
            Spacer(Modifier.height(6.dp))
            BasicText(
                stringResource(hint),
                style = Type.Caption.copy(
                    color = if (error != null) Palette.Red else Palette.SecondaryLabel,
                    textAlign = TextAlign.Center,
                ),
                modifier = Modifier.widthIn(max = 360.dp),
            )
            if (showingCode) {
                val code = AerialSettings.recoveryCode.orEmpty()
                Spacer(Modifier.height(18.dp))
                BasicText(
                    if (code.length == RECOVERY_LENGTH) code.take(4) + " " + code.drop(4) else code,
                    style = Type.LargeTitle.copy(color = Palette.Label),
                )
                Spacer(Modifier.height(18.dp))
                PinButton(stringResource(R.string.pin_recovery_ok), codeOk) {
                    showingCode = false
                    onDone()
                }
                return@Column
            }
            if (arrows == null) {
                Spacer(Modifier.height(22.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PinKey(onClick = { arrows = false }, focusRequester = choice, width = 150.dp) { fg ->
                        BasicText(stringResource(R.string.pin_kind_digits), style = Type.Headline.copy(color = fg))
                    }
                    PinKey(onClick = { arrows = true }, width = 150.dp) { fg ->
                        BasicText(stringResource(R.string.pin_kind_arrows), style = Type.Headline.copy(color = fg))
                    }
                }
                return@Column
            }
            Spacer(Modifier.height(14.dp))
            // Focus sits on the dots while arrows are typed, so the keys reach the panel.
            Row(
                horizontalArrangement = Arrangement.spacedBy(if (recovering) 10.dp else 16.dp),
                modifier = if (arrowInput) Modifier.focusRequester(pad).focusable() else Modifier,
            ) {
                repeat(length) { i ->
                    Box(
                        Modifier.size(14.dp).clip(CircleShape)
                            .background(if (i < entered.length) Palette.Label else Color.Transparent)
                            .border(1.5.dp, Palette.Label, CircleShape),
                    )
                }
            }
            if (arrowInput) return@Column
            Spacer(Modifier.height(16.dp))
            val keys = listOf("123", "456", "789", " 0<")
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                keys.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { key ->
                            when (key) {
                                ' ' -> Spacer(Modifier.size(64.dp, 48.dp))
                                '<' -> PinKey(onClick = ::erase, label = stringResource(R.string.a11y_delete)) { fg -> GlyphIcon(Glyph.ChevronLeft, fg, 18.dp) }
                                else -> PinKey(onClick = { type(key) }, focusRequester = if (key == '1') one else null) { fg ->
                                    BasicText(key.toString(), style = Type.Title.copy(color = fg))
                                }
                            }
                        }
                    }
                }
            }
            if (effectiveMode != PinMode.Create && AerialSettings.hasRecovery) {
                Spacer(Modifier.height(10.dp))
                PinButton(stringResource(R.string.pin_recovery_link), forgot) {
                    recovering = true; entered = ""; error = null; info = null
                }
            }
        }
    }
}

@Composable
private fun PinButton(label: String, requester: FocusRequester? = null, onClick: () -> Unit) {
    Pressable(onClick = onClick, focusRequester = requester, focusedScale = 1.05f) { state ->
        val bg by animateColorAsState(if (state.focused) Palette.Focus else Palette.Fill, tween(140, easing = Motion.EaseOut), label = "pin-button")
        Box(
            Modifier.widthIn(max = 280.dp).height(46.dp).smoothBackground({ bg }, 12.dp).padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(label, style = Type.Callout.copy(color = if (state.focused) Palette.OnFocus else Palette.Label), maxLines = 1)
        }
    }
}

/** How an arrow key is kept in an arrow PIN. */
private val ARROWS = mapOf(
    NativeKeyEvent.KEYCODE_DPAD_UP to 'U',
    NativeKeyEvent.KEYCODE_DPAD_DOWN to 'D',
    NativeKeyEvent.KEYCODE_DPAD_LEFT to 'L',
    NativeKeyEvent.KEYCODE_DPAD_RIGHT to 'R',
)

@Composable
private fun PinKey(onClick: () -> Unit, focusRequester: FocusRequester? = null, width: Dp = 64.dp, label: String? = null, content: @Composable (Color) -> Unit) {
    Pressable(onClick = onClick, focusRequester = focusRequester, focusedScale = 1.08f, label = label) { state ->
        val bg by animateColorAsState(if (state.focused) Palette.Focus else Palette.Fill, tween(140, easing = Motion.EaseOut), label = "pin-key")
        Box(Modifier.size(width, 48.dp).smoothBackground({ bg }, 12.dp), contentAlignment = Alignment.Center) {
            content(if (state.focused) Palette.OnFocus else Palette.Label)
        }
    }
}
