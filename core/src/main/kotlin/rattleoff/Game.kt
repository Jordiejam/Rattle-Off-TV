package rattleoff

import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class Phase {
    @SerialName("lobby") LOBBY,
    @SerialName("countdown") COUNTDOWN,
    @SerialName("playing") PLAYING,

    /** A moment to see how a prompt went, before an unlimited run goes on to the next. */
    @SerialName("between") BETWEEN,
    @SerialName("finished") FINISHED,
}

@Serializable
enum class Outcome {
    @SerialName("found") FOUND,
    @SerialName("already") ALREADY,
    @SerialName("miss") MISS,

    /** On the list, but not the answer to the clue they picked. */
    @SerialName("wrong") WRONG,

    /** On the list, but too well known for obscure mode. */
    @SerialName("known") KNOWN,

    /** They've named it in an earlier round, and are playing alone with no repeats on. */
    @SerialName("used") USED,
}

/** [note] says why, if there's more to it than the outcome. */
class GuessResult(val outcome: Outcome, val slots: Set<Int> = emptySet(), val note: String? = null)

/** What kind of contest a round is. */
@Serializable
enum class Way {
    /** Everyone fills in a board of their own. */
    @SerialName("usual") USUAL,
    @SerialName("potato") POTATO,

    /** They share one board, and an answer is gone once someone has got it. With a target, everyone still has to name that many. */
    @SerialName("firstToIt") FIRST_TO_IT,
}

/** How a quiz is to be played. [target] is how many to name, or null for all of them. In hot [potato], neither that nor [timed] matters. [hard] is for prompts that are dealt. [firstToIt] needs company, so it's turned off for anyone who starts alone, and means nothing in hot [potato]. [unlimited] goes from one prompt to the next by itself, but not in hot potato. */
@Serializable
data class Options(val target: Int?, val timed: Boolean, val obscure: Boolean = false, val clues: Boolean = true, val potato: Boolean = false, val hard: Boolean = false, val firstToIt: Boolean = false, val unlimited: Boolean = false) {
    /** What scores are kept under. Whether it's timed doesn't matter, as only timed rounds are scored. */
    val setup get() = Setup(target.takeUnless { potato }, obscure, clues, potato, hard)

    val way get() = if (potato) Way.POTATO else if (firstToIt) Way.FIRST_TO_IT else Way.USUAL
}

/** Whether someone's [used] answers at a quiz are [barred], and how many there are. */
@Serializable
data class Repeats(val barred: Boolean, val used: Int)

/** Naming a few from a long list isn't timed unless someone asks for it. */
fun Quiz.usualOptions() = Options(targets.firstOrNull(), timed = targets.isEmpty(), firstToIt = true)

/** Points in a tournament need everyone to have had the same time. */
fun Quiz.tournamentOptions(way: Way) = usualOptions().copy(timed = true, potato = way == Way.POTATO, firstToIt = way == Way.FIRST_TO_IT)

/** Every answer gets the same time, however many are wanted. */
fun Quiz.secondsFor(target: Int?) = if (target == null) seconds else seconds * target / targets.first()

fun Quiz.allows(options: Options) =
    (if (targets.isEmpty()) options.target == null else options.target in targets) &&
        (hasObscure || !options.obscure) && (hasClues || options.clues) && (targets.isNotEmpty() || !options.potato)

/** What a tournament offers. Hot potato already stops anyone repeating an answer from a long list. */
val Quiz.ways get() = listOf(Way.USUAL, if (targets.isEmpty()) Way.FIRST_TO_IT else Way.POTATO)

/** Someone on a phone, and their progress in the current round. */
class Player(val id: Int, val name: String, val colour: Int) {
    /** Private to this player's phone. It lets them back in after a dropped connection. */
    val token: String = UUID.randomUUID().toString()

    /** Open connections. The same phone can briefly have two while it reconnects. */
    var connections = 0
    val connected get() = connections > 0

    private val foundAt = mutableMapOf<Int, Long>()
    /** In the order they were named. */
    val found: Set<Int> get() = foundAt.keys
    val score get() = foundAt.size

    /** When the latest answer went in, which settles ties: the first to reach a score is ahead. */
    val lastFoundAt get() = foundAt.values.maxOrNull() ?: 0

