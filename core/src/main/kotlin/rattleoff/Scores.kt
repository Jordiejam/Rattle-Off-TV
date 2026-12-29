package rattleoff

import java.io.File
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

/** How everyone has done at one quiz. */
@Serializable
data class QuizScores(
    /** Each person's best, the highest first. */
    val bests: List<Record>,
    /** What each person got the first time they played, the highest first. */
    val firsts: List<Record>,
    /** How many rounds each person in [bests] has played. */
    val tries: Map<String, Int>,
)

/** There are no accounts: whoever gives the same name is the same person. */
fun samePerson(a: String, b: String) = a.equals(b, ignoreCase = true)

/**
 * Every result on this TV, which is also how it remembers who has played.
 * Before v0.3.0 only the best for each quiz was kept, in [oldBests], so those are brought in the first time.
 */
class Scores(private val file: File, oldBests: File? = null) {
    /** The best first. [quizId] is null once the quiz has gone or changed, [at] when the date isn't known, and [target] when it was to name them all. */
    @Serializable
    private data class Round(val quizId: String?, val at: Long?, val results: List<Result>, val target: Int? = null, val obscure: Boolean = false, val clues: Boolean = true, val potato: Boolean = false)

    /** What has to match for scores to compare. */
    private data class Setup(val quizId: String, val target: Int?, val obscure: Boolean, val clues: Boolean, val potato: Boolean)

    /** Someone who has been removed has no name, but still counts as an opponent. */
    @Serializable
    private data class Result(val name: String?, val score: Int, val millis: Long)

    private val rounds: MutableList<Round> = (load() ?: oldBests?.let(::fromBests)).orEmpty().toMutableList()
    private val quizScores = mutableMapOf<Setup, QuizScores>()

    /** Everyone who has played, the most recent first. */
    var names: List<String> = findNames()
        private set

    /** Everyone who has played, those with the most wins first. Playing alone isn't a race. */
    var standings: List<Standing> = findStandings()
        private set

    /**
     * Naming 5, naming 10, obscure mode, playing without clues and hot potato are kept apart.
     * In company, hot potato only lasts as long as the others do, so just the games played alone compare.
     */
    fun of(quizId: String, target: Int? = null, obscure: Boolean = false, clues: Boolean = true, potato: Boolean = false) = quizScores.getOrPut(Setup(quizId, target, obscure, clues, potato)) {
        val order = compareByDescending<Record> { it.score }.thenBy { it.millis }
        val played = rounds.filter { it.quizId == quizId && it.target == target && it.obscure == obscure && it.clues == clues && it.potato == potato && (!potato || it.results.size == 1) }
            .flatMap { round -> round.results.mapNotNull { result -> result.name?.let { round to Record(it, result.score, result.millis) } } }
        val byPerson = played.groupBy { (_, record) -> record.name.lowercase() }
        val bests = played.map { it.second }.filter { it.score > 0 }.sortedWith(order).distinctBy { it.name.lowercase() }
        QuizScores(
            bests = bests,
            // Before v0.3.0 only the best was kept, with no date, so whether it was the first isn't known.
            firsts = byPerson.values.map { it.first() }.filter { (round, _) -> round.at != null }.map { it.second }.sortedWith(order),
            tries = bests.associate { it.name to byPerson.getValue(it.name.lowercase()).size },
        )
    }

    fun bests(quizId: String, target: Int? = null, obscure: Boolean = false, clues: Boolean = true, potato: Boolean = false) = of(quizId, target, obscure, clues, potato).bests

    /** The quizzes that anyone in [people] has played, however it was set up. */
    fun playedBy(people: List<String>): Set<String> =
        rounds.filter { round -> round.results.any { result -> result.name != null && people.any { samePerson(it, result.name) } } }
            .mapNotNull { it.quizId }.toSet()

    /** Saves a round, given the winner first. Returns true if that's a new best. A round where nobody scored isn't kept. */
    fun add(quizId: String, results: List<Record>, target: Int? = null, obscure: Boolean = false, clues: Boolean = true, potato: Boolean = false): Boolean {
        val winner = results.firstOrNull()?.takeIf { it.score > 0 } ?: return false
        val isBest = (!potato || results.size == 1) && winner.beats(bests(quizId, target, obscure, clues, potato).firstOrNull())
        rounds += Round(quizId, System.currentTimeMillis(), results.map { Result(it.name, it.score, it.millis) }, target, obscure, clues, potato)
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

    private fun save() {
        quizScores.clear()
        names = findNames()
        standings = findStandings()
        file.swapIn(Json.encodeToString(ROUNDS, rounds))
    }

    private companion object {
        val ROUNDS = ListSerializer(Round.serializer())
        val BESTS = MapSerializer(String.serializer(), Record.serializer())
    }
}
