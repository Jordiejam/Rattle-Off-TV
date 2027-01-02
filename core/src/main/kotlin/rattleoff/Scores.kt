package rattleoff

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Someone's result in one round, or a [team]'s. [millis] is when their last answer went in. */
@Serializable
data class Record(val name: String, val score: Int, val millis: Long, val team: Boolean = false) {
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

/** What someone has got at one quiz, played one way. */
class PersonalScores(
    val quizId: String,
    val setup: Setup,
    /** Null if they've only scored in a team. */
    val own: Record?,
    /** How many times they've played it without a team. */
    val tries: Int,
    /** The best of each team they've played it in, the highest first. */
    val teams: List<Record>,
)

/** Which way of playing a quiz a score is for. All of it has to match for scores to compare. [target] is null when it was to name them all. */
@Serializable
data class Setup(val target: Int? = null, val obscure: Boolean = false, val clues: Boolean = true, val potato: Boolean = false, val hard: Boolean = false)

/** There are no accounts: whoever gives the same name is the same person. */
fun samePerson(a: String, b: String) = a.equals(b, ignoreCase = true)

/**
 * Every result on this TV, which is also how it remembers who has played.
 * Before v0.3.0 only the best for each quiz was kept, in [oldBests], so those are brought in the first time.
 */
class Scores(private val file: File, oldBests: File? = null) {
    /** The best first. [quizId] is null once the quiz has gone or changed, and [at] when the date isn't known. The rest is its [setup], written out so that older files still read. */
    @Serializable
    private data class Round(val quizId: String?, val at: Long?, val results: List<Result>, val target: Int? = null, val obscure: Boolean = false, val clues: Boolean = true, val potato: Boolean = false, val hard: Boolean = false,
        /** Who was in the team, if it was one that played. Kept here so that the round still counts for them if the team goes. */
        val team: List<String>? = null,
        val firstToIt: Boolean = false,
        /** Whether only some of the quiz's answers were drawn. Not known, so false, for rounds from before this was kept. */
        val drawn: Boolean = false,
    ) {
        constructor(quizId: String, at: Long?, results: List<Result>, setup: Setup, team: List<String>?, firstToIt: Boolean, drawn: Boolean) : this(quizId, at, results, setup.target, setup.obscure, setup.clues, setup.potato, setup.hard, team, firstToIt, drawn)

        val setup get() = Setup(target, obscure, clues, potato, hard)

        /** In company, hot potato only lasts as long as the others do, so just the games played alone compare. In first to it, the others take answers away. */
        val compares get() = !firstToIt && (!potato || results.size == 1)

        val records get() = results.mapNotNull { result -> result.name?.let { Record(it, result.score, result.millis, team != null) } }

        /** Everyone who took part. */
        val people get() = team ?: results.mapNotNull { it.name }
    }

    /** Someone who has been removed has no name, but still counts as an opponent. */
    @Serializable
    private data class Result(val name: String?, val score: Int, val millis: Long)

    private val rounds: MutableList<Round> = (load() ?: oldBests?.let(::fromBests)).orEmpty().toMutableList()
    private val quizScores = mutableMapOf<Pair<String, Setup>, QuizScores>()

    /** Everyone who has played, alone or in a team, the most recent first. */
    var names: List<String> = findNames()
        private set

    /** Everyone who has played, those with the most wins first. Playing alone isn't a race. */
    var standings: List<Standing> = findStandings()
        private set

    /** Each [setup] is kept apart. */
    fun of(quizId: String, setup: Setup = Setup()) = quizScores.getOrPut(quizId to setup) {
        val played = rounds.filter { it.quizId == quizId && it.setup == setup && it.compares }
            .flatMap { round -> round.records.map { round to it } }
        val byPerson = played.groupBy { (_, record) -> record.name.lowercase() }
        val bests = played.map { it.second }.filter { it.score > 0 }.sortedWith(BEST_FIRST).distinctBy { it.name.lowercase() }
        QuizScores(
            bests = bests,
            // Before v0.3.0 only the best was kept, with no date, so whether it was the first isn't known.
            firsts = byPerson.values.map { it.first() }.filter { (round, _) -> round.at != null }.map { it.second }.sortedWith(BEST_FIRST),
            tries = bests.associate { it.name to byPerson.getValue(it.name.lowercase()).size },
        )
    }

    fun bests(quizId: String, setup: Setup = Setup()) = of(quizId, setup).bests

    /** Everything [name] has scored in, alone or in a team, starting with what they played last. */
    fun personal(name: String): List<PersonalScores> =
        rounds.asReversed().filter { round -> round.quizId != null && round.compares && (round.people + round.records.map { it.name }).any { samePerson(it, name) } }
            .groupBy { it.quizId!! to it.setup }
            .map { (key, played) ->
                val (own, teams) = played.flatMap { it.records }.partition { samePerson(it.name, name) }
                val best = own.filter { it.score > 0 }.sortedWith(BEST_FIRST).firstOrNull()
                val teamBests = teams.filter { it.team }.sortedWith(BEST_FIRST).distinctBy { it.name.lowercase() }
                PersonalScores(key.first, key.second, best, own.size, teamBests)
            }
            .filter { it.own != null || it.teams.isNotEmpty() }

    /** The quizzes that anyone in [people] has played, however it was set up. A team's count for all its members. */
    fun playedBy(people: List<String>): Set<String> =
        rounds.filter { round -> (round.people + round.records.map { it.name }).any { played -> people.any { samePerson(it, played) } } }
            .mapNotNull { it.quizId }.toSet()

    /** Saves a round, given the winner first, and who was in the [team] if it was one. Returns true if that's a new best. A round where nobody scored isn't kept. */
    fun add(quizId: String, results: List<Record>, setup: Setup = Setup(), team: Team? = null, firstToIt: Boolean = false, drawn: Boolean = false): Boolean {
        val winner = results.firstOrNull()?.takeIf { it.score > 0 } ?: return false
        val round = Round(quizId, System.currentTimeMillis(), results.map { Result(it.name, it.score, it.millis) }, setup, team?.members, firstToIt, drawn)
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

    /** For quizzes that have changed from the whole list to a draw: a score out of the whole list could never be beaten. */
    fun dropWholeList(quizIds: Set<String>) {
        fun old(round: Round) = round.quizId in quizIds && !round.drawn
        if (rounds.none(::old)) return
        rounds.replaceAll { if (old(it)) it.copy(quizId = null) else it }
        save()
    }

    /** Also for forgetting a team. */
    fun forgetPerson(name: String) {
        val left = rounds.map { round ->
            round.copy(
                results = round.results.map { if (it.name != null && samePerson(it.name, name)) it.copy(name = null) else it },
                team = round.team?.filterNot { samePerson(it, name) },
            )
        }
        if (left == rounds) return
        rounds.clear()
        rounds += left
        save()
    }

    private fun findNames() = rounds.asReversed().flatMap { it.people }.distinctBy { it.lowercase() }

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
        val BEST_FIRST = compareByDescending<Record> { it.score }.thenBy { it.millis }
        val ROUNDS = ListSerializer(Round.serializer())
        val BESTS = MapSerializer(String.serializer(), Record.serializer())
    }
}
