package app.orchard.tv.study

import android.content.Context

/**
 * Spaced repetition for the question banks (fork addition): a compact take on the SM-2 schedule
 * flashcard apps use. A wrong answer sends the question back in ten minutes; right answers space
 * out one day, six days, then grow by the card's ease. Pure arithmetic, so the schedule is unit
 * tested on the JVM.
 */
object SpacedRep {
    data class Card(val reps: Int = 0, val intervalDays: Long = 0L, val ease: Double = 2.5)
    data class Step(val card: Card, val dueAt: Long)

    /** A wrong answer is asked again after this long. */
    const val AGAIN_MS = 10 * 60_000L
    private const val DAY_MS = 86_400_000L
    private const val MAX_DAYS = 36_500L
    const val MIN_EASE = 1.3

    /**
     * Grades [card] at [nowMs]. [quality] follows SM-2: below 3 is a miss (asked again soon),
     * 3 hard, 4 good (a plain right answer), 5 easy.
     */
    fun grade(card: Card, quality: Int, nowMs: Long): Step {
        val q = quality.coerceIn(0, 5)
        if (q < 3) {
            val ease = (card.ease + 0.1 - (5 - q) * (0.08 + (5 - q) * 0.02)).coerceAtLeast(MIN_EASE)
            return Step(Card(reps = 0, intervalDays = 0L, ease = ease), dueAt = nowMs + AGAIN_MS)
        }
        val reps = card.reps + 1
        val standard = when (reps) {
            1 -> 1L
            2 -> 6L
            else -> Math.round(card.intervalDays * card.ease).coerceIn(1L, MAX_DAYS)
        }
        val days = when (q) {
            3 -> if (card.reps == 0) 1L
            else maxOf(1L, Math.round(card.intervalDays * 1.2)).coerceIn(1L, MAX_DAYS)
            5 -> when (reps) {
                1 -> 4L
                2 -> maxOf(7L, Math.round(card.intervalDays.coerceAtLeast(1L) * card.ease * 1.3)).coerceIn(1L, MAX_DAYS)
                else -> maxOf(standard + 1L, Math.round(card.intervalDays * card.ease * 1.3)).coerceIn(1L, MAX_DAYS)
            }
            else -> standard
        }
        val ease = (card.ease + 0.1 - (5 - q) * (0.08 + (5 - q) * 0.02)).coerceAtLeast(MIN_EASE)
        return Step(Card(reps, days, ease), dueAt = nowMs + days * DAY_MS)
    }

    /**
     * The next questions to ask from [items]: those whose review is due first (most overdue
     * first), then unseen ones in the order given, then those scheduled for later (soonest first).
     * [dueAt] holds the review time of every item seen before; unseen items are absent from it.
     */
    fun <T> pick(items: List<T>, key: (T) -> String, dueAt: Map<String, Long>, nowMs: Long, limit: Int): List<T> {
        if (limit <= 0) return emptyList()
        val seen = items.filter { key(it) in dueAt }
        val due = seen.filter { (dueAt[key(it)] ?: Long.MAX_VALUE) <= nowMs }.sortedBy { dueAt[key(it)] }
        val unseen = items.filter { key(it) !in dueAt }
        val later = seen.filter { (dueAt[key(it)] ?: Long.MAX_VALUE) > nowMs }.sortedBy { dueAt[key(it)] }
        return (due + unseen + later).take(limit)
    }
}

/**
 * Where the cards of each child live (fork addition): one line per question in its own
 * preferences file, so the study minutes' file stays small. Unseen questions have no entry and
 * are due at once.
 */
object Cards {
    private const val PREFS = "study_cards"
    private var app: Context? = null
    private val cards = HashMap<String, Pair<SpacedRep.Card, Long>>()

    private fun ensure(context: Context) {
        if (app != null) return
        val ctx = context.applicationContext
        app = ctx
        val all = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
        for ((k, v) in all) {
            val parsed = parse(v as? String ?: continue) ?: continue
            cards[k] = parsed
        }
    }

    private fun parse(text: String): Pair<SpacedRep.Card, Long>? = runCatching {
        val p = text.split(',')
        SpacedRep.Card(p[0].toInt(), p[1].toLong(), p[2].toDouble()) to p[3].toLong()
    }.getOrNull()

    private fun key(kid: String, qid: String) = "$kid|$qid"

    /**
     * Records one answer for [qid]; a right answer is "good", a wrong one sends it back soon.
     * Returns true when the card had never been seen before (used by Pie Rain for new words).
     */
    fun record(context: Context, kid: String, qid: String, right: Boolean, nowMs: Long): Boolean {
        ensure(context)
        val k = key(kid, qid)
        val old = cards[k]
        val state = old?.first ?: SpacedRep.Card()
        val step = SpacedRep.grade(state, if (right) 4 else 1, nowMs)
        cards[k] = step.card to step.dueAt
        app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()
            ?.putString(k, "${step.card.reps},${step.card.intervalDays},${step.card.ease},${step.dueAt}")
            ?.apply()
        return old == null
    }

    /** Drops every card of a removed profile, in memory and on disk. */
    fun forget(context: Context, kid: String) {
        ensure(context)
        val prefix = "$kid|"
        val gone = cards.keys.filter { it.startsWith(prefix) }
        if (gone.isEmpty()) return
        for (k in gone) cards.remove(k)
        val edit = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit() ?: return
        for (k in gone) edit.remove(k)
        edit.apply()
    }

    /** How many of [bank] are waiting for review right now. */
    fun dueCount(context: Context, kid: String, bank: List<Question>, nowMs: Long): Int {
        ensure(context)
        return bank.count { q ->
            val due = cards[key(kid, q.id)]?.second ?: return@count false
            due <= nowMs
        }
    }

    /**
     * A round for [kid] out of [bank]: overdue reviews first, then unseen questions shuffled,
     * then whatever is scheduled next. Up to [limit] questions.
     */
    fun order(
        context: Context,
        kid: String,
        bank: List<Question>,
        nowMs: Long,
        limit: Int = Study.ROUND,
    ): List<Question> {
        ensure(context)
        val due = HashMap<String, Long>()
        for (q in bank) cards[key(kid, q.id)]?.let { due[q.id] = it.second }
        return SpacedRep.pick(bank.shuffled(), { it.id }, due, nowMs, limit)
    }
}