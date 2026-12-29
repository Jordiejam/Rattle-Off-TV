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

/** Which way of playing a quiz a score is for. All of it has to match for scores to compare. [target] is null when it was to name them all. */
data class Setup(val target: Int? = null, val obscure: Boolean = false, val clues: Boolean = true, val potato: Boolean = false)

/** There are no accounts: whoever gives the same name is the same person. */
fun samePerson(a: String, b: String) = a.equals(b, ignoreCase = true)

/**
 * Every result on this TV, which is also how it remembers who has played.
 * Before v0.3.0 only the best for each quiz was kept, in [oldBests], so those are brought in the first time.
 */
class Scores(private val file: File, oldBests: File? = null) {
    /** The best first. [quizId] is null once the quiz has gone or changed, and [at] when the date isn't known. The rest is its [setup], written out so that older files still read. */
    @Serializable
    private data class Round(val quizId: String?, val at: Long?, val results: List<Result>, val target: Int? = null, val obscure: Boolean = false, val clues: Boolean = true, val potato: Boolean = false) {
        constructor(quizId: String, at: Long?, results: List<Result>, setup: Setup) : this(quizId, at, results, setup.target, setup.obscure, setup.clues, setup.potato)

        val setup get() = Setup(target, obscure, clues, potato)

        /** In company, hot potato only lasts as long as the others do, so just the games played alone compare. */
        val compares get() = !potato || results.size == 1
    }

    /** Someone who has been removed has no name, but still counts as an opponent. */
    @Serializable
    private data class Result(val name: String?, val score: Int, val millis: Long)

    private val rounds: MutableList<Round> = (load() ?: oldBests?.let(::fromBests)).orEmpty().toMutableList()
    private val quizScores = mutableMapOf<Pair<String, Setup>, QuizScores>()

    /** Everyone who has played, the most recent first. */
    var names: List<String> = findNames()
        private set

    /** Everyone who has played, those with the most wins first. Playing alone isn't a race. */
    var standings: List<Standing> = findStandings()
        private set

    /** Each [setup] is kept apart. */
    fun of(quizId: String, setup: Setup = Setup()) = quizScores.getOrPut(quizId to setup) {
        val order = compareByDescending<Record> { it.score }.thenBy { it.millis }
        val played = rounds.filter { it.quizId == quizId && it.setup == setup && it.compares }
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

    fun bests(quizId: String, setup: Setup = Setup()) = of(quizId, setup).bests

    /** The quizzes that anyone in [people] has played, however it was set up. */
    fun playedBy(people: List<String>): Set<String> =
        rounds.filter { round -> round.results.any { result -> result.name != null && people.any { samePerson(it, result.name) } } }
            .mapNotNull { it.quizId }.toSet()

    /** Saves a round, given the winner first. Returns true if that's a new best. A round where nobody scored isn't kept. */
    fun add(quizId: String, results: List<Record>, setup: Setup = Setup()): Boolean {
        val winner = results.firstOrNull()?.takeIf { it.score > 0 } ?: return false
        val round = Round(quizId, System.currentTimeMillis(), results.map { Result(it.name, it.score, it.millis) }, setup)
        val isBest = round.compares && winner.beats(bests(quizId, setup).firstOrNull())
        rounds += round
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

    private fun load() = file.readOrSetAside { Json.decodeFromString(ROUNDS, it) }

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
