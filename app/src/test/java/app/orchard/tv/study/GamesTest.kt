package app.orchard.tv.study

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GamesTest {
    @Test
    fun everySubjectOfBothGradesHasAtLeastTwoPlayableGames() {
        for ((grade, subjects) in Questions.subjects) {
            for (subject in subjects) {
                val games = Games.forSubject(subject)
                assertTrue("g$grade $subject has only ${games.size} games", games.size >= 2)
                assertTrue("g$grade $subject offers an unplayable game", games.all { it.id in Games.playable })
            }
        }
    }

    @Test
    fun allFiveGamesArePlayableAndTheMatrixMatches() {
        assertEquals(5, Games.all.size)
        assertEquals(Games.all.map { it.id }.toSet(), Games.playable)
        assertTrue(Games.all.all { it.subjects.isNotEmpty() })
        assertEquals("monopoly", Games.named("no-such-game").id)
    }

    @Test
    fun forSubjectOnlyReturnsGamesOfTheMatrix() {
        val chinese = Games.forSubject("chinese").map { it.id }.toSet()
        assertEquals(setOf("monopoly", "match"), chinese)
        val english = Games.forSubject("english").map { it.id }.toSet()
        assertEquals(setOf("monopoly", "match"), english)
        assertTrue(Games.all.none { it.id == "memory" })
        assertTrue(Games.forSubject("art").isEmpty())
    }
}
