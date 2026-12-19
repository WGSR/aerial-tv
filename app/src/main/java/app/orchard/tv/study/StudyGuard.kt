package app.orchard.tv.study

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import app.orchard.tv.MainActivity
import app.orchard.tv.R
import app.orchard.tv.guard.HomeGuardService
import app.orchard.tv.system.DiagLog

/**
 * Keeps [StudyWatch] running (fork addition).
 *
 * Aerial's own guard (Home Guard) is an accessibility service: while it is bound the process is
 * held by the system and the counter lives on with it. When it is not bound (the permission was
 * never given, or the system is rebinding it), [StudyGuardService] holds the process instead: a
 * foreground service with a quiet ongoing notification and START_STICKY. A repeating alarm wakes
 * [StudyKeeperReceiver] every minute, which puts back whichever of the two is missing, so a kill
 * by memory pressure or a task wipe costs seconds, not the rest of the evening.
 */
object StudyKeeper {
    internal const val ACTION_KEEP = "app.orchard.tv.study.KEEP"
    private const val PERIOD_MS = 60_000L
    private const val JOB_ID = 0x5732

    /** System broadcasts that mean "the box just woke up or changed hands": put the counter back. */
    internal val WAKE_ACTIONS = setOf(
        Intent.ACTION_SCREEN_ON,
        Intent.ACTION_USER_PRESENT,
        Intent.ACTION_MY_PACKAGE_REPLACED,
    )

    /** Called by Home: arm the watchdog and make sure the counter is held by one of the two. */
    fun start(context: Context) {
        arm(context)
        scheduleJob(context)
        kick(context)
    }

    /**
     * A second watchdog next to the minute alarm: a persisted system job every fifteen minutes.
     * The system re-schedules it after a reboot even on boxes that drop third-party boot
     * broadcasts, and on firmwares that throttle alarms it is the path that still runs.
     */
    fun scheduleJob(context: Context) {
        runCatching {
            val js = context.applicationContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            if (js.allPendingJobs.any { it.id == JOB_ID }) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context.applicationContext, StudyJobService::class.java))
                .setPeriodic(15 * 60_000L)
                .setPersisted(true)
                .build()
            js.schedule(job)
        }.onFailure { DiagLog.i("study: could not schedule the watchdog job: $it") }
    }

    /** Makes sure the counter is alive: under Home Guard if bound, else in the foreground service. */
    fun kick(context: Context) {
        val ctx = context.applicationContext
        Study.init(ctx)
        if (HomeGuardService.isRunning) StudyWatch.start(ctx) else StudyGuardService.start(ctx)
    }

    fun arm(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching {
            am.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + PERIOD_MS,
                PERIOD_MS,
                pending(context, 0),
            )
        }
    }

    /** A quick one-shot, for a service that is being torn down or lost its task. */
    fun armSoon(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching {
            am.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 2_000L, pending(context, 1))
        }
    }

    private fun pending(context: Context, requestCode: Int): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        return PendingIntent.getBroadcast(
            context, requestCode,
            Intent(context, StudyKeeperReceiver::class.java).setAction(ACTION_KEEP),
            flags,
        )
    }
}

/**
 * The watchdog's minute, and the system broadcasts that come from outside the app (screen on,
 * user present, this package updated): put back the counter and keep both watchdogs going.
 */
class StudyKeeperReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != StudyKeeper.ACTION_KEEP && action !in StudyKeeper.WAKE_ACTIONS) return
        StudyKeeper.kick(context)
        StudyKeeper.arm(context)
        StudyKeeper.scheduleJob(context)
    }
}

/** The second watchdog: a persisted periodic job that brings back whichever holder is missing. */
class StudyJobService : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        runCatching { StudyKeeper.kick(this) }
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = true
}

/**
 * Holds the process while Home Guard is not bound. Started by [StudyKeeper.kick]; returns
 * START_STICKY so the system starts it again after a kill, and re-arms the watchdog when it goes.
 */
class StudyGuardService : Service() {
    override fun onCreate() {
        super.onCreate()
        alive = true
        ensureChannel()
        runCatching { startForeground(NOTIF_ID, notification()) }
            .onFailure { DiagLog.i("study: foreground notification failed: $it") }
        StudyWatch.start(this)
        StudyKeeper.arm(this)
        DiagLog.i("study: guard service on")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Every start (not only the first) re-asserts the foreground notification, so a service
        // the system kept around without its foreground state cannot be demoted to a background one.
        runCatching { startForeground(NOTIF_ID, notification()) }
        StudyWatch.start(this)
        return START_STICKY
    }

    /** Swiping Aerial from Recents must not take the counter down with it. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        StudyKeeper.armSoon(this)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        alive = false
        DiagLog.i("study: guard service destroyed, asking to be started again")
        StudyKeeper.armSoon(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        val channel = NotificationChannel(CHANNEL, getString(R.string.study_guard_channel), NotificationManager.IMPORTANCE_LOW)
        channel.setShowBadge(false)
        channel.enableVibration(false)
        channel.setSound(null, null)
        nm.createNotificationChannel(channel)
    }

    private fun notification(): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            flags,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL)
        else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.study_guard_title))
            .setContentText(getString(R.string.study_guard_text))
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setShowWhen(false)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val CHANNEL = "study_guard"
        private const val NOTIF_ID = 0x5731

        @Volatile
        var alive: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context.applicationContext, StudyGuardService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.applicationContext.startForegroundService(intent)
                else context.applicationContext.startService(intent)
            }.onFailure { DiagLog.i("study: could not start guard service: $it") }
        }
    }
}