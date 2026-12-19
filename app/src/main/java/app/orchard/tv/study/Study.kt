package app.orchard.tv.study

import android.content.Context
import android.content.Intent
import java.time.LocalDate
import app.orchard.tv.system.SystemProbe
import app.orchard.tv.ui.study.StudyActivity

/**
 * The study gate (fork addition): the chosen apps open only while there are minutes left, and the
 * minutes come from answering questions. Everything lives in its own preferences file, so the
 * owner's own settings and the Kids mode's rules are left as they are.
 */
object Study {
    private const val PREFS = "study"
    private var started = false
    private lateinit var app: Context

    /** One child: minutes, right answers and questions stay apart from the other child's. */
    data class Kid(val id: String, val name: String, val grade: Int)

    val kids = listOf(Kid("g2", "二年级", 2), Kid("g6", "六年级", 6))

    /** Questions in a round. */
    const val ROUND = 10

    /** What the round pays: a minute a right answer, and a bonus for a good streak. */
    const val MINUTES_PER_RIGHT = 1
    const val STREAK_EVERY = 5
    const val STREAK_BONUS = 3

    /** A day cannot be earned past this, whatever the streak. */
    const val DAILY_CAP = 60

    private val left = HashMap<String, Int>()
    private val earned = HashMap<String, Int>()
    private var day = ""

    /** Whether every app is gated, or only [listed] ones. */
    var gateAll = true
        private set
    var listed = emptySet<String>()
        private set

    fun init(context: Context) {
        if (started) return
        started = true
        app = context.applicationContext
        val p = prefs()
        gateAll = p.getBoolean("gate_all", true)
        listed = p.getString("listed", null)?.split('\n')?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
        day = p.getString("day", null) ?: ""
        for (kid in kids) {
            left[kid.id] = p.getInt("left_${kid.id}", 0)
            earned[kid.id] = p.getInt("earned_${kid.id}", 0)
        }
        rollDay()
    }

    private fun prefs() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun save() {
        prefs().edit()
            .putBoolean("gate_all", gateAll)
            .putString("listed", listed.joinToString("\n"))
            .putString("day", day)
            .apply {
                for (kid in kids) {
                    putInt("left_${kid.id}", left[kid.id] ?: 0)
                    putInt("earned_${kid.id}", earned[kid.id] ?: 0)
                }
            }
            .apply()
    }

    /** Minutes are for the day they were earned: a new day starts at zero, as the Kids mode's do. */
    private fun rollDay() {
        val today = LocalDate.now().toString()
        if (day == today) return
        day = today
        for (kid in kids) {
            left[kid.id] = 0
            earned[kid.id] = 0
        }
        save()
    }

    fun minutesLeft(kid: String): Int {
        rollDay()
        return left[kid] ?: 0
    }

    fun minutesLeft(): Int {
        rollDay()
        return kids.sumOf { left[it.id] ?: 0 }
    }

    fun earnedToday(kid: String): Int {
        rollDay()
        return earned[kid] ?: 0
    }

    /** Adds what a round won; the day's cap still holds. Returns the minutes actually added. */
    fun grant(kid: String, minutes: Int): Int {
        rollDay()
        if (minutes <= 0) return 0
        val room = (DAILY_CAP - (earned[kid] ?: 0)).coerceAtLeast(0)
        val added = minutes.coerceAtMost(room)
        if (added <= 0) return 0
        earned[kid] = (earned[kid] ?: 0) + added
        left[kid] = (left[kid] ?: 0) + added
        save()
        return added
    }

    /** Spends a minute of watching; Home Guard's tick in the Kids mode does not know about this. */
    fun spend(kid: String, minutes: Int) {
        if (minutes <= 0) return
        left[kid] = ((left[kid] ?: 0) - minutes).coerceAtLeast(0)
        save()
    }

    /**
     * Spends watching minutes from whichever child has minutes left (the one with more first).
     * The pool is shared at the gate, so watching takes from it the same way. Returns the minutes
     * actually spent.
     */
    fun spendAny(minutes: Int): Int {
        rollDay()
        if (minutes <= 0) return 0
        var room = minutes
        for (kid in kids.sortedByDescending { left[it.id] ?: 0 }) {
            if (room <= 0) break
            val have = left[kid.id] ?: 0
            val take = minOf(have, room)
            if (take > 0) {
                left[kid.id] = have - take
                room -= take
            }
        }
        val spent = minutes - room
        if (spent > 0) save()
        return spent
    }

    /** Whether [pkg] is covered by the gate at all (before asking whether minutes are left). */
    fun isGated(context: Context, pkg: String): Boolean {
        init(context)
        if (pkg == context.packageName) return false
        return gated(pkg)
    }

    /** A parent's choice: gate every app, or only the ones ticked in the study settings. */
    fun chooseGateAll(on: Boolean) {
        if (!::app.isInitialized) return
        gateAll = on
        save()
    }

    /** Ticks or unticks [pkg] in the list used when the gate is not set to every app. */
    fun toggleListed(pkg: String) {
        if (!::app.isInitialized) return
        listed = if (pkg in listed) listed - pkg else listed + pkg
        save()
    }

    /** A parent's reset: today's minutes, earned and left alike, start from zero again. */
    fun resetToday() {
        if (!::app.isInitialized) return
        rollDay()
        for (kid in kids) {
            left[kid.id] = 0
            earned[kid.id] = 0
        }
        save()
    }

    private fun gated(pkg: String): Boolean = if (gateAll) true else pkg in listed

    /**
     * Whether opening [pkg] has to wait for questions. The TV's own settings and Aerial itself are
     * never gated (a parent must be able to get in), and neither is anything when no bank could be
     * read: questions that cannot be asked must not lock the TV.
     */
    fun needsStudy(context: Context, pkg: String): Boolean {
        // Home asks before StudyActivity has ever been opened, so reading the gate must set it up.
        init(context)
        rollDay()
        if (pkg == context.packageName) return false
        if (!gated(pkg)) return false
        if (minutesLeft() > 0) return false
        if (SystemProbe.isSettingsApp(context, pkg)) return false
        return kids.any { Questions.available(context, it.grade).isNotEmpty() }
    }

    /** Opens the questions for [pkg], which opens by itself once they are answered. */
    fun start(context: Context, pkg: String, label: String) {
        init(context)
        runCatching {
            context.startActivity(
                Intent(context, StudyActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(StudyActivity.EXTRA_PKG, pkg)
                    .putExtra(StudyActivity.EXTRA_LABEL, label),
            )
        }
    }
}