    var done = false
        private set

    /** They've voted to end the round. They can still play until everyone else agrees. */
    var givingUp = false

    /** Nobody can catch them, so what's left is for the others. */
    var hasWon = false
        private set

    /** What they can't name this round, having used it before. */
    var barred: Set<Int> = emptySet()
        private set

    fun startRound(barred: Set<Int>) {
        this.barred = barred
        foundAt.clear()
        done = false
        givingUp = false
        hasWon = false
    }

    fun fill(slots: Set<Int>, millis: Long, total: Int) {
        slots.forEach { foundAt.putIfAbsent(it, millis) }
        if (score == total) done = true
    }

    fun lockIn() {
        hasWon = true
        done = true
    }
}

/** Prompts played one after another without going back to the lobby. */
class Run {
    /** Counts every prompt, so that a late press can't skip the one after. */
    var prompt = 1
        private set

    /** A prompt that was played to the end, and the name of whoever won it. Alone, that takes getting everything asked for. */
    class Played(val title: String, val winner: String?)

    val played = mutableListOf<Played>()
    var skipped = 0
        private set

    /** How many answers were given in the prompts that were [played]. */
    var named = 0
        private set

    /** Goes by name, as anyone who drops out and comes back is a new player. */
    fun winsOf(player: Player) = played.count { it.winner == player.name }

    /** [ranked] has the best first. */
    fun finishPrompt(title: String, ranked: List<Player>, target: Int) {
        named += ranked.sumOf { it.score }
        val best = ranked.first()
        played += Played(title, best.name.takeIf { best.score >= if (ranked.size == 1) target else 1 })
    }

    fun skip() {
        skipped++
    }

    fun moveOn() {
        prompt++
    }
}

/** Why someone couldn't join. */
@Serializable
enum class Refusal {
    /** Someone else is playing under that name, or it's taken by someone a new team can't share it with. */
    @SerialName("taken") TAKEN,

    /** A team shares one phone, so it can't join anyone else. */
    @SerialName("teamsPlayAlone") TEAMS_PLAY_ALONE,

    /** They'd be interrupting a team's round. */
    @SerialName("teamPlaying") TEAM_PLAYING,
}

/**
 * The rules. One round at a time: lobby, countdown, playing, finished.
 * Solo is simply a round with one player. Not thread-safe; [GameServer] takes turns.
 */
class Game(private val scores: Scores, private val usedAnswers: UsedAnswers, private val teams: Teams, private val clock: () -> Long) {
    private val everyone = mutableListOf<Player>()
    private var nextId = 1

    var phase = Phase.LOBBY
        private set
    var selected: LibraryQuiz? = null
        private set
    var options = Options(target = null, timed = true)
        private set

    /** Whether it's first to it whenever there's company, as a round played alone turns that off in [options]. */
    private var firstToItInCompany = false
    var timedOut = false
        private set
    var isNewRecord = false
        private set

    /** When the countdown or round ends. Null when nothing is being timed. */
    var deadline: Long? = null
        private set

    /** The current or last round, if it's hot potato. */
    var potato: HotPotato? = null
        private set

    /** The current or last round, if it's part of an unlimited run. */
    var run: Run? = null
        private set

    /** While there is one, it decides which quizzes are played. */
    var tournament: Tournament? = null
        private set

    /** What to find this round, by blank: all of the selected quiz, or what was drawn from it. Empty until there's a draw. */
    var asked: List<Slot> = emptyList()
        private set

    /** Where each of [asked] is in the quiz. */
    private var drawn: List<Int> = emptyList()

    /** What's still to come from each quiz with a draw, so that nothing repeats until it has all been seen. */
    private val decks = mutableMapOf<LibraryQuiz, List<Int>>()

    /** The round's quiz has since gone or changed, so its scores wouldn't compare and it can't be played again. */
    private var isRetired = false

    private var startedAt = 0L
    private var potatoesStarted = 0

    /** Mid-round, dropped players keep their place. In the lobby only those present count. */
    val players: List<Player> get() = if (phase == Phase.LOBBY) everyone.filter { it.connected } else everyone

