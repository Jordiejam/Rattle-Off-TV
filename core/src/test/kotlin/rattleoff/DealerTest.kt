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
    fun `every round has its own prompt, with the same settings`() {
        val ann = join("Ann")
        game.select(sport)
        game.choose(Options(10, timed = false, hard = true))
        assertFalse(game.selected!!.isDealt)
        game.start()
        countdown()
        val first = prompt()
        ann.nameNext(10)
        assertEquals(Phase.FINISHED, game.phase)
        assertEquals(10, game.stateFor(null).reveal!!.size)
        game.start()
        countdown()
        assertNotEquals(first, prompt())
        assertEquals(Options(10, timed = false, hard = true), game.options)
        assertEquals(0, ann.score)
        game.end()
        game.backToLobby()
        assertFalse(game.selected!!.isDealt)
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
        game.pick(ann, sport, Way.USUAL)
        game.pick(bob, library["deal-tools"]!!, Way.POTATO)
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

    private fun startUnlimited(timed: Boolean) {
        game.players.forEach { game.setNoRepeats(it, on = false) }
        game.select(sport)
        game.choose(Options(5, timed, unlimited = true))
        game.start()
        countdown()
    }

    private fun waitFor(millis: Long) {
        now += millis
        game.tick()
    }

    @Test
    fun `an unlimited run goes on by itself until it's ended`() {
        val ann = join("Ann")
        startUnlimited(timed = false)
        val first = prompt()
        ann.nameNext(5)
        assertEquals(Phase.BETWEEN, game.phase)
        assertEquals(5, game.stateFor(null).found.size)
        waitFor(Game.BREAK_MILLIS - 1)
        assertEquals(Phase.BETWEEN, game.phase)
        waitFor(1)
        assertEquals(Phase.PLAYING, game.phase)
        assertNotEquals(first, prompt())
        assertEquals(0, ann.score)
        ann.nameNext(2)
        game.end()
        assertEquals(Phase.FINISHED, game.phase)
        assertEquals(RunSummary(prompt = 2, played = 1, skipped = 0, named = 5), game.stateFor(null).run)
        assertEquals(listOf(ann.id), game.stateFor(null).reveal!!.single { it.answer == first }.foundBy)
        game.start()
        assertEquals(1, game.run!!.prompt)
        game.end()
        assertEquals(Phase.LOBBY, game.phase)
        assertEquals(null, game.run)
    }

    @Test
    fun `an unlimited run carries on when time runs out, and only scores finished prompts`() {
        val ann = join("Ann")
        startUnlimited(timed = true)
        ann.nameNext(3)
        waitFor(60_000)
        assertEquals(Phase.BETWEEN, game.phase)
        assertTrue(game.stateFor(null).timedOut)
        waitFor(Game.LONG_BREAK_MILLIS)
        assertEquals(Phase.PLAYING, game.phase)
        assertEquals(60_000, game.remaining)
        ann.nameNext(4)
        game.skip(prompt = 2)
        ann.nameNext(4)
        game.end()
        assertEquals(3, scores.bests("deal-sport", Setup(5)).single().score)
        assertEquals(RunSummary(prompt = 3, played = 1, skipped = 1, named = 3), game.stateFor(null).run)
    }

    @Test
    fun `skipping only skips the prompt it was meant for`() {
        val ann = join("Ann")
        startUnlimited(timed = false)
        game.skip(prompt = 1)
        game.skip(prompt = 1)
        assertEquals(2, game.run!!.prompt)
        ann.nameNext(5)
        game.skip(prompt = 2)
        assertEquals(Phase.PLAYING, game.phase)
        assertEquals(3, game.run!!.prompt)
        assertEquals(1, game.run!!.skipped)
    }

    @Test
    fun `an unlimited run in company counts the prompts each person won`() {
        val ann = join("Ann")
        val bob = join("Bob")
        startUnlimited(timed = false)
        repeat(2) {
            bob.nameNext(5)
            assertEquals(Phase.PLAYING, game.phase)
            now += 1
            ann.nameNext(5)
            waitFor(Game.BREAK_MILLIS)
        }
        ann.nameNext(5)
        game.giveUp(bob)
        game.end()
        assertEquals(listOf("Bob" to 2, "Ann" to 1), game.stateFor(null).players.map { it.name to it.score })
    }

    @Test
    fun `an unlimited run in first to it deals enough for everyone, who can't use each other's`() {
        val ann = join("Ann")
        val bob = join("Bob")
        game.select(sport)
        game.choose(game.options.copy(unlimited = true))
        game.start()
        countdown()
        repeat(3) {
            assertTrue(game.options.firstToIt)
            assertTrue(game.asked.size >= 15)
            val taken = game.asked.first().answer
            ann.nameNext(5)
            assertEquals(Outcome.ALREADY, game.guess(bob, taken, Entry.ENTER).outcome)
            game.asked.indices.filter { it !in ann.found }.take(5).forEach { assertEquals(Outcome.FOUND, game.guess(bob, game.asked[it].answer, Entry.ENTER).outcome) }
            waitFor(Game.BREAK_MILLIS)
        }
        assertEquals(3, game.run!!.played.size)
    }

    @Test
    fun `an unlimited run stops once everyone has gone`() {
        val ann = join("Ann")
        startUnlimited(timed = true)
        game.leave(ann)
        waitFor(60_000)
        waitFor(Game.LONG_BREAK_MILLIS)
        assertEquals(Phase.FINISHED, game.phase)
        assertEquals(null, game.remaining)
    }

    @Test
    fun `only categories that deal prompts can be unlimited, and hot potato never is`() {
        join("Ann")
        join("Bob")
        val fixed = library.all().first { it.dealer == null && it.quiz.targets.isNotEmpty() }
        assertFalse(fixed.allows(fixed.quiz.usualOptions().copy(unlimited = true)))
        game.select(sport)
        game.choose(Options(5, timed = false, potato = true, unlimited = true))
        game.start()
        assertEquals(null, game.run)
    }
}
