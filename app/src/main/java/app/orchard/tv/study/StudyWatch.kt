package app.orchard.tv.study

import android.app.Activity
import android.app.Application
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.getSystemService
import app.orchard.tv.MainActivity
import app.orchard.tv.dream.AerialDream
import app.orchard.tv.guard.HomeGuardService
import app.orchard.tv.guard.UsageFront
import app.orchard.tv.system.DiagLog
import app.orchard.tv.system.SystemProbe
import app.orchard.tv.ui.study.RestActivity
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Spends the minutes earned in the study gate while a gated app is on screen (fork addition).
 *
 * The pool only shrinks here: every whole minute spent in a gated app takes a minute off the pool,
 * and once the pool is empty Aerial is brought back over the app. With usage stats granted (the
 * same GET_USAGE_STATS permission Kids mode asks for) the app in front is looked up every few
 * seconds; without it, any time the screen is on with neither Aerial nor the screensaver showing
 * is taken as watching, so the gate still works on a box where the permission was not given.
 *
 * Runs in Aerial's process on the main thread, started by Home ([StudyWatch.start]); usage stats
 * are queried on a worker, like [app.orchard.tv.guard.KidsWatch] does for the Kids mode.
 */
object StudyWatch {
    private const val TICK_MS = 5_000L

    /** A gap longer than two ticks is the process having been held up (standby), not watching. */
    private const val MAX_STEP_MS = 2 * TICK_MS

    private val handler = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var callbacksOn = false
    private var resumed = 0

    /** Milliseconds since the last tick that were spent watching, carried over tick by tick. */
    private var carryMs = 0L
    private var lastTickAt = 0L

    /** When the part of a minute was last written to the preferences file. */
    private var carrySavedAt = 0L

    /** The last tick on which watching was charged, for the "long enough away resets" rule. */
    private var lastChargedAt = 0L
    private var chargedThisTick = false
    private var broughtRestAt = Long.MIN_VALUE / 2

