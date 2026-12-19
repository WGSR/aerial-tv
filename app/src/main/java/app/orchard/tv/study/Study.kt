package app.orchard.tv.study

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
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

    /** One child's profile: minutes, right answers and question cards stay apart per profile. */
    data class Kid(val id: String, val name: String, val grade: Int)

    /** Profiles the parent has kept; the two defaults are there until a parent edits them. */
    var kids: List<Kid> = listOf(Kid("g2", "二年级", 2), Kid("g6", "六年级", 6))
        private set

    /** More cards than this do not fit the "who is answering" row on the TV. */
    const val MAX_KIDS = 3

    /** Questions in a round. */
    const val ROUND = 10

    /** What the round pays: a minute a right answer, and a bonus for a good streak. */
    const val MINUTES_PER_RIGHT = 1
    const val STREAK_EVERY = 5
    const val STREAK_BONUS = 3

    /** A day cannot be earned past this, whatever the streak. */
    const val DAILY_CAP = 60

    /** Continuous watching that calls for a break, and how long the break lasts. */
    const val SESSION_LIMIT_MS = 20 * 60_000L
    const val REST_MS = 2 * 60_000L

    /** Time away from the screen that counts as a break and starts the 20 minutes afresh. */
    const val BREAK_MS = 5 * 60_000L

    private val left = HashMap<String, Int>()
    private val earned = HashMap<String, Int>()
    private var day = ""

    /** Milliseconds watched in the current stretch, before the forced break. */
    private var sessionMs = 0L

    /** The forced break while it runs: milliseconds left, its end on the monotonic clock, its boot. */
    private var restLeftMs = 0L
    private var restEndElapsed = 0L
    private var restBoot = -1
    private var restSavedLeftMs = -1L

    /** Part-watched milliseconds of the next minute, kept across a process kill. */
    private var carryMs = 0L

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
        p.getString("kids", null)?.let { saved ->
            val parsed = saved.split('\n').mapNotNull { line ->
                val parts = line.split('|')
                if (parts.size != 3) return@mapNotNull null
                val grade = parts[2].toIntOrNull() ?: return@mapNotNull null
                if (parts[0].isEmpty() || parts[1].isEmpty() || grade !in listOf(2, 6)) return@mapNotNull null
                Kid(parts[0], parts[1], grade)
            }.distinctBy { it.id }.take(MAX_KIDS)
            if (parsed.isNotEmpty()) kids = parsed
        }
        gateAll = p.getBoolean("gate_all", true)
        listed = p.getString("listed", null)?.split('\n')?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
        day = p.getString("day", null) ?: ""
        for (kid in kids) {
            left[kid.id] = p.getInt("left_${kid.id}", 0)
            earned[kid.id] = p.getInt("earned_${kid.id}", 0)
        }
        sessionMs = p.getLong("session_ms", 0L)
        restLeftMs = p.getLong("rest_left_ms", 0L)
        restEndElapsed = p.getLong("rest_end", 0L)
        restBoot = p.getInt("rest_boot", -1)
        restSavedLeftMs = restLeftMs
        carryMs = p.getLong("carry_ms", 0L)
        // A stretch of watching does not carry over a reboot.
        val boot = bootCount()
        if (boot >= 0 && p.getInt("session_boot", boot) != boot) sessionMs = 0L
        rollDay()
    }

    private fun prefs() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun save() {
        prefs().edit()
            .putBoolean("gate_all", gateAll)
            .putString("listed", listed.joinToString("\n"))
            .putString("kids", kids.joinToString("\n") { "${it.id}|${it.name}|${it.grade}" })
            .putString("day", day)
            .putLong("session_ms", sessionMs)
            .putLong("rest_left_ms", restLeftMs)
            .putLong("rest_end", restEndElapsed)
            .putInt("rest_boot", restBoot)
            .putLong("carry_ms", carryMs)
            .putInt("session_boot", bootCount())
            .apply {
                for (kid in kids) {
                    putInt("left_${kid.id}", left[kid.id] ?: 0)
                    putInt("earned_${kid.id}", earned[kid.id] ?: 0)
                }
            }
            .apply()
        restSavedLeftMs = restLeftMs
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
        carryMs = 0L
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

    /** The grade names shown on the TV, for the grades that have question banks. */
    fun gradeLabel(grade: Int): String = when (grade) {
        2 -> "二年级"
        6 -> "六年级"
        else -> "$grade 年级"
    }

    /** Adds a profile for another child (up to [MAX_KIDS]); null when the list is full. */
    fun addKid(grade: Int = 2): Kid? {
        if (!::app.isInitialized) return null
        if (kids.size >= MAX_KIDS) return null
        var n = 1
        while (kids.any { it.id == "k$n" }) n++
        val kid = Kid("k$n", "档案$n", grade)
        kids = kids + kid
        left[kid.id] = 0
        earned[kid.id] = 0
        save()
        return kid
    }

    /** Moves a profile to another grade; a default grade name follows the grade, a custom name stays. */
    fun setKidGrade(id: String, grade: Int) {
        if (!::app.isInitialized || grade !in listOf(2, 6)) return
        kids = kids.map { k ->
            if (k.id != id) k
            else k.copy(grade = grade, name = if (k.name == gradeLabel(k.grade)) gradeLabel(grade) else k.name)
        }
        save()
    }

    /**
     * Removes a profile, its minutes and its question cards. The last profile cannot be removed:
     * the gate needs someone to answer. Returns whether it was removed.
     */
    fun removeKid(context: Context, id: String): Boolean {
        if (!::app.isInitialized) return false
        if (kids.size <= 1 || kids.none { it.id == id }) return false
        kids = kids.filterNot { it.id == id }
        left.remove(id)
        earned.remove(id)
        prefs().edit().remove("left_$id").remove("earned_$id").apply()
        save()
        Cards.forget(context, id)
        return true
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
    /** Milliseconds watched toward the next minute, so a kill does not lose the part already watched. */
    fun carryMs(): Long = carryMs

    fun setCarry(ms: Long) {
        if (!::app.isInitialized) return
        carryMs = ms.coerceAtLeast(0L)
        save()
    }

    /**
     * Adds [ms] of watching in a gated app to the current stretch. When the stretch reaches
     * [SESSION_LIMIT_MS] the forced break starts and true is returned.
     */
    fun noteWatching(ms: Long): Boolean {
        if (!::app.isInitialized || ms <= 0L) return false
        sessionMs += ms
        if (sessionMs >= SESSION_LIMIT_MS) {
            sessionMs = 0L
            restLeftMs = REST_MS
            restBoot = bootCount()
            restEndElapsed = SystemClock.elapsedRealtime() + REST_MS
            save()
            return true
        }
        save()
        return false
    }

    /** A pause of [gapMs] away from the screen: long enough and the stretch starts over. */
    fun breakFor(gapMs: Long) {
        if (!::app.isInitialized) return
        if (gapMs >= BREAK_MS && sessionMs > 0L) {
            sessionMs = 0L
            save()
        }
    }

    fun sessionMs(): Long = sessionMs

    /**
     * Milliseconds the forced break still has to run; 0 when there is none. The countdown lives
     * on the monotonic clock and remembers which boot it belongs to: a reboot resumes the same
     * break from where it stopped rather than skipping it, and turning the clock back does nothing.
     */
    fun restRemainingMs(): Long {
        if (!::app.isInitialized || restLeftMs <= 0L) return 0L
        val now = SystemClock.elapsedRealtime()
        val boot = bootCount()
        if (boot < 0 || restBoot == boot) {
            // Same boot (or no boot counter to ask): the end time on the monotonic clock decides.
            val left = restEndElapsed - now
            if (left <= 0L) {
                clearRest()
                return 0L
            }
            restLeftMs = left
            if (restSavedLeftMs - left >= 1_000L) save()
            return left
        }
        // Another boot: the monotonic clock started over, so the break resumes from what was left.
        val left = restLeftMs.coerceIn(0L, REST_MS)
        if (left <= 0L) {
            clearRest()
            return 0L
        }
        restBoot = boot
        restEndElapsed = now + left
        save()
        return left
    }

    /** Ends the forced break and starts the next stretch from zero. */
    private fun clearRest() {
        restLeftMs = 0L
        restEndElapsed = 0L
        restBoot = -1
        sessionMs = 0L
        save()
    }

    private fun bootCount(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) runCatching {
        Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, -1)
    }.getOrDefault(-1) else -1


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
