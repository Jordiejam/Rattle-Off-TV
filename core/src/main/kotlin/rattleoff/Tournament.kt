package rattleoff

import kotlin.math.roundToInt
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class Stage {
    @SerialName("setup") SETUP,
    @SerialName("veto") VETO,
    @SerialName("pick") PICK,

    /** Working through the line-up. The standings show between quizzes. */
    @SerialName("play") PLAY,
    @SerialName("over") OVER,
}

@Serializable
enum class Points {
    /** Set points for each finishing place, so every quiz counts the same. */
    @SerialName("place") PLACE,

    /** Out of 100: how much of the quiz they got, or in hot potato, how close they came to the best score. */
    @SerialName("share") SHARE,
}

/** [each] is how many quizzes everyone picks. */
@Serializable
data class TournamentRules(val each: Int = 1, val points: Points = Points.PLACE)

/** A subcategory, or the quizzes in a category that have none. */
@Serializable
data class Group(val category: String, val subcategory: String? = null)

val LibraryQuiz.group get() = Group(quiz.category, subcategory)

/** Someone's score in one quiz, out of [most]. */
class Result(val name: String, val score: Int, val most: Int)

/**
 * Everyone vetoes a subcategory, then picks quizzes from the rest, which are played in a random order for points.
 * People are known by name, so whoever drops out keeps their points and can come back to them.
 */
class Tournament(rules: TournamentRules) {
    class Entrant(val name: String, val colour: Int) {
        var veto: Group? = null
            internal set
        var total = 0
            internal set
        var wins = 0
            internal set
    }

    class Pick(val by: String, val quiz: LibraryQuiz, val potato: Boolean) {
        /** Who came first. Null until it has been played, or if nobody scored. */
        var winner: String? = null
            internal set
        var isPlayed = false
            internal set
    }

    var stage = Stage.SETUP
        private set
    var rules = rules.tidied()
        private set
    private val entered = mutableListOf<Entrant>()

    /** In the order they were made until everyone has finished picking, then in the order they'll be played. */
    var picks: List<Pick> = emptyList()
        private set

    /** What each person got in the quiz just played. */
    var earned: Map<String, Int> = emptyMap()
        private set

    /** Whoever has the most points is first, and between equals, whoever has won more quizzes. */
    val standings: List<Entrant> get() = entered.sortedWith(compareByDescending<Entrant> { it.total }.thenByDescending { it.wins })
    val next: Pick? get() = if (stage == Stage.PLAY) picks.firstOrNull { !it.isPlayed } else null

    /** People who can't be told apart share a place. */
    fun placeOf(entrant: Entrant) = 1 + entered.count { it.total > entrant.total || (it.total == entrant.total && it.wins > entrant.wins) }

    fun find(name: String) = entered.find { samePerson(it.name, name) }

    fun picksBy(name: String) = picks.filter { samePerson(it.by, name) }

    /** Whether they've done their part of the current stage. */
    fun isReady(entrant: Entrant) = when (stage) {
        Stage.VETO -> entrant.veto != null
        Stage.PICK -> picksBy(entrant.name).size >= rules.each
        else -> true
    }

    fun change(rules: TournamentRules) {
        if (stage == Stage.SETUP) this.rules = rules.tidied()
    }

    /** Anyone can join at any point, though it may be too late for them to pick. */
    fun enter(player: Player) {
        if (stage != Stage.SETUP && stage != Stage.OVER && find(player.name) == null) entered += Entrant(player.name, player.colour)
    }

    /** Moves on, without waiting for anyone who hasn't finished. */
    fun advance(present: List<Player>) {
        when (stage) {
            Stage.SETUP -> if (present.size >= FEWEST) {
                stage = Stage.VETO
                present.forEach(::enter)
            }
            Stage.VETO -> stage = Stage.PICK
            Stage.PICK -> if (picks.isNotEmpty()) {
                stage = Stage.PLAY
                picks = picks.shuffled()
            }
            else -> Unit
        }
    }

    /** They can change their mind until the last person has chosen. */
    fun veto(player: Player, group: Group) {
        val entrant = find(player.name) ?: return
        if (stage != Stage.VETO || entered.any { it !== entrant && it.veto == group }) return
        entrant.veto = group
        advanceIfReady()
    }

    /** Picking the same one again takes it back, or changes whether it's hot potato. */
    fun pick(player: Player, quiz: LibraryQuiz, potato: Boolean) {
        val entrant = find(player.name) ?: return
        if (stage != Stage.PICK || entered.any { it.veto == quiz.group } || (potato && quiz.quiz.targets.isEmpty())) return
        val before = picks.find { it.quiz === quiz }
        if (before != null && !samePerson(before.by, player.name)) return
        val others = picks.filter { it !== before }
        if (before == null && isReady(entrant)) return
        picks = if (before?.potato == potato) others else others + Pick(entrant.name, quiz, potato)
        advanceIfReady()
    }

    private fun advanceIfReady() {
        if (entered.all(::isReady)) advance(emptyList())
    }

    /** Gives out points for the quiz just played, with the winner first in [results]. */
    fun score(results: List<Result>) {
        val pick = next ?: return
        pick.isPlayed = true
        pick.winner = results.firstOrNull()?.takeIf { it.score > 0 }?.name
        earned = results.withIndex().associate { (index, result) -> result.name to pointsFor(index, result) }
        for ((name, points) in earned) find(name)?.let { it.total += points }
        pick.winner?.let(::find)?.let { it.wins++ }
    }

    private fun pointsFor(index: Int, result: Result) = when {
        result.score <= 0 -> 0
        rules.points == Points.PLACE -> FOR_PLACE.getOrElse(index) { FOR_PLACE.last() }
        else -> (100.0 * result.score / result.most).roundToInt()
    }

    fun finishIfPlayed() {
        if (stage == Stage.PLAY && next == null) stage = Stage.OVER
    }

    /** The library no longer has this quiz as it was, unless it's now [movedTo] another pack. */
    fun retire(quizId: String, movedTo: LibraryQuiz?) {
        picks = picks.mapNotNull { pick ->
            if (pick.isPlayed || pick.quiz.id != quizId) pick else movedTo?.let { Pick(pick.by, it, pick.potato) }
        }
    }

    companion object {
        const val FEWEST = 2
        const val MOST_EACH = 3
        val FOR_PLACE = listOf(10, 8, 6, 5, 4, 3, 2, 1)

        private fun TournamentRules.tidied() = copy(each = each.coerceIn(1, MOST_EACH))
    }
}
