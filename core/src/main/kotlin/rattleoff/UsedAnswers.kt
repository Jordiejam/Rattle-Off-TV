package rattleoff

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * What each person has named before when playing alone, in quizzes with targets, and whether they may repeat it.
 * It's remembered either way, so that turning the setting back on covers what they've already used.
 */
class UsedAnswers(private val file: File) {
    /** [used] is by quiz. */
    @Serializable
    private data class Person(val noRepeats: Boolean = true, val used: Map<String, Set<String>> = emptyMap())

    /** By name in lower case, as a name is the same person whatever its capitals. */
    private val people = runCatching { Json.decodeFromString(PEOPLE, file.readText()) }.getOrDefault(emptyMap()).toMutableMap()

    private fun person(name: String) = people[name.lowercase()] ?: Person()

    fun noRepeats(name: String) = person(name).noRepeats

    fun setNoRepeats(name: String, on: Boolean) = change(name) { it.copy(noRepeats = on) }

    fun used(name: String, quizId: String): Set<String> = person(name).used[quizId].orEmpty()

    fun add(name: String, quizId: String, answers: Collection<String>) {
        if (answers.isNotEmpty()) change(name) { it.copy(used = it.used + (quizId to it.used[quizId].orEmpty() + answers)) }
    }

    fun reset(name: String, quizId: String) = change(name) { it.copy(used = it.used - quizId) }

    fun forgetPerson(name: String) {
        if (people.remove(name.lowercase()) != null) save()
    }

    /** For a quiz that is now in another pack. */
    fun moveQuiz(quizId: String, to: String) {
        if (quizId == to || people.values.none { quizId in it.used }) return
        people.replaceAll { _, person ->
            val moving = person.used[quizId] ?: return@replaceAll person
            person.copy(used = person.used - quizId + (to to person.used[to].orEmpty() + moving))
        }
        save()
    }

    private fun change(name: String, change: (Person) -> Person) {
        val before = person(name)
        val after = change(before)
        if (after == before) return
        people[name.lowercase()] = after
        save()
    }

    private fun save() = file.swapIn(Json.encodeToString(PEOPLE, people))

    private companion object {
        val PEOPLE = MapSerializer(String.serializer(), Person.serializer())
    }
}
