package rattleoff

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class InvalidQuiz(val problems: List<String>) : Exception(problems.joinToString(" "))

/** Reads and writes quiz and pack files. Reading throws [InvalidQuiz] if they couldn't be played. */
object QuizFormat {
    /** Lenient so that a hint written as a bare number still counts as text. */
    private val JSON = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    fun quiz(text: String): Quiz = parse(Quiz.serializer(), text).also { check(it.problems()) }

    /** Skips the checks, which take a TV a while, as every build has already made them. */
    fun builtIn(text: String): Quiz = parse(Quiz.serializer(), text)

    fun pack(text: String): Pack = parse(Pack.serializer(), text).also { check(it.problems()) }

    fun isPack(text: String): Boolean = "quizzes" in parse(JsonObject.serializer(), text)

    fun write(quiz: Quiz): String = JSON.encodeToString(Quiz.serializer(), quiz)

    fun write(pack: Pack): String = JSON.encodeToString(Pack.serializer(), pack)

    /** AI answers often arrive with a sentence or code fence around the quiz itself. */
    fun withoutChatter(text: String): String {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end < start) throw InvalidQuiz(listOf("There's no quiz in that. It should start with { and end with }."))
        return text.substring(start, end + 1)
    }

    private fun <T> parse(format: DeserializationStrategy<T>, text: String): T =
        try {
            JSON.decodeFromString(format, text)
        } catch (e: IllegalArgumentException) {
            throw InvalidQuiz(listOf("That isn't in the quiz format: ${e.message?.lineSequence()?.first()}"))
        }

    private fun check(problems: List<String>) {
        if (problems.isNotEmpty()) throw InvalidQuiz(problems)
    }
}

/** A title reduced to what's safe in a file name or web address. */
fun slugOf(title: String): String = title.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-').take(60).trim('-')
