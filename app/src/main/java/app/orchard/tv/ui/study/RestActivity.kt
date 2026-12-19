package app.orchard.tv.ui.study

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.orchard.tv.R
import app.orchard.tv.study.Study
import app.orchard.tv.ui.theme.Palette
import app.orchard.tv.ui.theme.Type
import app.orchard.tv.ui.theme.canvasDensity
import kotlinx.coroutines.delay

/**
 * The forced break after twenty minutes in a row (fork addition): a countdown on its own task
 * that the back key cannot leave. It closes by itself when the countdown ends; [StudyWatch]
 * brings it back to the front while the break runs, so pressing Home only pauses the look at it.
 */
class RestActivity : ComponentActivity() {
    companion object {
        fun intent(context: Context): Intent = Intent(context, RestActivity::class.java)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
    }

    private val handler = Handler(Looper.getMainLooper())
    private val reassert = Runnable {
        if (!isFinishing && Study.restRemainingMs() > 0) {
            runCatching { startActivity(intent(this)) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Study.init(this)
        // A rest that already ran out (or was cleared) must not flash up even for a frame.
        if (Study.restRemainingMs() <= 0) {
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Swallowed on purpose: the break ends when its countdown does.
            }
        })
        setContent {
            val metrics = resources.displayMetrics
            val canvas = Density(canvasDensity(metrics), LocalDensity.current.fontScale)
            androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides canvas) {
                RestScreen()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (Study.restRemainingMs() <= 0) finish()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(reassert)
        // Home or another app was chosen: come back once the break is still running.
        if (!isFinishing && Study.restRemainingMs() > 0) handler.postDelayed(reassert, 700L)
    }

    override fun onDestroy() {
        handler.removeCallbacks(reassert)
        super.onDestroy()
    }
}

@Composable
private fun RestScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var left by remember { mutableStateOf(Study.restRemainingMs().coerceAtLeast(0L)) }
    LaunchedEffect(Unit) {
        while (true) {
            val ms = Study.restRemainingMs()
            left = ms.coerceAtLeast(0L)
            if (ms <= 0L) {
                (context as? Activity)?.finish()
                break
            }
            delay(200L)
        }
    }
    val secs = ((left + 999L) / 1000L).coerceAtLeast(0L)
    val clock = "%02d:%02d".format(java.util.Locale.US, secs / 60L, secs % 60L)
    val total = (Study.REST_MS / 1000L).coerceAtLeast(1L)
    val progress = (1f - (secs.toFloat() / total)).coerceIn(0f, 1f)

    Column(
        Modifier.fillMaxSize().background(Palette.Background).padding(horizontal = 40.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BasicText(
            stringResource(R.string.study_rest_title),
            style = Type.LargeTitle.copy(color = Palette.Orange, textAlign = TextAlign.Center),
        )
        Spacer(Modifier.height(10.dp))
        BasicText(
            stringResource(R.string.study_rest_hint),
            modifier = Modifier.width(440.dp),
            style = Type.Callout.copy(textAlign = TextAlign.Center),
        )
        Spacer(Modifier.height(26.dp))
        Box(
            Modifier.width(360.dp)
                .background(Palette.Glass, RoundedCornerShape(24.dp))
                .padding(vertical = 22.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(clock, style = Type.Clock.copy(fontSize = 84.sp))
        }
        Spacer(Modifier.height(22.dp))
        // A quiet bar that fills as the break passes, so the wait is visible on a wall screen.
        Box(Modifier.width(360.dp).height(8.dp).background(Palette.FillStrong, RoundedCornerShape(50))) {
            Box(
                Modifier.width((360f * progress).dp).height(8.dp)
                    .background(Palette.Orange, RoundedCornerShape(50)),
            )
        }
    }
}