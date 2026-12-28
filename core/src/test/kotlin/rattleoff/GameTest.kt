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
    private val records = Records(Files.createTempDirectory("rattle").resolve("records.json").toFile())
    private val game = Game(records) { now }
    private val quiz = LibraryQuiz("abc", Quiz("ABC", seconds = 60, slots = listOf(Slot("Alpha"), Slot("Bravo"), Slot("Charlie"))))

    private fun playing(vararg names: String): List<Player> {
        val players = names.map { game.join(it, null) }
        game.select(quiz)
        game.start()
        now += Game.COUNTDOWN_MILLIS
        game.tick()
        return players
    }

    private fun Player.say(text: String) = game.guess(this, text, Entry.ENTER).outcome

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
        val ann = game.join("Ann", null)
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
        val ann = game.join("Ann", null)
        assertNotSame(ann, game.join("Ann", "made-up"))
    }

    @Test
    fun `the controls pass on when the host leaves`() {
        val ann = game.join("Ann", null)
        val bob = game.join("Bob", null)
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
        val bob = game.join("Bob", null)
        assertTrue(game.stateFor(null).found.isEmpty())
        assertTrue(game.stateFor(bob).found.isEmpty())
        assertNull(game.stateFor(bob).reveal)
        game.end()
        assertEquals(listOf("Alpha", "Bravo", "Charlie"), game.stateFor(null).reveal?.map { it.answer })
        assertEquals(listOf(ann.id), game.stateFor(null).reveal?.first()?.foundBy)
    }

    @Test
    fun `keeps the best result`() {
        val (ann) = playing("Ann")
        now += 5000
        ann.say("alpha")
        game.end()
        assertTrue(game.isNewRecord)
        assertEquals(Record("Ann", 1, 5000), game.record)

        game.start()
        now += Game.COUNTDOWN_MILLIS
        game.tick()
        assertEquals(0, ann.score)
        now += 6000
        ann.say("alpha")
        game.end()
        assertFalse(game.isNewRecord)
    }
}
