package rattleoff

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What the screens can ask for. */
@Serializable
sealed interface Request {
    @Serializable @SerialName("join")
    data class Join(
        val name: String,
        val token: String? = null,
        /** Makes a new team of them first, under that name. */
        val members: List<String>? = null,
    ) : Request

    /** Everything this player has scored in. */
    @Serializable @SerialName("myRecords")
    data object MyRecords : Request

    @Serializable @SerialName("guess")
    data class Guess(val text: String, val entry: Entry, val clue: Int? = null) : Request

    /** Votes to end the round, or takes that back. In hot potato, drops out. */
    @Serializable @SerialName("giveUp")
    data class GiveUp(val on: Boolean = true) : Request

    /** Whether answers this player has used before should be turned down, in quizzes with targets. */
    @Serializable @SerialName("noRepeats")
    data class NoRepeats(val on: Boolean) : Request

    /** Lets this player use all of the selected quiz's answers again. */
    @Serializable @SerialName("resetUsed")
    data object ResetUsed : Request

    /** Rules a subcategory out of the tournament. */
    @Serializable @SerialName("veto")
    data class Veto(val group: Group) : Request

    /** Puts a quiz in the tournament, or takes it back out. */
    @Serializable @SerialName("pick")
    data class Pick(val id: String, val way: Way = Way.USUAL) : Request

    /** These need the controls: the TV, or the host's phone. */
    @Serializable
    sealed interface Control : Request

    @Serializable @SerialName("select")
    data class Select(val id: String) : Control

    /** How to play the selected quiz. */
    @Serializable @SerialName("options")
    data class Choose(val options: Options) : Control

    @Serializable @SerialName("start")
    data object Start : Control

    /** Goes on to an unlimited run's next prompt, if it's still on this one. */
    @Serializable @SerialName("skip")
    data class Skip(val prompt: Int) : Control

    @Serializable @SerialName("end")
    data object End : Control

    @Serializable @SerialName("lobby")
    data object Lobby : Control

    /** Opens a tournament's settings, or changes them. */
    @Serializable @SerialName("tournament")
    data class SetUpTournament(val rules: TournamentRules = TournamentRules()) : Control

    /** Moves the tournament on, whether or not everyone has finished. */
    @Serializable @SerialName("advance")
    data class Advance(val from: Stage) : Control

    @Serializable @SerialName("endTournament")
    data object EndTournament : Control

    @Serializable @SerialName("sound")
    data class SetSound(val sound: SoundSettings) : Control

    @Serializable @SerialName("theme")
    data class PickTheme(val id: String) : Control

    /** Takes someone or a team off the leaderboard and the list of people who have played. */
    @Serializable @SerialName("forget")
    data class ForgetPerson(val name: String) : Control
}

/** What the screens are told. Answers are only ever sent to those allowed to see them. */
@Serializable
sealed interface Update {
    @Serializable @SerialName("joined")
    data class Joined(val id: Int, val token: String) : Update

    /** They couldn't join. */
    @Serializable @SerialName("refused")
    data class Refused(val name: String, val reason: Refusal) : Update

    /** Everyone who has played on this TV, [recent] with the latest first, and [standings] with the most wins first. */
    @Serializable @SerialName("people")
    data class People(val recent: List<String>, val standings: List<Standing>, val teams: List<Team>) : Update

    /** What this player asked for, starting with what they played last. */
    @Serializable @SerialName("myRecords")
    data class MyRecords(val records: List<RecordSummary>) : Update

    @Serializable @SerialName("library")
    data class Library(val quizzes: List<QuizSummary>, val additions: List<AdditionSummary>) : Update

    /** How every screen should look. */
    @Serializable @SerialName("sound")
    data class Sound(val sound: SoundSettings) : Update

    @Serializable @SerialName("theme")
    data class Theme(val id: String) : Update