    /** The best first. During hot potato they stay in the order they take turns. */
    val ranked: List<Player> get() {
        if (runIsOver) return players.sortedByDescending(::scoreOf)
        val potato = potato ?: return players.sortedWith(compareByDescending<Player> { it.score }.thenBy { it.lastFoundAt })
        return if (phase == Phase.FINISHED) (potato.ranked + players).distinct() else players
    }

    /** Every answer that someone has got this round. */
    val taken: Set<Int> get() = takenInOrder

    private val takenInOrder = linkedSetOf<Int>()

    /** Nobody can get any more, even if they still want some. */
    private val allGone get() = asked.indices.all { it in taken || (options.obscure && asked[it].known) }

    private val runIsOver get() = run != null && phase == Phase.FINISHED

    /** At the end of an unlimited run, that's how many prompts they won. */
    fun scoreOf(player: Player) = if (runIsOver) run!!.winsOf(player) else potato?.points(player) ?: player.score

    fun isDone(player: Player) = potato?.let { !it.isIn(player) } ?: player.done

    /** The longest-standing player who is still connected gets the controls. */
    val host: Player? get() = everyone.firstOrNull { it.connected }

    /** How everyone has done at the selected quiz, played this way. */
    val quizScores: QuizScores? get() = selected?.let { scores.of(it.id, options.setup) }
    val bests: List<Record> get() = quizScores?.bests.orEmpty()

    /** The quizzes that anyone here has played before, for picking the next one. */
    val played: Set<String> get() = if (phase == Phase.LOBBY) scores.playedBy(players.map { it.name }) else emptySet()

    val remaining: Long? get() = deadline?.let { (it - clock()).coerceAtLeast(0) }

    /**
     * Lets someone in, or back in if their [token] is known or they give the name of someone who has dropped out.
     * Joining mid-round is fine, unless a team is playing. Returns null if there's a [refusal].
     */
    fun join(name: String, token: String?): Player? {
        if (refusal(name, token) != null) return null
        val cleanName = tidy(name).ifEmpty { "Player" }
        val player = returning(cleanName, token) ?: Player(nextId++, usualSpelling(cleanName), tournament?.find(cleanName)?.colour ?: rarestColour()).also { everyone += it }
        player.connections++
        tournament?.enter(player)
        return player
    }

    private fun returning(cleanName: String, token: String?) = everyone.find { it.token == token } ?: everyone.find { samePerson(it.name, cleanName) }

    /** Why someone can't join, or null if they can. */
    fun refusal(name: String, token: String?): Refusal? {
        val cleanName = tidy(name).ifEmpty { "Player" }
        val returning = returning(cleanName, token)
        val others = everyone.filter { it !== returning }
        val inRound = phase != Phase.LOBBY && phase != Phase.FINISHED
        return when {
            returning != null && returning.connected && returning.token != token -> Refusal.TAKEN
            teams.find(returning?.name ?: cleanName) != null ->
                Refusal.TEAMS_PLAY_ALONE.takeIf { tournament != null || others.any { it.connected || inRound } }
            inRound && others.any { teamOf(it) != null } -> Refusal.TEAM_PLAYING
            else -> null
        }
    }

    private fun tidy(name: String) = name.trim().take(MAX_NAME).trim()

    /** Everyone this TV knows by name, whether or not they've played yet. */
    val people: List<String> get() = (scores.names + teams.all.flatMap { it.members }).distinctBy { it.lowercase() }

    /** Sets up a team, whose members can be new. Returns false if it can't have that name, or needs more people. */
    fun makeTeam(name: String, members: List<String>): Boolean {
        val teamName = tidy(name)
        val team = members.map(::tidy).filter { it.isNotEmpty() && teams.find(it) == null }.map(::usualSpelling).distinctBy { it.lowercase() }
        val taken = people + team + teams.all.map { it.name } + everyone.map { it.name }
        if (teamName.isEmpty() || taken.any { samePerson(it, teamName) } || team.size !in Teams.FEWEST..Teams.MOST) return false
        teams.add(Team(teamName, team))
        return true
    }

    fun teamOf(player: Player) = teams.find(player.name)

    /** Someone has joined a team that's here. Nothing can start until one or the other leaves. */
    val teamHasCompany: Boolean get() {
        val here = everyone.filter { it.connected }
        return here.size > 1 && here.any { teamOf(it) != null }
    }

