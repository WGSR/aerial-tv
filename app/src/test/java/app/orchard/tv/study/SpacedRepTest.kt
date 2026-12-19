package app.orchard.tv.study

import org.junit.Assert.assertEquals
import org.junit.Test

class SpacedRepTest {
    private val day = 86_400_000L
    private val now = 1_000_000_000L

    @Test
    fun aWrongAnswerComesBackInTenMinutes() {
        val step = SpacedRep.grade(SpacedRep.Card(), quality = 1, nowMs = now)
        assertEquals(0, step.card.reps)
        assertEquals(0L, step.card.intervalDays)
        assertEquals(now + 10 * 60_000L, step.dueAt)
        assertEquals(1.96, step.card.ease, 1e-9)
    }

    @Test
    fun rightAnswersSpaceOutOneDayThenSix() {
        val first = SpacedRep.grade(SpacedRep.Card(), quality = 4, nowMs = now)
        assertEquals(1, first.card.reps)
        assertEquals(1L, first.card.intervalDays)
        assertEquals(now + day, first.dueAt)
        assertEquals(2.6, first.card.ease, 1e-9)

        val second = SpacedRep.grade(first.card, quality = 4, nowMs = now)
        assertEquals(2, second.card.reps)
        assertEquals(6L, second.card.intervalDays)
        assertEquals(now + 6 * day, second.dueAt)
    }

    @Test
    fun laterReviewsGrowByTheEase() {
        val card = SpacedRep.Card(reps = 2, intervalDays = 6L, ease = 2.7)
        val step = SpacedRep.grade(card, quality = 4, nowMs = now)
        assertEquals(3, step.card.reps)
        assertEquals(16L, step.card.intervalDays)
        assertEquals(now + 16 * day, step.dueAt)
        assertEquals(2.8, step.card.ease, 1e-9)
    }

    @Test
    fun hardGrowsSlowerAndEasyFaster() {
        val hard = SpacedRep.grade(SpacedRep.Card(reps = 3, intervalDays = 10L, ease = 2.5), quality = 3, nowMs = now)
        assertEquals(4, hard.card.reps)
        assertEquals(12L, hard.card.intervalDays)

        val easyFirst = SpacedRep.grade(SpacedRep.Card(), quality = 5, nowMs = now)
        assertEquals(1, easyFirst.card.reps)
        assertEquals(4L, easyFirst.card.intervalDays)
        assertEquals(now + 4 * day, easyFirst.dueAt)

        val easySecond = SpacedRep.grade(SpacedRep.Card(reps = 1, intervalDays = 4L, ease = 2.6), quality = 5, nowMs = now)
        assertEquals(2, easySecond.card.reps)
        assertEquals(14L, easySecond.card.intervalDays)
    }

    @Test
    fun easeNeverFallsBelowTheFloor() {
        val step = SpacedRep.grade(SpacedRep.Card(ease = 1.3), quality = 0, nowMs = now)
        assertEquals(SpacedRep.MIN_EASE, step.card.ease, 1e-9)
    }

    @Test
    fun pickPutsDueFirstThenUnseenThenLater() {
        val items = listOf("a", "b", "c", "d", "e")
        val due = mapOf("a" to now + 100L, "b" to now - 50L, "d" to now - 200L, "e" to now + 500L)
        val picked = SpacedRep.pick(items, { it }, due, now, limit = 4)
        assertEquals(listOf("d", "b", "c", "a"), picked)
    }

    @Test
    fun pickStopsAtTheLimit() {
        val items = (1..20).map { "q$it" }
        assertEquals(10, SpacedRep.pick(items, { it }, emptyMap(), now, limit = 10).size)
        assertEquals(emptyList<String>(), SpacedRep.pick(items, { it }, emptyMap(), now, limit = 0))
    }
}