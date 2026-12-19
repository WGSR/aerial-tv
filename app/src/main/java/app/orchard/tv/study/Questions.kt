package app.orchard.tv.study

import android.content.Context
import org.json.JSONObject

/**
 * One question of the offline banks (fork addition): four options, one of them right, and a short
 * explanation said after the answer. No image or sound: the stem has to stand on its own.
 */
class Question(
    val id: String,
    val grade: Int,
    val subject: String,
    val unit: String,
    /** The semester the question belongs to: "上" or "下". */
    val term: String,
    val knowledge: String,
    val difficulty: Int,
    val stem: String,
    val options: List<String>,
    val answer: Int,
    val explain: String,
)

/**
 * The question banks, one JSON per grade and subject in `assets/study/g<grade>-<subject>.json`.
 * Read once per process; a bank that cannot be read counts as no bank at all, so the gate lets
 * the TV be used rather than barring a child from a subject that has nothing to ask.
 */
object Questions {
    /** Subjects of each grade, in the order the screen lists them (People's Education Press). */
    val subjects: Map<Int, List<String>> = mapOf(
        2 to listOf("chinese", "math", "morality", "science"),
        6 to listOf("chinese", "math", "english", "morality", "science"),
    )

    /** Semester filter values used by the screen; empty means every semester. */
    const val TERM_ALL = ""
    val terms: List<String> = listOf("上", "下")

    private val cache = HashMap<String, List<Question>>()

    fun bank(context: Context, grade: Int, subject: String, term: String? = null): List<Question> {
        val all = fullBank(context, grade, subject)
        return if (term.isNullOrEmpty()) all else all.filter { it.term == term }
    }

    private fun fullBank(context: Context, grade: Int, subject: String): List<Question> {
        val key = "g$grade-$subject"
        cache[key]?.let { return it }
        val loaded = runCatching {
            context.assets.open("study/$key.json").bufferedReader().use { it.readText() }
        }.mapCatching { text ->
            val array = JSONObject(text).getJSONArray("questions")
            (0 until array.length()).mapNotNull { i ->
                runCatching {
                    val o = array.getJSONObject(i)
                    val opts = o.getJSONArray("options")
                    Question(
                        id = o.getString("id"),
                        grade = o.optInt("grade", grade),
                        subject = o.optString("subject", subject),
                        unit = o.optString("unit", ""),
                        term = o.optString("term", ""),
                        knowledge = o.optString("knowledge", ""),
                        difficulty = o.optInt("difficulty", 1),
                        stem = o.getString("stem"),
                        options = (0 until opts.length()).map { opts.getString(it) },
                        answer = o.getInt("answer"),
                        explain = o.optString("explain", ""),
                    )
                }.getOrNull()
            }.filter { it.options.size >= 2 && it.answer in it.options.indices }
        }.getOrElse { emptyList() }
        cache[key] = loaded
        return loaded
    }

    fun has(context: Context, grade: Int, subject: String, term: String? = null) =
        bank(context, grade, subject, term).isNotEmpty()

    /** The subjects of [grade] that have questions on this TV (for [term], or all terms). */
    fun available(context: Context, grade: Int, term: String? = null): List<String> =
        subjects[grade].orEmpty().filter { has(context, grade, it, term) }
}