    private fun usualSpelling(name: String) = (people + teams.all.map { it.name }).find { samePerson(it, name) } ?: name

    /** Two people only share a colour once they've all been taken. */
    private fun rarestColour() = (0 until COLOURS).minBy { colour -> everyone.count { it.colour == colour } }

    /** Tournament points for the round just played. */
    fun earnedBy(player: Player) = if (phase == Phase.FINISHED) tournament?.earned?.get(player.name) else null

    /** The selected quiz's answers that [player] has used before, if they can't repeat them. */
    private fun barredFor(player: Player): Set<Int> {
        val quiz = selected?.takeIf { it.quiz.targets.isNotEmpty() && usedAnswers.noRepeats(player.name) } ?: return emptySet()
        val used = usedAnswers.used(player.name, quiz.id)
        return if (used.isEmpty()) emptySet() else quiz.quiz.slots.indices.filter { quiz.nameOf(it) in used }.toSet()
    }

    /** From the next round on. */
    fun setNoRepeats(player: Player, on: Boolean) = usedAnswers.setNoRepeats(player.name, on)

    fun resetUsed(player: Player) {
        selected?.let { usedAnswers.reset(player.name, it.id) }
    }

    /** Null when it makes no difference: in company, in hot potato, or when the selected quiz wants every answer. */
    fun repeatsFor(player: Player): Repeats? = selected?.takeIf { it.quiz.targets.isNotEmpty() && players.size == 1 && !options.potato }?.let {
        Repeats(barred = usedAnswers.noRepeats(player.name), used = usedAnswers.used(player.name, it.id).size)
    }

    fun leave(player: Player) {
        player.connections--
    }

    fun select(quiz: LibraryQuiz) {
        if (phase != Phase.LOBBY || tournament != null || selected?.id == quiz.id) return
        prepare(quiz, quiz.quiz.usualOptions())
    }

    private fun prepare(quiz: LibraryQuiz?, options: Options) {
        selected = quiz
        this.options = options
        firstToItInCompany = options.firstToIt
        clearDraw()
    }

    /** Puts a prompt that was dealt back, until the next round. */
    private fun undeal() {
        val quiz = selected?.takeIf { it.isDealt } ?: return
        selected = LibraryQuiz(quiz.dealer!!)
        clearDraw()
    }

    /** Opens the settings for a tournament, or changes them. */
    fun setUpTournament(rules: TournamentRules) {
        if (phase != Phase.LOBBY || teamHasCompany) return
        val current = tournament?.takeIf { it.stage != Stage.OVER }
        if (current == null) tournament = Tournament(rules) else current.change(rules)
    }

    /** Moves the tournament on [from] a stage, which stops a late press from skipping the one after. */
    fun advanceTournament(from: Stage) = inTournament { if (it.stage == from) it.advance(players) }

    fun veto(player: Player, group: Group) = inTournament { it.veto(player, group) }

    fun pick(player: Player, quiz: LibraryQuiz, way: Way) = inTournament { it.pick(player, quiz, way) }

    fun endTournament() {
        if (phase != Phase.LOBBY || tournament == null) return
        tournament = null
        prepare(null, options)
    }

    /** Between rounds, makes a change and then gets the next quiz ready. */
    private fun inTournament(change: (Tournament) -> Unit) {
        val tournament = tournament ?: return
        if (phase != Phase.LOBBY) return
        change(tournament)
        tournament.finishIfPlayed()
        val pick = tournament.next ?: return
        if (selected?.id != pick.quiz.id || options.way != pick.way) prepare(pick.quiz, pick.quiz.quiz.tournamentOptions(pick.way))
    }

    private fun clearDraw() {
        asked = selected?.quiz?.takeIf { it.draw == null }?.slots.orEmpty()
        drawn = asked.indices.toList()
    }

    private fun drawFrom(quiz: LibraryQuiz) {
        val count = quiz.quiz.draw ?: return
        val left = decks[quiz].orEmpty()
        val shuffled = quiz.quiz.slots.indices.shuffled()
        drawn = (left + (shuffled - left.toSet())).take(count)
        decks[quiz] = if (left.size > count) left.drop(count) else shuffled - drawn.toSet()
        asked = drawn.map { quiz.quiz.slots[it] }
    }