    /** What the previous usage query said was in front; charges wait one tick for a fresh look. */
    private var frontPkg: String? = null
    private var broughtBackAt = Long.MIN_VALUE / 2

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "StudyWatchUsage").apply { isDaemon = true }
    }
    private val inFlight = AtomicBoolean(false)

    private val loop = Runnable { tick() }

    /** Called by Home when it starts; safe to call again after a settings change (see [poke]). */
    fun start(context: Context) {
        val ctx = context.applicationContext
        Study.init(ctx)
        // Started again by the watchdog every minute and by Home on resume: keep the running loop
        // and its tick interval, only a fresh counter starts one.
        if (app != null) return
        app = ctx
        carryMs = Study.carryMs()
        if (ctx is Application) registerActivities(ctx)
        poke()
    }

    /** Look again at once: minutes were earned, the gate's rules changed, or Home came back. */
    fun poke() {
        if (app == null) return
        lastTickAt = 0L
        handler.removeCallbacks(loop)
        handler.post(loop)
    }

    /**
     * Aerial's own screens do not count as watching: time in Home, the gate itself, the settings
     * (a parent editing them) or any other of its activities is never charged.
     */
    private fun registerActivities(application: Application) {
        if (callbacksOn) return
        callbacksOn = true
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                resumed++
            }

            override fun onActivityPaused(activity: Activity) {
                resumed = (resumed - 1).coerceAtLeast(0)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    private fun tick() {
        val ctx = app ?: return
        handler.removeCallbacks(loop)
        val at = SystemClock.elapsedRealtime()
        val since = if (lastTickAt == 0L) 0L else (at - lastTickAt).coerceIn(0L, MAX_STEP_MS)
        lastTickAt = at

        // The forced break comes first: while it lasts nothing is charged and the rest screen is
        // held in front, wherever the child tries to go.
        if (Study.restRemainingMs() > 0) {
            frontPkg = null
            bringRest(ctx)
            handler.postDelayed(loop, 1_000L)
            return
        }

        chargedThisTick = false
        val interactive = ctx.getSystemService<PowerManager>()?.isInteractive != false
        val watching = interactive && resumed == 0 && !AerialDream.showing
        if (!watching) {
            // Home, the gate, the settings, the screensaver or a dark screen: nothing to charge.
            frontPkg = null
        } else if (since > 0) {
            if (usageOk(ctx)) {
                frontPkg?.let { charge(ctx, it, since) }
                askFront(ctx)
            } else {
                // No usage stats to read: a screen that is on and not ours is taken as watching.
                chargeMs(ctx, since)
            }
        }
        if (!chargedThisTick) Study.breakFor(at - lastChargedAt)
        handler.postDelayed(loop, if (watching) TICK_MS else TICK_MS * 2)
    }

    private fun usageOk(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1 && HomeGuardService.usageStatsAllowed(ctx)

    /** Charges [sinceMs] to [pkg] when it is an app the gate covers. */
    private fun charge(ctx: Context, pkg: String, sinceMs: Long) {
        if (pkg == ctx.packageName) return
        if (!Study.isGated(ctx, pkg)) return
        if (SystemProbe.isSettingsApp(ctx, pkg)) return
        chargeMs(ctx, sinceMs)
    }

    /** Adds up watching time and takes a whole minute off the pool whenever one is completed. */
    private fun chargeMs(ctx: Context, ms: Long) {
        if (Study.minutesLeft() <= 0) {
            carryMs = 0L
            bringBack(ctx)
            return
        }
        val at = SystemClock.elapsedRealtime()
        chargedThisTick = true
        lastChargedAt = at
        carryMs += ms
        // Twenty minutes in a row without a break: the rest screen takes over until its countdown ends.
        if (Study.noteWatching(ms)) {
            frontPkg = null
            DiagLog.i("study: 20 minutes watched, forcing a break")
            bringRest(ctx)
            return
        }
        while (carryMs >= 60_000L && Study.minutesLeft() > 0) {
            carryMs -= 60_000L
            val spent = Study.spendAny(1)
            DiagLog.i("study: minute spent, ${Study.minutesLeft()} left")
            if (spent == 0) break
        }
        // The part of a minute is kept in the preferences file so a kill does not lose it.
        if (carryMs == 0L || at - carrySavedAt >= 15_000L) {
            carrySavedAt = at
            Study.setCarry(carryMs)
        }
        if (Study.minutesLeft() <= 0) {
            carryMs = 0L
            Study.setCarry(0L)
            DiagLog.i("study: minutes are gone, bringing Aerial back")
            bringBack(ctx)
        }
    }

    /** Brings the rest screen to the front; called every tick while the break runs. */
    private fun bringRest(ctx: Context) {
        val now = SystemClock.uptimeMillis()
        if (now - broughtRestAt < 1_500L) return
        broughtRestAt = now
        runCatching { ctx.startActivity(RestActivity.intent(ctx)) }
            .onFailure { DiagLog.i("study: could not bring the rest screen up: $it") }
    }

    private fun bringBack(ctx: Context) {
        val now = SystemClock.uptimeMillis()
        if (now - broughtBackAt < 5_000L) return
        broughtBackAt = now
        runCatching { ctx.startActivity(MainActivity.bringBackIntent(ctx)) }
            .onFailure { DiagLog.i("study: could not bring Aerial back: $it") }
    }

    /** Reads what is in front on the worker; the answer is used from the next tick on. */
    private fun askFront(ctx: Context) {
        if (!inFlight.compareAndSet(false, true)) return
        worker.execute {
            val pkg = try {
                frontByUsage(ctx)
            } finally {
                inFlight.set(false)
            }
            handler.post { if (app != null) frontPkg = pkg }
        }
    }

    /** The package that last moved to the front within the last minute, or null. */
    private fun frontByUsage(ctx: Context): String? = runCatching {
        val now = System.currentTimeMillis()
        val usm = ctx.getSystemService<UsageStatsManager>() ?: return null
        val events = UsageFront.queryEvents(usm, now - 60_000L, now) ?: return null
        val maxAt = now + UsageFront.FUTURE_SLACK_MS
        val e = UsageEvents.Event()
        var last: String? = null
        var lastAt = Long.MIN_VALUE
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            @Suppress("DEPRECATION")
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND && e.timeStamp <= maxAt && e.timeStamp >= lastAt) {
                last = e.packageName
                lastAt = e.timeStamp
            }
        }
        last
    }.getOrNull()

    /** What the diagnostics page shows. */
    fun diagnosticState(): String =
        "resumed=$resumed carry=${carryMs / 1000}s front=${frontPkg ?: "-"} usage=${app?.let { usageOk(it) } ?: false} " +
            "session=${Study.sessionMs() / 1000}s rest=${Study.restRemainingMs() / 1000}s"
}