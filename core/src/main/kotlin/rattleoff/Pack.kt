package rattleoff

import java.io.File
import kotlinx.serialization.Serializable

private const val MAX_QUIZZES = 200

/** Any number of quizzes in one file, for adding to a TV together. */
@Serializable
data class Pack(val name: String, val quizzes: List<Quiz>) {
    /** Everything that stops this pack being added, in words its author can act on. */
    fun problems(): List<String> = buildList {
        if (slugOf(name).isEmpty()) add("The pack needs a name.")
        if (quizzes.size !in 1..MAX_QUIZZES) add("A pack needs between 1 and $MAX_QUIZZES quizzes, this has ${quizzes.size}.")
        quizzes.groupBy { slugOf(it.title) }.values.filter { it.size > 1 }
            .forEach { add("Two quizzes are called \"${it.first().title}\".") }
        for (quiz in quizzes) quiz.problems().forEach { add("${quiz.title}: $it") }
    }

    companion object {
        /**
         * Makes a pack named after [folder] from the quiz files in it. Stricter than adding one to a TV:
         * a short name that fits two answers, other than a shared surname, is a mistake to fix here, not something to quietly ignore.
         */
        fun fromFolder(folder: File): Pack {
            val files = folder.listFiles { file -> file.extension == "json" }.orEmpty().sorted()
            val pack = Pack(folder.canonicalFile.name, files.map { readQuiz(it.readText(), it.name) })
            val unclear = pack.quizzes.flatMap { quiz ->
                AnswerMatcher(quiz).ambiguous.map { "${quiz.title}: \"$it\" fits more than one answer." }
            }
            val problems = pack.problems() + unclear
            if (problems.isNotEmpty()) throw InvalidQuiz(problems)
            return pack
        }

        private fun readQuiz(text: String, name: String): Quiz =
            try {
                QuizFormat.quiz(text)
            } catch (e: InvalidQuiz) {
                throw InvalidQuiz(e.problems.map { "$name: $it" })
            }
    }
}