    fun choose(options: Options) {
        if (phase != Phase.LOBBY || tournament != null || selected?.allows(options) != true) return
        this.options = options
        firstToItInCompany = options.firstToIt
    }

    /** The library no longer has this quiz as it was. If it's the same quiz [movedTo] another pack, a round of it carries on as that. */
    fun retire(quizId: String, movedTo: LibraryQuiz?) {
        tournament?.retire(quizId, movedTo)
        if (selected?.id == quizId) retireSelected(movedTo)
        inTournament { }
    }

    private fun retireSelected(movedTo: LibraryQuiz?) {
        when {
            phase == Phase.LOBBY -> selected = null
            movedTo != null -> selected = movedTo
            else -> isRetired = true
        }
    }

    /** Starts a round, or another of the same. If the quiz is one that's dealt, each has its own prompt. */
    fun start() {
        if (phase != Phase.LOBBY && phase != Phase.FINISHED) return
        if (teamHasCompany) return
        // The next quiz is only known once they're back at the standings.
        if (tournament != null && (phase == Phase.FINISHED || tournament?.next == null)) return
        if (isRetired) return backToLobby()
        if (selected == null || everyone.none { it.connected }) return
        run = if (options.unlimited && !options.potato && selected!!.dealer != null) Run() else null
        setUpRound()
        phase = Phase.COUNTDOWN
        deadline = clock() + COUNTDOWN_MILLIS
    }

    private fun setUpRound() {
        everyone.removeAll { !it.connected }
        options = options.copy(firstToIt = firstToItInCompany && everyone.size > 1 && !options.potato)
        if (selected!!.dealer != null) {
            selected = selected!!.deal(options, sharing = if (options.firstToIt) everyone.size else 1)
            clearDraw()
        }
        takenInOrder.clear()
        everyone.forEach { it.startRound(barredFor(it)) }
        drawFrom(selected!!)
        potato = if (options.potato) HotPotato(startingWith(potatoesStarted++), selected!!.quiz.slots, options.obscure) else null
        timedOut = false
        isNewRecord = false
    }

    private fun play(from: Long) {
        phase = Phase.PLAYING
        startedAt = from
        deadline = potato?.let { from + it.turnMillis } ?: if (options.timed) from + selected!!.quiz.secondsFor(options.target) * 1000L else null
    }

    /** Leaves out the countdown, as phones would put their keyboards away for it. */
    private fun nextPrompt() {
        // With nobody left, it would go on for ever.
        if (everyone.none { it.connected }) return endRun()
        run!!.moveOn()
        setUpRound()
        play(from = clock())
    }

    /** Gives up on an unlimited run's [prompt] for everyone, or cuts short the wait after it. */
    fun skip(prompt: Int) {
        val run = run?.takeIf { it.prompt == prompt } ?: return
        if (phase == Phase.PLAYING) {
            run.skip()
            rememberUsed()
        } else if (phase != Phase.BETWEEN) return
        nextPrompt()
    }

    /** A prompt that was cut short doesn't count. */
    private fun endRun() {
        if (phase == Phase.PLAYING) rememberUsed()
        phase = Phase.FINISHED
        deadline = null
        timedOut = false
        isNewRecord = false
    }

    /** Someone else goes first each time. */
    private fun startingWith(first: Int) = everyone.indices.map { everyone[(first + it) % everyone.size] }

    /** Moves on if the current deadline has passed. */
    fun tick() {
        val due = deadline ?: return
        if (clock() < due) return
        if (phase == Phase.COUNTDOWN) {
            play(from = due)
        } else if (phase == Phase.BETWEEN) {
            nextPrompt()
        } else if (potato != null) {
            potato!!.loseLife()
            timedOut = potato!!.isOver
            nextTurn(potato!!)
        } else {
            timedOut = true
            finish()
        }
    }