    /** The selected quiz, with a blank for each answer to find: all of them, or as many as the [target]. */
    @Serializable @SerialName("quiz")
    data class QuizBoard(
        val title: String,
        val seconds: Int,
        val answerLabel: String,
        val hintLabel: String?,
        val source: String?,
        val map: QuizMap?,
        /** Whether it's a map that lights up the places to name, out of all those on it. */
        val lightsUp: Boolean,
        val target: Int?,
        /** In hot potato there are no blanks, as nobody knows how many will be named. */
        val potato: Boolean,
        val pickClue: Boolean,
        val slots: List<Blank>,
    ) : Update

    @Serializable @SerialName("guess")
    data class Guessed(val text: String, val entry: Entry, val outcome: Outcome, val answer: String?, val slots: Set<Int>, val clue: Int?, val note: String?) : Update

    @Serializable @SerialName("state")
    data class State(
        val phase: Phase,
        val remaining: Long?,
        val selected: String?,
        val options: Options,
        val players: List<PlayerSummary>,
        val hostId: Int?,
        /** Each person's best at the selected quiz, the highest first. */
        val bests: List<Record>,
        /** What each person got the first time they played it, the highest first. */
        val firsts: List<Record>,
        /** How many times each person in [bests] has played it. */
        val tries: Map<String, Int>,
        /** The quizzes that anyone here has played before. Only sent in the lobby. */
        val played: Set<String>,
        /** This player's own setting. Null on the TV, when there are others playing, and for quizzes without targets. */
        val repeats: Repeats?,
        val newRecord: Boolean,
        /** There's a team and someone else here, so nothing can start. */
        val teamHasCompany: Boolean,
        val timedOut: Boolean,
        /** The answers this screen may show so far, by blank. With a target, blanks fill up in the order things are named. In first to it, that's everything taken. */
        val found: Map<Int, String>,
        /** During a race, which players have filled each blank. Only the TV gets this, and never with the answer, except in first to it, where everyone sees both. */
        val claimed: Map<Int, List<Int>>,
        /** Every answer and who got it, once the round is over. With a target, only those that someone named. After an unlimited run, its prompts and who won them. */
        val reveal: List<Revealed>?,
        val potato: PotatoSummary?,
        val run: RunSummary?,
        val tournament: TournamentSummary?,
    ) : Update
}

@Serializable
data class QuizSummary(
    val id: String,
    val title: String,
    val category: String,
    val subcategory: String?,
    val difficulty: Difficulty,
    val seconds: Int,
    val total: Int,
    /** How long the list is that [total] are drawn from each round, or null if it's all of them. */
    val drawnFrom: Int?,
    val isMap: Boolean,
    val targets: List<Int>,
    val hasObscure: Boolean,
    val hasClues: Boolean,
    /** Whether it has a new prompt every round. */
    val isDealt: Boolean,
)

/** A pack or quiz someone added, so that it can be listed and deleted. */
@Serializable
data class AdditionSummary(val id: String, val title: String, val isPack: Boolean, val total: Int)

@Serializable
data class Blank(val hint: String?, val picture: String?, val x: Double?, val y: Double?, val shape: String?, val callout: Callout? = null)

@Serializable
data class PlayerSummary(val id: Int, val name: String, val colour: Int, val score: Int, val connected: Boolean, val done: Boolean,
    /** They've voted to end the round, but can still play. */
    val givingUp: Boolean,
    /** In first to it, nobody can catch them any more. */
    val hasWon: Boolean,
    /** Tournament points, once a round of one is over. */
    val earned: Int?,
    /** Who is in it, if this is a team. */
    val members: List<String>?,
)

@Serializable
data class TournamentSummary(
    val stage: Stage,
    val rules: TournamentRules,
    /** The leader first. */
    val entrants: List<EntrantSummary>,
    /** In the order they'll be played. Kept back until everyone has picked. */
    val lineup: List<PickSummary>,
    /** The quizzes that can't be picked again, by id. */
    val taken: Set<String>,
    /** This player's own picks, by id, with how each will be played. */
    val mine: Map<String, Way>,
)

