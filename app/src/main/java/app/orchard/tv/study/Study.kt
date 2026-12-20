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

    /**
     * One child's profile: minutes, right answers and question cards stay apart per profile.
     * [subject] / [term] are the family's chosen question bank; [games] are the arcade cabinets
     * the parent has opened for this child (at least one, all six by default).
     */
    data class Kid(
        val id: String,
        val name: String,
        val grade: Int,
        val subject: String = "math",
        val term: String = Questions.TERM_ALL,
        val games: Set<String> = Games.playable,
    )

    /** Profiles the parent has kept; the two defaults are there until a parent edits them. */
    var kids: List<Kid> = listOf(Kid("g2", "二年级", 2), Kid("g6", "六年级", 6))
        private set

    /** More cards than this do not fit the "who is answering" row on the TV. */
    const val MAX_KIDS = 3

    /** Questions in a round. */
    const val ROUND = 10

    /**
     * What the games pay: points for a right answer plus a bonus for a good streak. Points are the
     * wallet; watching time is derived from them at [pointsPerMinute], which a parent sets in the
     * study settings (10 points = 1 minute by default).
     */
    const val POINTS_PER_RIGHT = 10
    const val STREAK_EVERY = 5
    const val STREAK_BONUS = 30

    /** A day cannot be earned past this many minutes' worth of points, whatever the streak. */
    const val DAILY_CAP = 60

    /** Choices a parent has for the exchange rate, in points per minute of watching. */
    val RATE_CHOICES = listOf(10, 20, 30)

    /** Continuous watching that calls for a break, and how long the break lasts. */
    const val SESSION_LIMIT_MS = 20 * 60_000L
    const val REST_MS = 2 * 60_000L

    /** Time away from the screen that counts as a break and starts the 20 minutes afresh. */
    const val BREAK_MS = 5 * 60_000L

    /** Today's points wallet per child, and the points earned today (for the daily cap). */
    private val points = HashMap<String, Int>()
    private val earnedPts = HashMap<String, Int>()
    private var day = ""

    /** Exchange rate set by a parent: points needed for one minute of watching. */
    var pointsPerMinute = 10
        private set

    /** Card Legend gacha rates in percent set by a parent (R is the remainder). */
    var cardSsrRate = 3
        private set
    var cardSrRate = 15
        private set

    /** Text language of the arcade game ("zh" or "en"); picked in the parent settings. */
    var gameLang = "zh"
        private set

    /** English arcade announcer (TTS) and sound effects; both can be turned off by a parent. */
    var voiceEnglish = true
        private set
    var sfxOn = true
        private set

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
                if (parts.size < 3) return@mapNotNull null
                val grade = parts[2].toIntOrNull() ?: return@mapNotNull null
                if (parts[0].isEmpty() || parts[1].isEmpty() || grade !in listOf(2, 6)) return@mapNotNull null
                // Older builds saved only id|name|grade: the new fields fall back to all games / math / all terms.
                val subject = parts.getOrNull(3)?.takeIf { it.isNotEmpty() } ?: "math"
                val term = parts.getOrNull(4)?.takeIf { it in Questions.terms || it.isEmpty() } ?: Questions.TERM_ALL
                val games = parts.getOrNull(5)?.split(',')?.filter { it in Games.playable }?.toSet()
                    ?.takeIf { it.isNotEmpty() } ?: Games.playable
                Kid(parts[0], parts[1], grade, subject, term, games)
            }.distinctBy { it.id }.take(MAX_KIDS)
            if (parsed.isNotEmpty()) kids = parsed
        }
        gateAll = p.getBoolean("gate_all", true)
        listed = p.getString("listed", null)?.split('\n')?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
        day = p.getString("day", null) ?: ""
        pointsPerMinute = p.getInt("rate", 10).let { if (it in 1..1000) it else 10 }
        gameLang = if (p.getString("game_lang", "zh") == "en") "en" else "zh"
        cardSsrRate = p.getInt("card_ssr", 3).let { if (it in 0..40) it else 3 }
        cardSrRate = p.getInt("card_sr", 15).let { if (it in 0..90) it else 15 }
        voiceEnglish = p.getBoolean("voice_en", true)
        sfxOn = p.getBoolean("sfx_on", true)
        for (kid in kids) {
            points[kid.id] = p.getInt("points_${kid.id}", 0)
            earnedPts[kid.id] = p.getInt("earned_pts_${kid.id}", 0)
        }
        if (!p.getBoolean("points_migrated", false)) {
            // Builds before points kept today's minutes directly: turn them into points once.
            for (kid in kids) {
                points[kid.id] = p.getInt("left_${kid.id}", 0) * pointsPerMinute
                earnedPts[kid.id] = p.getInt("earned_${kid.id}", 0) * pointsPerMinute
            }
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
        // Drop a bank the child's grade no longer has (e.g. after moving 六年级 English to 二年级).
        kids = kids.map { sanitize(app, it) }
        // Pie Rain joins the arcade once: profiles saved before it existed get it opened, then the
        // parent can still close it again from the settings' game toggles.
        var addedPie = false
        if (!p.getBoolean("pie_game_added", false)) {
            kids = kids.map {
                if ("pie" in it.games) it else { addedPie = true; it.copy(games = it.games + "pie") }
            }
            p.edit().putBoolean("pie_game_added", true).apply()
        }
        // Keep the one-off minute-to-points migration even when the day did not roll.
        if (!p.getBoolean("points_migrated", false) || addedPie) save()
    }

    private fun prefs() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun save() {
        prefs().edit()
            .putBoolean("gate_all", gateAll)
            .putString("listed", listed.joinToString("\n"))
            .putString("kids", kids.joinToString("\n") { k ->
                val order = Games.all.map { it.id }.filter { it in k.games }
                "${k.id}|${k.name}|${k.grade}|${k.subject}|${k.term}|${order.joinToString(",")}"
            })
            .putString("day", day)
            .putLong("session_ms", sessionMs)
            .putLong("rest_left_ms", restLeftMs)
            .putLong("rest_end", restEndElapsed)
            .putInt("rest_boot", restBoot)
            .putLong("carry_ms", carryMs)
            .putInt("session_boot", bootCount())
            .putInt("rate", pointsPerMinute)
            .putString("game_lang", gameLang)
            .putInt("card_ssr", cardSsrRate)
            .putInt("card_sr", cardSrRate)
            .putBoolean("voice_en", voiceEnglish)
            .putBoolean("sfx_on", sfxOn)
            .putBoolean("points_migrated", true)
            .apply {
                for (kid in kids) {
                    putInt("points_${kid.id}", points[kid.id] ?: 0)
                    putInt("earned_pts_${kid.id}", earnedPts[kid.id] ?: 0)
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
            points[kid.id] = 0
            earnedPts[kid.id] = 0
        }
        carryMs = 0L
        save()
    }

    /** Today's points wallet for [kid]. */
    fun pointsOf(kid: String): Int {
        rollDay()
        return points[kid] ?: 0
    }

    /** Sum of all children's points: the gate's pool is shared, so watching spends from both. */
    fun pointsTotal(): Int {
        rollDay()
        return kids.sumOf { points[it.id] ?: 0 }
    }

    /** Whole minutes of watching the points are worth at the parent's rate. */
    fun minutesLeft(kid: String): Int {
        rollDay()
        return (points[kid] ?: 0) / pointsPerMinute
    }

    fun minutesLeft(): Int {
        rollDay()
        return pointsTotal() / pointsPerMinute
    }

    /** Points earned today, divided by the rate: the minutes counted against the daily cap. */
    fun earnedToday(kid: String): Int {
        rollDay()
        return (earnedPts[kid] ?: 0) / pointsPerMinute
    }

    /** Raw points earned today (exact, before dividing by the rate), for the game's HUD counter. */
    fun earnedPointsToday(kid: String): Int {
        rollDay()
        return earnedPts[kid] ?: 0
    }

    /** Points a plain 10-question game pays before the daily cap (right answers + streak bonus). */
    fun roundPoints(correct: Int): Int =
        correct * POINTS_PER_RIGHT + (correct / STREAK_EVERY) * STREAK_BONUS

    /**
     * Adds points the child earned in a game; the day's cap (in minutes' worth of points at the
     * current rate) still holds. Returns the points actually added.
     */
    fun grantPoints(kid: String, pts: Int): Int {
        rollDay()
        if (pts <= 0) return 0
        val capPts = DAILY_CAP * pointsPerMinute
        val room = (capPts - (earnedPts[kid] ?: 0)).coerceAtLeast(0)
        val added = pts.coerceAtMost(room)
        if (added <= 0) return 0
        earnedPts[kid] = (earnedPts[kid] ?: 0) + added
        points[kid] = (points[kid] ?: 0) + added
        save()
        return added
    }

    /** Spends [minutes] of watching from [kid]'s points (at the parent's rate). */
    fun spend(kid: String, minutes: Int) {
        if (minutes <= 0) return
        points[kid] = ((points[kid] ?: 0) - minutes * pointsPerMinute).coerceAtLeast(0)
        save()
    }

    /**
     * Spends watching minutes from whichever child has points (the one with more first): watching
     * takes [pointsPerMinute] points per minute off the pool. Returns the minutes actually spent.
     */
    fun spendAny(minutes: Int): Int {
        rollDay()
        if (minutes <= 0) return 0
        val target = minutes * pointsPerMinute
        var room = target
        for (kid in kids.sortedByDescending { points[it.id] ?: 0 }) {
            if (room <= 0) break
            val have = points[kid.id] ?: 0
            val take = minOf(have, room)
            if (take > 0) {
                points[kid.id] = have - take
                room -= take
            }
        }
        val spentPts = target - room
        if (spentPts > 0) save()
        return spentPts / pointsPerMinute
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
        points[kid.id] = 0
        earnedPts[kid.id] = 0
        save()
        return kid
    }

    /** Moves a profile to another grade; a default grade name follows the grade, a custom name stays. */
    fun setKidGrade(id: String, grade: Int) {
        if (!::app.isInitialized || grade !in listOf(2, 6)) return
        kids = kids.map { k ->
            if (k.id != id) k
            else {
                val list = Questions.subjects[grade].orEmpty()
                val subject = if (k.subject in list) k.subject else (list.firstOrNull { it == "math" } ?: list.firstOrNull() ?: k.subject)
                k.copy(
                    grade = grade,
                    name = if (k.name == gradeLabel(k.grade)) gradeLabel(grade) else k.name,
                    subject = subject,
                )
            }
        }
        save()
    }

    /** The bank subject actually used for [kid]: their pick if this grade has it, else the first bank. */
    fun effectiveSubject(context: Context, kid: Kid): String {
        val avail = Questions.available(context, kid.grade)
        return if (kid.subject in avail) kid.subject else (avail.firstOrNull { it == "math" } ?: avail.firstOrNull() ?: kid.subject)
    }

    /** The semester actually used for [kid]'s subject: their pick if it has questions, else all terms. */
    fun effectiveTerm(context: Context, kid: Kid, subject: String): String =
        if (kid.term.isEmpty() || Questions.has(context, kid.grade, subject, kid.term)) kid.term else Questions.TERM_ALL

    /** Makes the stored subject and term valid for the current grade and bank. */
    fun sanitize(context: Context, kid: Kid): Kid {
        val subject = effectiveSubject(context, kid)
        val term = effectiveTerm(context, kid, subject)
        return if (subject == kid.subject && term == kid.term) kid else kid.copy(subject = subject, term = term)
    }

    /** Re-checks one child's bank after the grade or term changed. */
    fun sanitizeKid(context: Context, id: String) {
        if (!::app.isInitialized) return
        kids = kids.map { if (it.id == id) sanitize(context, it) else it }
        save()
    }

    /** Parent's pick of the question-bank subject for one child. */
    fun setKidSubject(id: String, subject: String) {
        if (!::app.isInitialized) return
        kids = kids.map { if (it.id == id) it.copy(subject = subject) else it }
        save()
    }

    /** Parent's pick of the semester range for one child: "", "上" or "下". */
    fun setKidTerm(id: String, term: String) {
        if (!::app.isInitialized) return
        if (term != Questions.TERM_ALL && term !in Questions.terms) return
        kids = kids.map { if (it.id == id) it.copy(term = term) else it }
        save()
    }

    /**
     * Opens or closes one arcade game for [id]. The last open game cannot be closed (returns false),
     * so a child always has somewhere to play.
     */
    fun toggleKidGame(id: String, gameId: String): Boolean {
        if (!::app.isInitialized || gameId !in Games.playable) return false
        val kid = kids.firstOrNull { it.id == id } ?: return false
        val has = gameId in kid.games
        if (has && kid.games.size <= 1) return false
        val next = if (has) kid.games - gameId else kid.games + gameId
        kids = kids.map { if (it.id == id) it.copy(games = next) else it }
        save()
        return true
    }

    /** The arcade cabinets open to [kid], in the order the lobby shows them. */
    fun enabledGames(kid: Kid): List<Game> = Games.all.filter { it.id in kid.games }

    /**
     * Removes a profile, its minutes and its question cards. The last profile cannot be removed:
     * the gate needs someone to answer. Returns whether it was removed.
     */
    fun removeKid(context: Context, id: String): Boolean {
        if (!::app.isInitialized) return false
        if (kids.size <= 1 || kids.none { it.id == id }) return false
        kids = kids.filterNot { it.id == id }
        points.remove(id)
        earnedPts.remove(id)
        prefs().edit()
            .remove("points_$id").remove("earned_pts_$id")
            .remove("left_$id").remove("earned_$id").apply()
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

    /** A parent's reset: today's points, earned and left alike, start from zero again. */
    fun resetToday() {
        if (!::app.isInitialized) return
        rollDay()
        for (kid in kids) {
            points[kid.id] = 0
            earnedPts[kid.id] = 0
        }
        save()
    }

    /** A parent's pick for the text language of the arcade game: "zh" or "en". */
    fun setGameLang(lang: String) {
        if (!::app.isInitialized) return
        gameLang = if (lang == "en") "en" else "zh"
        save()
    }

    /** Card Legend gacha rates (SSR %, SR %; R is 100 - SSR - SR). */
    fun setCardRates(ssr: Int, sr: Int) {
        if (!::app.isInitialized) return
        cardSsrRate = ssr.coerceIn(0, 40)
        cardSrRate = sr.coerceIn(0, 90)
        save()
    }

    /** English arcade announcer on or off. */
    fun setVoiceEnglish(on: Boolean) {
        if (!::app.isInitialized) return
        voiceEnglish = on
        save()
    }

    /** Arcade sound effects (and background loop) on or off. */
    fun setSfxOn(on: Boolean) {
        if (!::app.isInitialized) return
        sfxOn = on
        save()
    }

    /** A parent's exchange rate: how many points buy one minute of watching. */
    fun setPointsPerMinute(rate: Int) {
        if (!::app.isInitialized) return
        pointsPerMinute = rate.coerceIn(1, 1000)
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