    /** [clue] is the blank they're answering, in a quiz where they pick one. */
    fun guess(player: Player, text: String, entry: Entry, clue: Int? = null): GuessResult {
        tick()
        val quiz = selected
        if (phase != Phase.PLAYING || quiz == null || isDone(player)) return GuessResult(Outcome.MISS)
        potato?.let { return guessInTurn(it, player, quiz, text, entry) }
        if (quiz.quiz.pickClue) return guessForClue(player, quiz, text, entry, clue)
        val barred = if (everyone.size == 1) player.barred else emptySet()
        val gone = goneFor(player)
        return judge(blanksFor(quiz, text, entry, gone), gone, barred) { fresh ->
            fill(player, fresh, options.target ?: asked.size)
            finishIfEveryoneIsDone()
        }.creditedFor(player).explained(quiz, text, entry)
    }

    private fun fill(player: Player, fresh: Set<Int>, total: Int) {
        player.fill(fresh, clock() - startedAt, total)
        takenInOrder += fresh
    }

    /** What [player] can't get any more. */
    private fun goneFor(player: Player) = if (options.firstToIt) taken else player.found

    /** Says who beat [player] to an answer, if someone did. */
    private fun GuessResult.creditedFor(player: Player): GuessResult {
        if (outcome != Outcome.ALREADY || slots.any { it in player.found }) return this
        return GuessResult(outcome, slots, note = "${everyone.first { slots.first() in it.found }.name} got that first")
    }

    /** What to make of a guess that names [slots]. Those not [taken] yet go to [accept], unless they don't count. */
    private fun judge(slots: Set<Int>, taken: Set<Int>, barred: Set<Int> = emptySet(), accept: (Set<Int>) -> Unit): GuessResult {
        val fresh = slots - taken
        return when {
            slots.isEmpty() -> GuessResult(Outcome.MISS)
            fresh.isEmpty() -> GuessResult(Outcome.ALREADY, slots)
            options.obscure && fresh.any { asked[it].known } -> GuessResult(Outcome.KNOWN, slots)
            fresh.any { it in barred } -> GuessResult(Outcome.USED, slots)
            else -> GuessResult(Outcome.FOUND, fresh).also { accept(fresh) }
        }
    }

    /** The blanks that a guess names. Answers that weren't drawn count as found, so that typing a shorter one isn't held up by them. */
    private fun blanksFor(quiz: LibraryQuiz, text: String, entry: Entry, found: Set<Int>): Set<Int> {
        if (quiz.quiz.draw == null) return quiz.matcher.match(text, entry, found)
        val wanted = drawn.filterIndexed { blank, _ -> blank !in found }
        val slots = quiz.matcher.match(text, entry, quiz.quiz.slots.indices.toSet() - wanted.toSet())
        return drawn.indices.filter { drawn[it] in slots }.toSet()
    }

    /** Only takes answers sent with enter, or one would go in while they were still making up their mind. */
    private fun guessForClue(player: Player, quiz: LibraryQuiz, text: String, entry: Entry, clue: Int?): GuessResult {
        if (entry != Entry.ENTER || clue == null || clue !in drawn.indices) return GuessResult(Outcome.MISS)
        val slots = quiz.matcher.match(text, entry, emptySet())
        return when {
            clue in goneFor(player) -> GuessResult(Outcome.ALREADY, setOf(clue)).creditedFor(player)
            drawn[clue] in slots -> {
                fill(player, setOf(clue), asked.size)
                finishIfEveryoneIsDone()
                GuessResult(Outcome.FOUND, setOf(clue))
            }
            // Without the slots, which would give away the clues it does answer.
            else -> GuessResult(if (slots.isEmpty()) Outcome.MISS else Outcome.WRONG)
        }
    }

    private fun guessInTurn(potato: HotPotato, player: Player, quiz: LibraryQuiz, text: String, entry: Entry): GuessResult {
        if (player !== potato.holder) return GuessResult(Outcome.MISS)
        return judge(quiz.matcher.match(text, entry, potato.said), taken = potato.said) { fresh ->
            fill(player, fresh, asked.size)
            potato.answer(fresh)
            nextTurn(potato)
        }.explained(quiz, text, entry)
    }

    /** Says what was wrong with something they meant as an answer, if that's known. */
    private fun GuessResult.explained(quiz: LibraryQuiz, text: String, entry: Entry): GuessResult {
        if (outcome != Outcome.MISS || entry != Entry.ENTER) return this
        return GuessResult(Outcome.WRONG, note = quiz.matcher.whyNot(text) ?: return this)
    }

