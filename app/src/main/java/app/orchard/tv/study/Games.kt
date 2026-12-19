package app.orchard.tv.study

/**
 * A way to turn questions into minutes (fork addition). [subjects] is the matrix the owner agreed
 * on: a subject is played best by these games, and the child picks among them.
 */
class Game(val id: String, val name: String, val subjects: Set<String>)

object Games {
    val all = listOf(
        Game("monopoly", "大富翁", setOf("math", "chinese", "english", "science", "morality")),
        Game("tower", "塔防答题", setOf("math", "chinese", "english", "science", "morality")),
        Game("match", "消消乐配对", setOf("math", "chinese", "english", "science", "morality")),
        Game("cards", "卡牌传说", setOf("math", "chinese", "english", "science", "morality")),
        Game("pet", "宠物养成", setOf("science", "morality")),
    )

    /**
     * Games that are written and can be played now: all five, each with its own strip above the
     * question. Memory Match moved out of the question games into its own MemoryActivity.
     */
    val playable: Set<String> = all.map { it.id }.toSet()

    fun forSubject(subject: String): List<Game> =
        all.filter { subject in it.subjects && it.id in playable }

    fun named(id: String): Game = all.firstOrNull { it.id == id } ?: all.first()
}
