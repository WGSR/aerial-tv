package app.orchard.tv.study

import android.content.Context
import kotlin.random.Random

/**
 * Memory Match (fork addition): the classic Concentration card game, played on its own and not
 * tied to any question. Cards lie face down; each turn flips two, a pair stays up, a miss turns
 * back after a moment. Best moves (then time) are kept per difficulty.
 */
object MemoryGame {
    enum class Level(val key: String, val cols: Int, val rows: Int) {
        Easy("easy", 4, 3),
        Normal("normal", 4, 4),
        Hard("hard", 5, 4),
    }

    /** Ten distinct symbols: Chinese characters render on every Android TV font, unlike emoji. */
    val symbols = listOf("猫", "狗", "兔", "虎", "熊", "鱼", "鸟", "马", "羊", "猴")

    val maxPairs: Int get() = symbols.size

    fun pairs(level: Level): Int = level.cols * level.rows / 2

    /** A fresh deal: [cols * rows] symbol indices (0..pairs-1), each appearing exactly twice. */
    fun deal(level: Level, random: Random = Random.Default): List<Int> {
        val p = level.cols * level.rows / 2
        require(p <= symbols.size) { "not enough symbols for ${level.key}" }
        val deck = (0 until p).flatMap { listOf(it, it) }.toMutableList()
        for (i in deck.indices.reversed()) {
            val j = random.nextInt(i + 1)
            val t = deck[i]; deck[i] = deck[j]; deck[j] = t
        }
        return deck
    }

    /** Three stars: near-perfect memory gets 3, a few misses 2, anything else 1. */
    fun stars(pairs: Int, moves: Int): Int = when {
        pairs <= 0 || moves <= 0 -> 0
        moves <= pairs + pairs / 3 -> 3   // e.g. 6 pairs ≤ 8, 8 pairs ≤ 10, 10 pairs ≤ 13
        moves <= pairs * 2 -> 2
        else -> 1
    }

    /** "mm:ss" for a duration in seconds. */
    fun formatTime(seconds: Int): String {
        val s = seconds.coerceAtLeast(0)
        return "%02d:%02d".format(s / 60, s % 60)
    }

    private const val PREFS = "study_memory"

    data class Best(val moves: Int, val seconds: Int)

    fun best(context: Context, level: Level): Best? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val m = p.getInt(level.key + "_moves", 0)
        val s = p.getInt(level.key + "_seconds", 0)
        return if (m > 0) Best(m, s) else null
    }

    /** Saves the result if it beats the stored best (fewer moves, then faster). Returns true when stored. */
    fun record(context: Context, level: Level, moves: Int, seconds: Int): Boolean {
        if (moves <= 0) return false
        val old = best(context, level)
        val better = old == null || moves < old.moves || (moves == old.moves && seconds < old.seconds)
        if (!better) return false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(level.key + "_moves", moves)
            .putInt(level.key + "_seconds", seconds)
            .apply()
        return true
    }
}