    private fun nextTurn(potato: HotPotato) {
        if (potato.isOver) finish() else deadline = clock() + potato.turnMillis
    }

    /** A vote to end the round, which can be taken back. In hot potato, it drops them out. */
    fun giveUp(player: Player, on: Boolean = true) {
        if (phase != Phase.PLAYING) return
        potato?.let {
            if (!on) return
            val turn = it.turn
            it.drop(player)
            if (it.isOver) finish() else if (it.turn != turn) nextTurn(it)
            return
        }
        player.givingUp = on
        finishIfEveryoneIsDone()
    }

    /** The host calling time early. */
    fun end() {
        when (phase) {
            Phase.COUNTDOWN -> backToLobby()
            Phase.PLAYING -> if (run != null) endRun() else finish()
            Phase.BETWEEN -> endRun()
            else -> Unit
        }
    }

    fun backToLobby() {
        if (phase == Phase.PLAYING || phase == Phase.BETWEEN) return
        phase = Phase.LOBBY
        options = options.copy(firstToIt = firstToItInCompany)
        potato = null
        run = null
        deadline = null
        if (isRetired) selected = null
        isRetired = false
        undeal()
        clearDraw()
        inTournament { }
    }

    /** Dropped players still count: a locked phone shouldn't end the round for its owner. */
    private fun finishIfEveryoneIsDone() {
        // With a target, everyone gets to finish their own.
        if (options.firstToIt && options.target == null) lockInWinner()
        // Once someone has won, one person can't race alone for what's left.
        val isDecided = everyone.any { it.hasWon } && everyone.count { !it.done } <= 1
        if (everyone.all { it.done || it.givingUp } || isDecided || (options.firstToIt && allGone)) finish()
    }

    /** The leader stops once nobody else could even draw level with everything that's left. */
    private fun lockInWinner() {
        val leader = ranked.first()
        val left = asked.size - taken.size
        val mostByOthers = (everyone - leader).maxOf { if (it.done) it.score else it.score + left }
        if (!leader.done && leader.score > mostByOthers) leader.lockIn()
    }

    private fun teamPlaying() = everyone.singleOrNull()?.let(::teamOf)

    private fun finish() {
        phase = if (run != null) Phase.BETWEEN else Phase.FINISHED
        deadline = if (run != null) clock() + (if (timedOut) LONG_BREAK_MILLIS else BREAK_MILLIS) else null
        val quiz = selected!!
        run?.finishPrompt(quiz.quiz.title, ranked, options.target!!)
        // When people take answers from each other, nobody could get them all.
        val most = if (options.way == Way.USUAL) options.target ?: asked.size else scoreOf(ranked.first())
        tournament?.score(ranked.map { Result(it.name, scoreOf(it), most) })
        potato?.let { game ->
            if (isRetired) return
            val results = game.ranked.map { Record(it.name, game.points(it), it.lastFoundAt) }
            isNewRecord = scores.add(quiz.id, results, options.setup, teamPlaying(), drawn = quiz.quiz.draw != null)
            return
        }
        rememberUsed()
        // Taking your time isn't a contest, and wouldn't compare with a round against the clock.
        if (!options.timed || isRetired) return
        isNewRecord = scores.add(quiz.id, ranked.map { Record(it.name, it.score, it.lastFoundAt) }, options.setup, teamPlaying(), options.firstToIt, quiz.quiz.draw != null)
    }

    /** Only matters to someone playing alone. */
    private fun rememberUsed() {
        val quiz = selected?.takeIf { it.quiz.targets.isNotEmpty() } ?: return
        everyone.singleOrNull()?.let { player -> usedAnswers.add(player.name, quiz.id, player.found.map(quiz::nameOf)) }
    }

    companion object {
        /** How many the pages have to give out. */
        const val COLOURS = 8
        const val COUNTDOWN_MILLIS = 3_000L
        /** Between an unlimited run's prompts, with longer to look when time ran out. */
        const val BREAK_MILLIS = 3_000L
        const val LONG_BREAK_MILLIS = 5_000L
        const val MAX_NAME = 16
    }
}
