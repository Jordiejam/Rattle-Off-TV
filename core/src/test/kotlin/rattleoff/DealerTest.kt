package rattleoff

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Playing the categories that have a new prompt every round. */
class DealerTest {
    private var now = 0L
    private val folder = Files.createTempDirectory("rattle").toFile()
    private val scores = Scores(folder.resolve("rounds.json"))
    private val game = Game(scores, UsedAnswers(folder.resolve("used.json")), Teams(folder.resolve("teams.json"))) { now }
    private val library = QuizLibrary(folder)
    private val sport = library["deal-sport"]!!

    private fun join(name: String) = game.join(name, null)!!
    private fun prompt() = game.selected!!.quiz.title
    private fun countdown() {
        assertEquals(Phase.COUNTDOWN, game.phase)
        now += Game.COUNTDOWN_MILLIS
        game.tick()
    }

    /** Names whichever answers are next. */
    private fun Player.nameNext(count: Int = 1) = game.asked.filterIndexed { slot, _ -> slot !in found && game.potato?.said?.contains(slot) != true }.take(count)
        .forEach { assertEquals(Outcome.FOUND, game.guess(this, it.answer, Entry.ENTER).outcome, "${prompt()}: ${it.answer}") }

    @Test
    fun `deals, swaps, plays, then deals again`() {
        val ann = join("Ann")
        game.select(sport)
        assertFalse(game.isDealt)
        game.start()
        assertTrue(game.isDealt)
        val first = prompt()
        game.dealAgain()
        assertNotEquals(first, prompt())
        val second = prompt()
        game.start()
        countdown()
        assertEquals(second, prompt())
        ann.nameNext(5)
        assertEquals(Phase.FINISHED, game.phase)
        assertEquals(5, game.stateFor(null).reveal!!.size)
        game.start()
        assertTrue(game.isDealt)
        assertNotEquals(second, prompt())
        game.backToLobby()
        assertFalse(game.isDealt)
        assertEquals("deal-sport", game.selected?.id)
    }

    @Test
    fun `each level has its own best`() {
        val ann = join("Ann")
        game.select(sport)
        game.setNoRepeats(ann, on = false)
        for (hard in listOf(false, true)) {
            game.backToLobby()
            game.choose(Options(5, timed = true, hard = hard))
            game.start()
            game.start()
            countdown()
            now += 1000
            ann.nameNext(if (hard) 2 else 5)
            game.end()
        }
        assertEquals(5, scores.bests("deal-sport", Setup(5)).single().score)
        assertEquals(2, scores.bests("deal-sport", Setup(5, hard = true)).single().score)
    }

    @Test
    fun `answers aren't repeated from one prompt to the next`() {
        val ann = join("Ann")
        game.select(sport)
        game.start()
        game.start()
        countdown()
        ann.nameNext(5)
        assertEquals(5, game.repeatsFor(ann)!!.used)
    }

    @Test
    fun `a miss in hot potato costs nothing`() {
        val ann = join("Ann")
        join("Bob")
        game.select(library["deal-surprise"]!!)
        game.choose(Options(5, timed = false, potato = true))
        game.start()
        game.start()
        countdown()
        val holder = game.potato!!.holder
        assertEquals(Outcome.MISS, game.guess(holder, "qqqqqqqqq", Entry.ENTER).outcome)
        assertEquals(HotPotato.LIVES, game.potato!!.lives[ann.id])
        assertEquals(holder, game.potato!!.holder)
        holder.nameNext()
        assertNotEquals(holder, game.potato!!.holder)
    }

    @Test
    fun `a tournament goes straight into each prompt`() {
        val ann = join("Ann")
        val bob = join("Bob")
        game.setUpTournament(TournamentRules())
        game.advanceTournament(Stage.SETUP)
        game.advanceTournament(Stage.VETO)
        game.pick(ann, sport, potato = false)
        game.pick(bob, library["deal-tools"]!!, potato = true)
        repeat(2) {
            val pick = game.tournament!!.next!!
            assertEquals(pick.quiz.id, game.selected!!.id)
            game.start()
            countdown()
            assertTrue(game.selected!!.isDealt)
            (game.potato?.holder ?: ann).nameNext()
            game.end()
            game.backToLobby()
        }
        assertEquals(Stage.OVER, game.tournament!!.stage)
    }
}