/** [ready] is whether they've finished vetoing or picking, whichever is going on. */
@Serializable
data class EntrantSummary(val name: String, val colour: Int, val connected: Boolean, val place: Int, val total: Int, val wins: Int, val veto: Group?, val picked: Int, val ready: Boolean)

@Serializable
data class PickSummary(val title: String, val by: String, val way: Way, val played: Boolean, val winner: String?)

/** Someone's bests at a quiz played one way, out of [most], which is null in hot potato. */
@Serializable
data class RecordSummary(val title: String, val setup: Setup, val most: Int?, val own: Record?, val tries: Int, val teams: List<Record>)

/** How an unlimited run is going. */
@Serializable
data class RunSummary(val prompt: Int, val played: Int, val skipped: Int, val named: Int)

/** Everyone hears what's said in hot potato, so there's nothing here to hide. */
@Serializable
data class PotatoSummary(
    val turn: Int,
    val holder: Int,
    val next: Int?,
    /** How many each player has left. Anyone missing joined too late to play. */
    val lives: Map<Int, Int>,
    val saidCount: Int,
    /** The latest first. The TV only gets as many as could fit on it. */
    val said: List<String>,
)

@Serializable
data class Revealed(val answer: String, val foundBy: List<Int>,
    /** With its picture's data, ready to zoom out to. */
    val whole: WholePicture?,
)

fun LibraryQuiz.summary() = QuizSummary(id, quiz.title, quiz.category, subcategory, quiz.difficulty, quiz.seconds, quiz.draw ?: quiz.slots.size, quiz.draw?.let { quiz.slots.size }, quiz.map != null, quiz.targets, quiz.hasObscure || dealer != null, quiz.hasClues, dealer != null)

fun Addition.summary() = AdditionSummary(id, title, isPack, total = if (isPack) quizzes.size else quizzes.single().quiz.slots.size)

/** [asking] is what to name, if it has been dealt. */
fun Quiz.titleFor(setup: Setup, asking: String? = null): String {
    val obscure = if (setup.obscure) " obscure" else ""
    val name = if (setup.hard && asking == null) "$title, hard" else title
    return when {
        setup.potato -> "${if (setup.obscure) "Obscure hot" else "Hot"} potato: $name"
        setup.target == null -> name
        asking != null -> "Name ${setup.target}$obscure $asking"
        else -> "Name ${setup.target}$obscure: $name"
    }
}

/** The most anyone could score. Hot potato has no end. */
fun Quiz.mostFor(setup: Setup) = if (setup.potato) null else setup.target ?: draw ?: slots.size

/** [asked] is what to find, which is empty for a quiz with a draw until the round starts. */
fun LibraryQuiz.board(options: Options, asked: List<Slot>) = with(quiz) {
    val target = options.target.takeUnless { options.potato }
    val unknown = if (options.potato) 0 else target ?: draw?.takeIf { asked.isEmpty() }
    val blanks = if (unknown != null) List(unknown) { Blank(null, null, null, null, null) }
    else asked.map { Blank(it.hint.takeIf { options.clues }, it.picture?.let(Pictures::dataUrl), it.x, it.y, it.shape, it.callout) }
    Update.QuizBoard(
        title = titleFor(options.setup, asking),
        seconds = secondsFor(target),
        answerLabel = answerLabel,
        hintLabel = hintLabel.takeIf { target == null && options.clues },
        source = source,
        map = map,
        lightsUp = map != null && draw != null,
        target = target,
        potato = options.potato,
        pickClue = pickClue,
        slots = blanks,
    )
}

/** How many best scores the screens have room for. */
private const val MOST_BESTS = 8

/** Plenty to fill the TV's two lines. Phones can scroll, so they get everything. */
private const val MOST_SAID = 20

