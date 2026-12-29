package rattleoff

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Someone's result in one round. [millis] is when their last answer went in. */
@Serializable
data class Record(val name: String, val score: Int, val millis: Long) {
    fun beats(other: Record?) = other == null || score > other.score || (score == other.score && millis < other.millis)
}

/** How someone has done in every race on this TV. */
@Serializable
data class Standing(val name: String, val wins: Int, val races: Int)

/** There are no accounts: whoever gives the same name is the same person. */
fun samePerson(a: String, b: String) = a.equals(b, ignoreCase = true)

/**
 * Every result on this TV, which is also how it remembers who has played.
 * Before v0.3.0 only the best for each quiz was kept, in [oldBests], so those are brought in the first time.
 */
class Scores(private val file: File, oldBests: File? = null) {
    /** The best first. [quizId] is null once the quiz has gone or changed, [at] when the date isn't known, and [target] when it was to name them all. */
    @Serializable
    private data class Round(val quizId: String?, val at: Long?, val results: List<Result>, val target: Int? = null, val obscure: Boolean = false)

    /** Someone who has been removed has no name, but still counts as an opponent. */
    @Serializable
    private data class Result(val name: String?, val score: Int, val millis: Long)

    private val rounds: MutableList<Round> = (load() ?: oldBests?.let(::fromBests)).orEmpty().toMutableList()
    private val bests = mutableMapOf<Triple<String, Int?, Boolean>, List<Record>>()

    /** Everyone who has played, the most recent first. */
    var names: List<String> = findNames()
        private set

    /** Everyone who has played, those with the most wins first. Playing alone isn't a race. */
    var standings: List<Standing> = findStandings()
        private set

    /** Each person's best at a quiz, the highest first. Naming 5, naming 10 and obscure mode are kept apart. */
    fun bests(quizId: String, target: Int? = null, obscure: Boolean = false): List<Record> = bests.getOrPut(Triple(quizId, target, obscure)) {
        val order = compareByDescending<Record> { it.score }.thenBy { it.millis }
        rounds.filter { it.quizId == quizId && it.target == target && it.obscure == obscure }.flatMap { it.results }
            .mapNotNull { result -> result.name?.let { Record(it, result.score, result.millis) } }
            .filter { it.score > 0 }
            .sortedWith(order)
            .distinctBy { it.name.lowercase() }
    }

    /** Saves a round, given the winner first. Returns true if that's a new best. A round where nobody scored isn't kept. */
    fun add(quizId: String, results: List<Record>, target: Int? = null, obscure: Boolean = false): Boolean {
        val winner = results.firstOrNull()?.takeIf { it.score > 0 } ?: return false
        val isBest = winner.beats(bests(quizId, target, obscure).firstOrNull())
        rounds += Round(quizId, System.currentTimeMillis(), results.map { Result(it.name, it.score, it.millis) }, target, obscure)
        save()
        return isBest
    }

    /** For a quiz that is now in another pack, or with no [to], has gone or changed. Its races were still won, but its scores no longer compare. */
    fun moveQuiz(quizId: String, to: String?) {
        if (rounds.none { it.quizId == quizId }) return
        rounds.replaceAll { if (it.quizId == quizId) it.copy(quizId = to) else it }
        save()
    }

    fun forgetPerson(name: String) {
        if (names.none { samePerson(it, name) }) return
        rounds.replaceAll { round ->
            round.copy(results = round.results.map { if (it.name != null && samePerson(it.name, name)) it.copy(name = null) else it })
        }
        save()
    }

    private fun findNames() = rounds.asReversed().flatMap { it.results }.mapNotNull { it.name }.distinctBy { it.lowercase() }

    private fun findStandings(): List<Standing> {
        val races = rounds.filter { it.results.size > 1 }
        val wins = races.mapNotNull { it.results.first().name?.lowercase() }.groupingBy { it }.eachCount()
        val entries = races.flatMap { it.results }.mapNotNull { it.name?.lowercase() }.groupingBy { it }.eachCount()
        return names.map { Standing(it, wins[it.lowercase()] ?: 0, entries[it.lowercase()] ?: 0) }
            .sortedWith(compareByDescending<Standing> { it.wins }.thenBy { it.races })
    }

    private fun load() = runCatching { Json.decodeFromString(ROUNDS, file.readText()) }.getOrNull()

    private fun fromBests(file: File): List<Round> =
        runCatching { Json.decodeFromString(BESTS, file.readText()) }.getOrDefault(emptyMap())
            .map { (quizId, best) -> Round(quizId, at = null, listOf(Result(best.name, best.score, best.millis))) }

    /** Written alongside and then swapped in, because TVs get switched off at the wall. */
    private fun save() {
        bests.clear()
        names = findNames()
        standings = findStandings()
        file.absoluteFile.parentFile.mkdirs()
        val fresh = File("${file.path}.new")
        fresh.writeText(Json.encodeToString(ROUNDS, rounds))
        Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private companion object {
        val ROUNDS = ListSerializer(Round.serializer())
        val BESTS = MapSerializer(String.serializer(), Record.serializer())
    }
}
