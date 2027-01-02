package rattleoff

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class GameTest {
    private var now = 0L
    private val folder = Files.createTempDirectory("rattle").toFile()
    private val scores = Scores(folder.resolve("rounds.json"))
    private val teams = Teams(folder.resolve("teams.json"))
    private val game = Game(scores, UsedAnswers(folder.resolve("used.json")), teams) { now }
    private val quiz = LibraryQuiz("abc", Quiz("ABC", seconds = 60, slots = listOf(Slot("Alpha"), Slot("Bravo"), Slot("Charlie"))))

    /** Starts a round where everyone fills in a board of their own. */
    private fun playing(vararg names: String): List<Player> {
        val players = names.map { join(it) }
        game.select(quiz)
        game.choose(game.options.copy(firstToIt = false))
        game.start()
        now += Game.COUNTDOWN_MILLIS
        game.tick()
        return players
    }

    private fun join(name: String) = game.join(name, null)!!

    private fun Player.say(text: String) = game.guess(this, text, Entry.ENTER).outcome

    @Test
    fun `only an expired deadline signals time up`() {
        playing("Ann")
        now += 60_000
        game.tick()
        assertTrue(game.stateFor(null).timedOut)
        game.start()
        now += Game.COUNTDOWN_MILLIS
        game.tick()
        game.end()
        assertEquals(Phase.FINISHED, game.phase)
        assertFalse(game.stateFor(null).timedOut)
    }

    @Test
    fun `needs a quiz and a player to start`() {
        game.start()
        game.select(quiz)
        game.start()
        assertEquals(Phase.LOBBY, game.phase)
    }

    @Test
    fun `runs from countdown to time up`() {
        val (ann) = playing("Ann")
        assertEquals(Phase.PLAYING, game.phase)
        assertEquals(60_000, game.remaining)
        now += 59_999
        assertEquals(Outcome.FOUND, ann.say("alpha"))
        now += 1
        assertEquals(Outcome.MISS, ann.say("bravo"))
        assertEquals(Phase.FINISHED, game.phase)
        assertEquals(1, ann.score)
    }

    @Test
    fun `guesses before the start don't count`() {
        val ann = join("Ann")
        game.select(quiz)
        game.start()
        assertEquals(Outcome.MISS, ann.say("alpha"))
    }

    @Test
    fun `players score separately and the first to a tied score is ahead`() {
        val (ann, bob) = playing("Ann", "Bob")
        now += 1000
        bob.say("alpha")
        now += 1000
        assertEquals(Outcome.FOUND, ann.say("alpha"))
        assertEquals(Outcome.ALREADY, ann.say("alpha"))
        assertEquals(listOf(bob, ann), game.ranked)
    }

    @Test
    fun `ends early once everyone is done`() {
        val (ann, bob) = playing("Ann", "Bob")
        listOf("alpha", "bravo", "charlie").forEach { ann.say(it) }
        assertEquals(Phase.PLAYING, game.phase)
        game.giveUp(bob)
        assertEquals(Phase.FINISHED, game.phase)
    }

    @Test
    fun `giving up is a vote that can be taken back, and doesn't stop anyone playing`() {
        val (ann, bob) = playing("Ann", "Bob")
        game.giveUp(ann)
        assertEquals(Outcome.FOUND, ann.say("alpha"))
        assertEquals(listOf(true, false), game.stateFor(null).players.map { it.givingUp })
        game.giveUp(ann, on = false)
        game.giveUp(bob)
        assertEquals(Phase.PLAYING, game.phase)
        game.giveUp(ann)
        assertEquals(Phase.FINISHED, game.phase)
        game.start()
        assertFalse(ann.givingUp || bob.givingUp)
    }

    @Test
    fun `finishing ends the round if everyone else wants to give up`() {
        val (ann, bob) = playing("Ann", "Bob")
        game.giveUp(bob)
        listOf("alpha", "bravo", "charlie").forEach { ann.say(it) }
        assertEquals(Phase.FINISHED, game.phase)
    }

    @Test
    fun `a dropped player keeps their score, and the round waits for them`() {
        val (ann, bob) = playing("Ann", "Bob")
        bob.say("alpha")
        game.leave(bob)
        game.giveUp(ann)
        assertEquals(Phase.PLAYING, game.phase)
        assertSame(bob, game.join("Bob", bob.token))
        assertEquals(Outcome.FOUND, bob.say("bravo"))
        assertEquals(2, bob.score)
    }

    @Test
    fun `an unknown token is a new player`() {
        val ann = join("Ann")
        assertNotSame(ann, game.join("Bob", "made-up"))
    }

    @Test
    fun `nobody can join as someone who is playing, but anyone can pick up where they left off`() {
        val (ann) = playing("Ann", "Bob")
        ann.say("alpha")
        assertNull(game.join(" ann ", null))
        game.leave(ann)
        assertSame(ann, join("ann"))
        assertEquals(1, ann.score)
    }

    @Test
    fun `someone who has played before keeps the usual spelling of their name`() {
        scores.add("abc", listOf(Record("Zoë B", 1, 1000)))
        assertEquals("Zoë B", join("zoë b").name)
    }

    @Test
    fun `the controls pass on when the host leaves`() {
        val ann = join("Ann")
        val bob = join("Bob")
        assertSame(ann, game.host)
        game.leave(ann)
        assertSame(bob, game.host)
        assertEquals(listOf(bob), game.players)
    }

    @Test
    fun `the TV shows answers live in solo but never in a race`() {
        val (ann) = playing("Ann")
        ann.say("alpha")
        assertEquals(mapOf(0 to "Alpha"), game.stateFor(null).found)
        val bob = join("Bob")
        assertTrue(game.stateFor(null).found.isEmpty())
        assertTrue(game.stateFor(bob).found.isEmpty())
        assertNull(game.stateFor(bob).reveal)
        game.end()
        assertEquals(listOf("Alpha", "Bravo", "Charlie"), game.stateFor(null).reveal?.map { it.answer })
        assertEquals(listOf(ann.id), game.stateFor(null).reveal?.first()?.foundBy)
    }

    private val long = LibraryQuiz("long", Quiz("Letters", seconds = 60, targets = listOf(2, 4), slots = ('a'..'z').map { Slot("letter $it") }))

    private fun naming(options: Options, vararg names: String): List<Player> {
        val players = names.map { join(it) }
        game.select(long)
        game.choose(options)
        game.start()
        now += Game.COUNTDOWN_MILLIS
        game.tick()
        return players
    }

    @Test
    fun `naming a few starts at the smallest target with no timer, and only takes what the quiz offers`() {
        game.select(long)
        assertEquals(Options(2, timed = false, firstToIt = true), game.options)
        game.choose(Options(3, timed = true))
        game.choose(Options(null, timed = true))
        assertEquals(Options(2, timed = false, firstToIt = true), game.options)
        game.choose(Options(4, timed = true))
        game.select(long)
        assertEquals(Options(4, timed = true), game.options)
        game.select(quiz)
        assertEquals(Options(null, timed = true, firstToIt = true), game.options)
        game.choose(Options(2, timed = true))
        assertEquals(Options(null, timed = true, firstToIt = true), game.options)
    }

    @Test
    fun `without a timer the round lasts until the target is reached, and isn't scored`() {
        val (ann) = naming(Options(2, timed = false), "Ann")
        assertNull(game.remaining)
        now += 100_000_000
        assertEquals(Outcome.FOUND, ann.say("letter q"))
        assertEquals(mapOf(0 to "letter q"), game.stateFor(null).found)
        assertEquals(Phase.PLAYING, game.phase)
        ann.say("letter c")
        assertEquals(Phase.FINISHED, game.phase)
        assertEquals(listOf("letter q", "letter c"), game.stateFor(ann).reveal?.map { it.answer })
        assertFalse(game.isNewRecord)
        assertEquals(emptyList(), scores.names)
    }

    @Test
    fun `obscure mode turns down well-known answers, and has its own best scores`() {
        val quiz = LibraryQuiz("o", Quiz("O", targets = listOf(1), slots = listOf(Slot("Famous", known = true), Slot("Unheard of"))))
        val ann = join("Ann")
        game.select(quiz)
        game.choose(Options(1, timed = true, obscure = true))
        game.start()
        now += Game.COUNTDOWN_MILLIS
        assertEquals(Outcome.KNOWN, ann.say("famous"))
        assertEquals(0, ann.score)
        assertEquals(Outcome.FOUND, ann.say("unheard of"))
        assertEquals(1, game.bests.size)
        game.backToLobby()
        game.choose(Options(1, timed = true))
        assertEquals(emptyList(), game.bests)
        game.select(long)
        game.choose(Options(2, timed = true, obscure = true))
        assertFalse(game.options.obscure)
    }

    @Test
    fun `clues can be turned off, with their own best scores, unless they're the question`() {
        val quiz = LibraryQuiz("c", Quiz("C", hintLabel = "Job", slots = listOf(Slot("Ringo", hint = "Drums"))))
        val gaps = LibraryQuiz("g", Quiz("G", slots = listOf(Slot("Help", hint = "____! (1965)"))))
        val ann = join("Ann")
        game.select(quiz)
        assertEquals("Drums", quiz.board(game.options, game.asked).slots.single().hint)
        game.choose(game.options.copy(clues = false))
        assertEquals(null, quiz.board(game.options, game.asked).slots.single().hint)
        assertEquals(null, quiz.board(game.options, game.asked).hintLabel)
        game.start()
        now += Game.COUNTDOWN_MILLIS
        ann.say("ringo")
        assertEquals(1, game.bests.size)
        assertEquals(1, Scores(folder.resolve("rounds.json")).bests("c", Setup(clues = false)).size)
        game.backToLobby()
        game.choose(game.options.copy(clues = true))
        assertEquals(emptyList(), game.bests)
        game.select(gaps)
        game.choose(game.options.copy(clues = false))
        assertTrue(game.options.clues)
    }

    @Test
    fun `racing to a target shows how far along everyone is, and times each target in proportion`() {
        val (ann, bob) = naming(Options(4, timed = true), "Ann", "Bob")
        assertEquals(120_000, game.remaining)
        ann.say("letter a")
        ann.say("letter b")
        bob.say("letter z")
        assertEquals(mapOf(0 to listOf(ann.id, bob.id), 1 to listOf(ann.id)), game.stateFor(null).claimed)
        assertEquals(4, long.board(game.options, game.asked).slots.size)
        game.end()
        assertEquals(listOf("letter a", "letter b", "letter z"), game.stateFor(null).reveal?.map { it.answer })
        assertEquals(listOf("Ann", "Bob"), game.bests.map { it.name })
        game.backToLobby()
        game.choose(Options(2, timed = true))
        assertEquals(emptyList(), game.bests)
    }

    @Test
    fun `with a clue picked, an answer only counts for that clue, and only on enter`() {
        val quiz = LibraryQuiz("w", Quiz("W", pickClue = true, slots = listOf(Slot("Otters", hint = "2001"), Slot("Badgers", hint = "2002"), Slot("Otters", hint = "2003"))))
        assertFalse(quiz.quiz.hasClues)
        val ann = join("Ann")
        game.select(quiz)
        game.start()
        now += Game.COUNTDOWN_MILLIS
        game.tick()

        assertEquals(Outcome.MISS, game.guess(ann, "otters", Entry.PAUSED, clue = 0).outcome)
        assertEquals(Outcome.MISS, ann.say("otters"))
        val wrong = game.guess(ann, "otters", Entry.ENTER, clue = 1)
        assertEquals(Outcome.WRONG, wrong.outcome)
        assertEquals(emptySet(), wrong.slots)
        assertEquals(Outcome.MISS, game.guess(ann, "weasels", Entry.ENTER, clue = 1).outcome)
        assertEquals(setOf(2), game.guess(ann, "otters", Entry.ENTER, clue = 2).slots)
        assertEquals(Outcome.ALREADY, game.guess(ann, "badgers", Entry.ENTER, clue = 2).outcome)
        assertEquals(1, ann.score)
        game.guess(ann, "otters", Entry.ENTER, clue = 0)
        game.guess(ann, "badgers", Entry.ENTER, clue = 1)
        assertEquals(Phase.FINISHED, game.phase)
    }

    @Test
    fun `a spelling that fits several answers counts for each of them once a clue is picked`() {
        val slots = listOf(Slot("Otter", accept = listOf("Brown one"), hint = "1"), Slot("Badger", accept = listOf("Otter", "Brown one"), hint = "2"))
        val picking = AnswerMatcher(Quiz("P", pickClue = true, slots = slots))
        assertEquals(emptySet(), picking.ambiguous)
        assertEquals(setOf(0, 1), picking.match("otter", Entry.ENTER, emptySet()))
        assertEquals(setOf(0, 1), picking.match("brown one", Entry.ENTER, emptySet()))
        assertEquals(setOf(1), picking.match("badger", Entry.ENTER, emptySet()))
        assertEquals(setOf("Otter", "Brown one"), AnswerMatcher(Quiz("P", slots = slots)).ambiguous)
    }

    @Test
    fun `either name fills both of two pictures that look the same`() {
        val twins = listOf(Slot("Chad", accept = listOf("Romania"), picture = "a"), Slot("Romania", accept = listOf("Chad"), picture = "b"))
        val matcher = AnswerMatcher(Quiz("F", slots = twins))
        assertEquals(emptySet(), matcher.ambiguous)
        assertEquals(setOf(0, 1), matcher.match("romania", Entry.ENTER, emptySet()))
    }

    private val animals = listOf("Otter", "Badger", "Hedgehog", "Squirrel", "Dormouse")

    private fun drawing(draw: Int, pickClue: Boolean = false) =
        LibraryQuiz("d", Quiz("D", draw = draw, pickClue = pickClue, slots = animals.map { Slot(it, hint = it.take(1)) }))

    private fun askedNow() = game.asked.map { it.answer }

    @Test
    fun `each round draws some of the list, and nothing repeats until it has all come up`() {
        join("Ann")
        val quiz = drawing(2)
        game.select(quiz)
        assertEquals(listOf(null, null), quiz.board(game.options, game.asked).slots.map { it.hint })
        val rounds = List(5) {
            game.playAgain()
            game.end()
            askedNow().also { assertEquals(2, it.distinct().size) }
        }
        assertEquals(animals.toSet(), rounds.take(3).flatten().toSet())
        assertEquals(4, rounds.take(2).flatten().distinct().size)
        game.backToLobby()
        assertEquals(emptyList(), askedNow())
    }

    @Test
    fun `only what was drawn counts, and finding all of it ends the round`() {
        val ann = join("Ann")
        game.select(drawing(2))
        game.playAgain()
        val (first, second) = askedNow()
        assertEquals(Outcome.MISS, ann.say((animals - askedNow().toSet()).first()))
        assertEquals(Outcome.FOUND, ann.say(second))
        assertEquals(mapOf(1 to second), game.stateFor(ann).found)
        assertEquals(Outcome.FOUND, ann.say(first))
        assertEquals(Phase.FINISHED, game.phase)
        assertEquals(listOf(first, second), game.stateFor(null).reveal?.map { it.answer })
        assertEquals(2, game.bests.single().score)
    }

    @Test
    fun `a clue can be picked from what was drawn`() {
        val ann = join("Ann")
        game.select(drawing(2, pickClue = true))
        game.playAgain()
        val (first, second) = askedNow()
        val undrawn = (animals - askedNow().toSet()).first()
        assertEquals(Outcome.WRONG, game.guess(ann, first, Entry.ENTER, clue = 1).outcome)
        assertEquals(Outcome.WRONG, game.guess(ann, undrawn, Entry.ENTER, clue = 1).outcome)
        assertEquals(Outcome.MISS, game.guess(ann, second, Entry.ENTER, clue = 2).outcome)
        assertEquals(setOf(1), game.guess(ann, second, Entry.ENTER, clue = 1).slots)
    }

    @Test
    fun `a draw needs more answers than it takes, each with a clue, and pictures must exist`() {
        fun problems(draw: Int?, slots: List<Slot>) = Quiz("D", draw = draw, slots = slots).problems().size
        val slots = drawing(2).quiz.slots
        assertEquals(0, problems(4, slots))
        assertEquals(1, problems(5, slots))
        assertEquals(1, problems(0, slots))
        assertEquals(1, problems(2, slots + Slot("Vole")))
        assertEquals(0, problems(2, slots + Slot("Vole", picture = "flags/fr.webp")))
        assertEquals(1, problems(null, listOf(Slot("Vole", picture = "flags/nowhere.webp"))))
        assertEquals(1, problems(null, listOf(Slot("Vole", picture = "../web/tv.css"))))
    }

    @Test
    fun `a map can light up some of its places, which need no clues`() {
        join("Ann")
        val quiz = LibraryQuiz("m", Quiz("M", draw = 2, map = QuizMap(100.0, 100.0), slots = animals.map { Slot(it, x = 1.0, y = 2.0) }))
        assertEquals(emptyList(), quiz.quiz.problems())
        game.select(quiz)
        fun board() = quiz.board(game.options, game.asked)
        assertEquals(true, board().lightsUp)
        assertEquals(listOf(null, null), board().slots.map { it.x })
        game.playAgain()
        assertEquals(listOf<Double?>(1.0, 1.0), board().slots.map { it.x })
    }

    @Test
    fun `a picture's credit has to be short`() {
        fun problems(credit: String?) = Quiz("P", slots = listOf(Slot("France", picture = "flags/fr.webp", whole = WholePicture("flags/fr.webp", 0.0, 0.0, 0.5, credit)))).problems().size
        assertEquals(0, problems(null))
        assertEquals(0, problems("Jane Smith, CC BY 2.0"))
        assertEquals(1, problems("a".repeat(101)))
    }

    @Test
    fun `picking a clue needs a hint for every answer`() {
        assertEquals(1, Quiz("W", pickClue = true, slots = listOf(Slot("Otters", hint = "2001"), Slot("Badgers"))).problems().size)
    }

    private fun Game.playAgain() {
        start()
        now += Game.COUNTDOWN_MILLIS
        tick()
    }

    @Test
    fun `playing alone, earlier answers are turned down until they're reset or repeats are allowed`() {
        val (ann) = naming(Options(2, timed = false), "Ann")
        assertEquals(Outcome.FOUND, ann.say("letter a"))
        game.end()
        assertEquals(Repeats(barred = true, used = 1), game.repeatsFor(ann))

        game.playAgain()
        assertEquals(Outcome.USED, ann.say("letter a"))
        assertEquals(Outcome.FOUND, ann.say("letter b"))
        assertEquals(Outcome.ALREADY, ann.say("letter b"))
        game.end()
        game.setNoRepeats(ann, false)
        game.playAgain()
        assertEquals(Outcome.FOUND, ann.say("letter a"))
        game.end()
        game.setNoRepeats(ann, true)
        game.resetUsed(ann)
        game.playAgain()
        assertEquals(Outcome.FOUND, ann.say("letter a"))
    }

    @Test
    fun `in company, repeats are fine and aren't remembered`() {
        val (ann) = naming(Options(2, timed = false), "Ann")
        ann.say("letter a")
        game.end()
        val bob = join("Bob")
        assertNull(game.repeatsFor(ann))
        game.playAgain()
        assertEquals(Outcome.FOUND, ann.say("letter a"))
        assertEquals(Outcome.FOUND, bob.say("letter b"))
        game.end()
        game.leave(ann)
        game.playAgain()
        assertEquals(Outcome.FOUND, bob.say("letter b"))
    }

    @Test
    fun `keeps the best result`() {
        val (ann) = playing("Ann")
        now += 5000
        ann.say("alpha")
        game.end()
        assertTrue(game.isNewRecord)
        assertEquals(listOf(Record("Ann", 1, 5000)), game.bests)

        game.start()
        now += Game.COUNTDOWN_MILLIS
        game.tick()
        assertEquals(0, ann.score)
        now += 6000
        ann.say("alpha")
        game.end()
        assertFalse(game.isNewRecord)
    }

    private val list = LibraryQuiz("p", Quiz("P", targets = listOf(5), slots = List(40) { Slot("thing number ${'a' + it / 10}${'a' + it % 10}", known = it == 0) }))

    private fun thing(index: Int) = list.quiz.slots[index].answer

    private fun passing(vararg names: String, obscure: Boolean = false): List<Player> {
        val players = names.map { join(it) }
        game.select(list)
        game.choose(game.options.copy(potato = true, obscure = obscure))
        game.start()
        now += Game.COUNTDOWN_MILLIS
        game.tick()
        return players
    }

    private fun timeOut() {
        now += game.remaining!!
        game.tick()
    }

    /** Puts [chosen] on as it comes, which is first to it, and starts it. */
    private fun firstToIt(chosen: LibraryQuiz, vararg names: String): List<Player> {
        val players = names.map { join(it) }
        game.select(chosen)
        game.start()
        now += Game.COUNTDOWN_MILLIS
        game.tick()
        return players
    }

    @Test
    fun `in first to it an answer only counts once, and the round ends when they've all gone`() {
        val (ann, bob) = firstToIt(quiz, "Ann", "Bob")
        assertEquals(Outcome.FOUND, ann.say("alpha"))
        val late = game.guess(bob, "alpha", Entry.TYPING)
        assertEquals(Outcome.ALREADY to "Ann got that first", late.outcome to late.note)
        assertNull(game.guess(ann, "alpha", Entry.ENTER).note)
        assertEquals(listOf(1, 0), listOf(ann.score, bob.score))
        bob.say("bravo")
        assertEquals(Phase.PLAYING, game.phase)
        bob.say("charlie")
        assertEquals(Phase.FINISHED, game.phase)
        assertEquals(listOf(bob, ann), game.ranked)
    }

    @Test
    fun `in first to it every screen sees what has gone and who got it`() {
        val (ann, bob) = firstToIt(quiz, "Ann", "Bob")
        ann.say("alpha")
        for (viewer in listOf(null, ann, bob)) {
            val state = game.stateFor(viewer)
            assertEquals(mapOf(0 to "Alpha"), state.found)
            assertEquals(mapOf(0 to listOf(ann.id)), state.claimed)
        }
    }

    @Test
    fun `in first to it a shared name takes whatever is left of it`() {
        val family = LibraryQuiz("family", Quiz("Family", seconds = 60, slots = listOf(Slot("Jo Smith", accept = listOf("Smith")), Slot("Al Smith", accept = listOf("Smith")), Slot("Sam Smith", accept = listOf("Smith")), Slot("Other"))))
        val (ann, bob) = firstToIt(family, "Ann", "Bob")
        ann.say("jo smith")
        assertEquals(Outcome.FOUND, bob.say("smith"))
        assertEquals(listOf(1, 2), listOf(ann.score, bob.score))
        assertEquals(Outcome.ALREADY, ann.say("smith"))
    }

    @Test
    fun `in first to it whoever drops out keeps what they got, and latecomers can have the rest`() {
        val (ann, bob) = firstToIt(quiz, "Ann", "Bob")
        bob.say("alpha")
        game.leave(bob)
        assertEquals(Outcome.ALREADY, ann.say("alpha"))
        val cat = join("Cat")
        assertEquals(Outcome.ALREADY, cat.say("alpha"))
        assertEquals(Outcome.FOUND, cat.say("bravo"))
        ann.say("charlie")
        assertEquals(Phase.FINISHED, game.phase)
        assertEquals(1, bob.score)
    }

    @Test
    fun `in first to it a clue can only be answered once`() {
        val clues = LibraryQuiz("clues", Quiz("Clues", seconds = 60, pickClue = true, slots = listOf(Slot("Alpha", hint = "First"), Slot("Alpha", hint = "Second"))))
        val (ann, bob) = firstToIt(clues, "Ann", "Bob")
        assertEquals(Outcome.FOUND, game.guess(ann, "alpha", Entry.ENTER, 0).outcome)
        val late = game.guess(bob, "alpha", Entry.ENTER, 0)
        assertEquals(Outcome.ALREADY to "Ann got that first", late.outcome to late.note)
        assertEquals(Outcome.FOUND, game.guess(bob, "alpha", Entry.ENTER, 1).outcome)
        assertEquals(Phase.FINISHED, game.phase)
    }

    private val six = LibraryQuiz("six", Quiz("Six", seconds = 60, slots = listOf("Alpha", "Bravo", "Charlie", "Delta", "Echo", "Foxtrot").map { Slot(it) }))

    @Test
    fun `in first to it whoever can't be caught stops, and the others play on until one is left`() {
        val (ann, bob, cat) = firstToIt(six, "Ann", "Bob", "Cat")
        ann.say("alpha")
        bob.say("bravo")
        ann.say("charlie")
        ann.say("delta")
        // Bob could still draw level.
        assertFalse(ann.hasWon)
        cat.say("echo")
        assertTrue(ann.hasWon)
        assertEquals(Outcome.MISS, ann.say("foxtrot"))
        assertEquals(Phase.PLAYING, game.phase)
        game.giveUp(cat)
        assertEquals(Phase.PLAYING, game.phase)
        game.giveUp(bob)
        assertEquals(Phase.FINISHED, game.phase)
        assertEquals(ann, game.ranked.first())
        game.start()
        assertFalse(ann.hasWon)
    }

    @Test
    fun `in first to it between two, half isn't enough, and the round ends once one has won`() {
        val (ann) = firstToIt(six, "Ann", "Bob")
        listOf("alpha", "bravo", "charlie").forEach { ann.say(it) }
        assertFalse(ann.hasWon)
        assertEquals(Phase.PLAYING, game.phase)
        ann.say("delta")
        assertTrue(ann.hasWon)
        assertEquals(Phase.FINISHED, game.phase)
    }

    @Test
    fun `in first to it someone who wants to give up can still catch the leader`() {
        val (ann, bob, cat) = firstToIt(six, "Ann", "Bob", "Cat")
        listOf("alpha", "bravo", "charlie").forEach { ann.say(it) }
        game.giveUp(bob)
        game.giveUp(cat)
        assertFalse(ann.hasWon)
        assertEquals(Outcome.FOUND, bob.say("delta"))
        assertFalse(ann.hasWon)
        assertEquals(Outcome.FOUND, cat.say("echo"))
        assertTrue(ann.hasWon)
        // The winner doesn't get a vote.
        assertEquals(Phase.FINISHED, game.phase)
    }

    @Test
    fun `first to it counts towards wins but not best scores`() {
        val (ann, bob) = firstToIt(quiz, "Ann", "Bob")
        ann.say("alpha")
        game.giveUp(ann)
        game.giveUp(bob)
        assertEquals(Phase.FINISHED, game.phase)
        assertFalse(game.isNewRecord)
        val saved = Scores(folder.resolve("rounds.json"))
        assertEquals(emptyList(), saved.bests("abc"))
        assertEquals(Standing("Ann", wins = 1, races = 1), saved.standings.first())
    }

    @Test
    fun `first to it needs company`() {
        val (ann) = firstToIt(quiz, "Ann")
        assertFalse(game.options.firstToIt)
        val bob = join("Bob")
        ann.say("alpha")
        assertEquals(Outcome.FOUND, bob.say("alpha"))
    }

    @Test
    fun `in first to it with a target, answers go for everyone but each still names their own`() {
        val (ann, bob) = firstToIt(long, "Ann", "Bob")
        assertTrue(game.options.firstToIt)
        ann.say("letter q")
        val late = game.guess(bob, "letter q", Entry.ENTER)
        assertEquals(Outcome.ALREADY to "Ann got that first", late.outcome to late.note)
        bob.say("letter c")
        for (viewer in listOf(null, ann, bob)) {
            val state = game.stateFor(viewer)
            assertEquals(mapOf(0 to "letter q", 1 to "letter c"), state.found)
            assertEquals(mapOf(0 to listOf(ann.id), 1 to listOf(bob.id)), state.claimed)
        }
        now += 1
        bob.say("letter a")
        // Ann can still get to hers.
        assertTrue(bob.done)
        assertEquals(Phase.PLAYING, game.phase)
        now += 1
        assertEquals(Outcome.FOUND, ann.say("letter b"))
        assertEquals(Phase.FINISHED, game.phase)
        assertEquals(listOf(bob, ann), game.ranked)
    }

    @Test
    fun `in first to it with a target, the round ends if there's nothing left to name`() {
        val few = LibraryQuiz("few", Quiz("Few", seconds = 60, targets = listOf(2), slots = listOf(Slot("Alpha"), Slot("Bravo"), Slot("Famous", known = true), Slot("Charlie"))))
        val (ann, bob) = listOf("Ann", "Bob").map(::join)
        game.select(few)
        game.choose(game.options.copy(obscure = true))
        game.start()
        now += Game.COUNTDOWN_MILLIS
        game.tick()
        ann.say("alpha")
        bob.say("bravo")
        assertEquals(Outcome.KNOWN, bob.say("famous"))
        assertEquals(Phase.PLAYING, game.phase)
        ann.say("charlie")
        assertEquals(Phase.FINISHED, game.phase)
    }

    @Test
    fun `hot potato is never first to it, and the setting survives it`() {
        join("Ann")
        join("Bob")
        game.select(long)
        game.choose(game.options.copy(potato = true))
        game.start()
        assertFalse(game.options.firstToIt)
        game.end()
        assertTrue(game.options.firstToIt)
    }

    @Test
    fun `first to it comes back when there's company again, unless it was turned off`() {
        firstToIt(quiz, "Ann")
        val bob = join("Bob")
        game.end()
        game.start()
        assertTrue(game.options.firstToIt)
        game.end()
        game.leave(bob)
        game.start()
        assertFalse(game.options.firstToIt)
        game.end()
        assertTrue(game.options.firstToIt)
        game.choose(game.options.copy(firstToIt = false))
        join("Bob")
        game.start()
        game.end()
        game.select(quiz)
        assertFalse(game.options.firstToIt)
    }

    @Test
    fun `hot potato is only for quizzes with targets`() {
        game.select(quiz)
        game.choose(game.options.copy(potato = true))
        assertFalse(game.options.potato)
    }

    @Test
    fun `a new answer passes the potato, and only its holder can give one`() {
        val (ann, bob) = passing("Ann", "Bob")
        assertSame(ann, game.potato!!.holder)
        assertEquals(Outcome.MISS, bob.say(thing(1)))
        assertEquals(Outcome.FOUND, ann.say(thing(0)))
        assertSame(bob, game.potato!!.holder)
        assertEquals(15_000, game.remaining)
        assertEquals(Outcome.ALREADY, bob.say(thing(0)))
        assertSame(bob, game.potato!!.holder)
        assertEquals(Outcome.FOUND, bob.say(thing(1)))
        assertEquals(listOf(1, 2), listOf(ann, bob).map(game::scoreOf))
        assertEquals(listOf(thing(1), thing(0)), game.stateFor(null).potato!!.said)
    }

    @Test
    fun `running out of time costs a life and points but never below none, until one is left`() {
        val (ann, bob, cat) = passing("Ann", "Bob", "Cat")
        ann.say(thing(1))
        timeOut()
        assertEquals(0, game.scoreOf(bob))
        cat.say(thing(2))
        ann.say(thing(3))
        timeOut()
        assertTrue(game.isDone(bob))
        timeOut()
        assertEquals(0, game.scoreOf(cat))
        assertSame(ann, game.potato!!.holder)
        ann.say(thing(4))
        timeOut()
        assertEquals(Phase.FINISHED, game.phase)
        assertEquals(listOf(ann, cat, bob), game.ranked)
        assertEquals(1, scores.standings.first { it.name == "Ann" }.wins)
        assertEquals(emptyList(), game.bests)
    }

    @Test
    fun `the most points wins, even for someone who went out`() {
        val (ann, bob) = passing("Ann", "Bob")
        ann.say(thing(1))
        bob.say(thing(0))
        ann.say(thing(2))
        bob.say(thing(3))
        ann.say(thing(4))
        timeOut()
        game.giveUp(ann)
        assertEquals(Phase.FINISHED, game.phase)
        assertEquals(listOf(ann, bob), game.ranked)
        assertEquals(listOf(6, 1), game.ranked.map(game::scoreOf))
    }

    @Test
    fun `the clock is 15 seconds for five times round, 10 for five more, then 5`() {
        val players = passing("Ann", "Bob")
        val turns = List(24) { turn -> game.remaining.also { players[turn % 2].say(thing(turn)) } }
        assertEquals(List(10) { 15_000L } + List(10) { 10_000L } + List(4) { 5_000L }, turns)
        assertEquals(List(20) { thing(23 - it) }, game.stateFor(null).potato!!.said)
        assertEquals(List(24) { thing(23 - it) }, game.stateFor(players[0]).potato!!.said)
    }

    @Test
    fun `alone, hot potato lasts until both lives go and keeps a best score`() {
        val (ann) = passing("Ann")
        ann.say(thing(1))
        ann.say(thing(2))
        timeOut()
        assertEquals(Phase.PLAYING, game.phase)
        ann.say(thing(3))
        ann.say(thing(4))
        timeOut()
        assertEquals(Phase.FINISHED, game.phase)
        assertTrue(game.isNewRecord)
        assertEquals(listOf(4), game.bests.map { it.score })
        assertEquals(emptyList(), Scores(folder.resolve("rounds.json")).bests("p"))
        assertEquals(4, Scores(folder.resolve("rounds.json")).bests("p", Setup(potato = true)).single().score)
    }

    @Test
    fun `it ends if there's nothing left to say, and latecomers wait`() {
        val (ann, bob) = passing("Ann", "Bob", obscure = true)
        assertEquals(Outcome.KNOWN, ann.say(thing(0)))
        val cat = join("Cat")
        assertTrue(game.isDone(cat))
        (1 until 40).forEach { listOf(ann, bob)[(it - 1) % 2].say(thing(it)) }
        assertEquals(Phase.FINISHED, game.phase)
        assertFalse(game.timedOut)
        assertEquals(listOf(ann, bob, cat), game.ranked)
    }

    @Test
    fun `someone else starts each game`() {
        val (_, bob) = passing("Ann", "Bob")
        game.end()
        game.start()
        assertSame(bob, game.potato!!.holder)
    }

    @Test
    fun `if its quiz changes mid-round, the score isn't kept and it can't be played again`() {
        val (ann) = playing("Ann")
        game.retire("abc", movedTo = null)
        listOf("Alpha", "Bravo", "Charlie").forEach { ann.say(it) }
        assertEquals(Phase.FINISHED, game.phase)
        assertEquals(emptyList(), scores.names)
        game.start()
        assertEquals(Phase.LOBBY, game.phase)
        assertNull(game.selected)
    }

    @Test
    fun `if its quiz moves pack mid-round, the score goes with it`() {
        val (ann) = playing("Ann")
        game.retire("abc", movedTo = LibraryQuiz("new", quiz.quiz))
        listOf("Alpha", "Bravo", "Charlie").forEach { ann.say(it) }
        assertEquals(3, scores.bests("new").single().score)
        assertEquals(emptyList(), scores.bests("abc"))
    }
}