private fun Tournament.summary(viewer: Player?, present: List<Player>) = TournamentSummary(
    stage = stage,
    rules = rules,
    entrants = standings.map { entrant ->
        EntrantSummary(entrant.name, entrant.colour, present.any { it.connected && samePerson(it.name, entrant.name) }, placeOf(entrant), entrant.total, entrant.wins, entrant.veto, picksBy(entrant.name).size, isReady(entrant))
    },
    lineup = if (stage == Stage.PICK) emptyList() else picks.map { PickSummary(it.quiz.quiz.title, it.by, it.way, it.isPlayed, it.winner) },
    taken = if (stage == Stage.PICK) picks.map { it.quiz.id }.toSet() else emptySet(),
    mine = if (stage == Stage.PICK && viewer != null) picksBy(viewer.name).associate { it.quiz.id to it.way } else emptyMap(),
)

/** The game as seen by one [viewer], or by the TV when null. */
fun Game.stateFor(viewer: Player?): Update.State {
    val slots = asked
    val target = options.target
    val finders = { slot: Int -> players.filter { slot in it.found }.map { it.id } }
    val whoFilled = { blank: Int -> if (target == null) finders(blank) else players.filter { it.score > blank }.map { it.id } }
    // The TV shows answers live only when there's nobody else to copy them.
    val visible = viewer ?: players.singleOrNull()
    // Everything taken in first to it, by blank. With a target there's no blank for each answer, so they go in the order they're named.
    val sharedBlanks = if (target == null) taken.associateWith { it } else taken.withIndex().associate { (blank, slot) -> blank to slot }
    val potato = potato
    val inRound = phase == Phase.PLAYING || phase == Phase.BETWEEN || phase == Phase.FINISHED
    val shownBests = bests.take(MOST_BESTS)
    return Update.State(
        phase = phase,
        remaining = remaining,
        selected = selected?.id,
        options = options,
        players = ranked.map { PlayerSummary(it.id, it.name, it.colour, scoreOf(it), it.connected, isDone(it), it.givingUp && !it.done, it.hasWon, earnedBy(it), teamOf(it)?.members) },
        hostId = host?.id,
        bests = shownBests,
        firsts = quizScores?.firsts.orEmpty().take(MOST_BESTS),
        tries = quizScores?.tries.orEmpty().filterKeys { name -> shownBests.any { it.name == name } },
        played = played,
        repeats = viewer?.let(::repeatsFor),
        newRecord = isNewRecord,
        teamHasCompany = teamHasCompany,
        timedOut = (phase == Phase.BETWEEN || phase == Phase.FINISHED) && timedOut,
        found = if (!inRound || potato != null) emptyMap()
        else if (options.firstToIt) sharedBlanks.mapValues { (_, slot) -> slots[slot].answer }
        else if (visible == null) emptyMap()
        else if (target == null) visible.found.associateWith { slots[it].answer }
        else visible.found.withIndex().associate { (blank, slot) -> blank to slots[slot].answer },
        claimed = if (phase == Phase.PLAYING && options.firstToIt) sharedBlanks.mapValues { (_, slot) -> finders(slot) }.filterValues { it.isNotEmpty() }
        else if (phase == Phase.PLAYING && viewer == null && players.size > 1 && potato == null) {
            (0 until (target ?: slots.size)).associateWith(whoFilled).filterValues { it.isNotEmpty() }
        } else emptyMap(),
        reveal = if (run != null && phase == Phase.FINISHED) {
            run!!.played.map { prompt -> Revealed(prompt.title, players.filter { it.name == prompt.winner }.map { it.id }, null) }
        } else if (phase == Phase.FINISHED || (phase == Phase.BETWEEN && players.size > 1)) {
            val shown = if (target == null && potato == null) slots.indices else ranked.flatMap { it.found }.distinct()
            shown.map { Revealed(slots[it].answer, finders(it), slots[it].whole?.let { whole -> whole.copy(picture = Pictures.dataUrl(whole.picture)) }) }
        } else null,
        potato = potato?.let {
            PotatoSummary(it.turn, it.holder.id, it.next?.id, it.lives, it.said.size, it.said.toList().takeLast(if (viewer == null) MOST_SAID else it.said.size).reversed().map { slot -> slots[slot].answer })
        },
        run = run?.let { RunSummary(it.prompt, it.played.size, it.skipped, it.named) },
        tournament = tournament?.summary(viewer, players),
    )
}
