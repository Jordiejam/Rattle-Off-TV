package rattleoff

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TournamentTest {
    private var now = 0L
    private val folder = Files.createTempDirectory("rattle").toFile()
    private val game = Game(Scores(folder.resolve("rounds.json")), UsedAnswers(folder.resolve("used.json")), Teams(folder.resolve("teams.json"))) { now }
    private val slots = listOf(Slot("Alpha"), Slot("Bravo"), Slot("Charlie"), Slot("Delta"))
    private val letters = quiz("Letters", "Words")
    private val sounds = quiz("Sounds", "Words")
    private val football = quiz("Clubs", "Sport", subcategory = "Football")
    private val long = quiz("Long", "Name 5", targets = listOf(2))
    private val tournament get() = game.tournament!!

    private fun quiz(title: String, category: String, subcategory: String? = null, targets: List<Int> = emptyList()) =
        LibraryQuiz(title.lowercase(), Quiz(title, category, subcategory, seconds = 60, slots = slots, targets = targets))

    private fun join(name: String) = game.join(name, null)!!
    private fun Player.say(vararg texts: String) = texts.forEach { game.guess(this, it, Entry.ENTER) }

    private fun begin(rules: TournamentRules = TournamentRules()) {
        game.setUpTournament(rules)
        game.advanceTournament(Stage.SETUP)
    }

    /** Past the vetoes, ready to pick. */
    private fun picking(vararg players: Player, rules: TournamentRules = TournamentRules()) {
        begin(rules)
        game.advanceTournament(Stage.VETO)
        assertEquals(players.map { it.name }, tournament.standings.map { it.name })
    }

    private fun playNext() {
        game.start()
        now += Game.COUNTDOWN_MILLIS
        game.tick()
        assertEquals(Phase.PLAYING, game.phase)
    }

    private fun total(player: Player) = tournament.find(player.name)!!.total

    @Test
    fun `needs two people`() {
        join("Ann")
        begin()
        assertEquals(Stage.SETUP, tournament.stage)
        join("Bob")
        game.advanceTournament(Stage.SETUP)
        assertEquals(Stage.VETO, tournament.stage)
    }

    @Test
    fun `everyone vetoes something different, and none of it can be picked`() {
        val ann = join("Ann")
        val bob = join("Bob")
        begin()
        game.veto(ann, football.group)
        game.veto(bob, football.group)
        assertNull(tournament.find("Bob")!!.veto)
        game.veto(bob, long.group)
        assertEquals(Stage.PICK, tournament.stage)
        game.pick(ann, football, Way.USUAL)
        assertTrue(tournament.picks.isEmpty())
    }

    @Test
    fun `a pick can be taken back or changed, but not doubled up`() {
        val ann = join("Ann")
        val bob = join("Bob")
        picking(ann, bob)
        game.pick(ann, long, Way.USUAL)
        game.pick(ann, long, Way.POTATO)
        assertEquals(listOf(Way.POTATO), tournament.picks.map { it.way })
        game.pick(bob, long, Way.USUAL)
        game.pick(ann, letters, Way.USUAL)
        assertEquals(1, tournament.picks.size)
        game.pick(ann, long, Way.POTATO)
        assertTrue(tournament.picks.isEmpty())
        game.pick(ann, letters, Way.POTATO)
        assertTrue(tournament.picks.isEmpty())
    }

    @Test
    fun `a late press doesn't skip the next stage`() {
        join("Ann")
        join("Bob")
        begin()
        game.advanceTournament(Stage.SETUP)
        assertEquals(Stage.VETO, tournament.stage)
    }

    @Test
    fun `plays every pick and adds up points by place`() {
        val ann = join("Ann")
        val bob = join("Bob")
        val cat = join("Cat")
        picking(ann, bob, cat)
        game.pick(ann, letters, Way.USUAL)
        game.pick(bob, football, Way.USUAL)
        game.pick(cat, long, Way.USUAL)
        assertEquals(Stage.PLAY, tournament.stage)
        repeat(3) {
            assertTrue(game.options.timed)
            playNext()
            now += 1
            ann.say("alpha")
            now += 1
            bob.say("alpha")
            game.end()
            assertEquals(10, game.earnedBy(ann))
            // Playing it again would leave the line-up behind.
            game.start()
            assertEquals(Phase.FINISHED, game.phase)
            game.backToLobby()
        }
        assertEquals(Stage.OVER, tournament.stage)
        assertEquals(listOf(30, 24, 0), listOf(ann, bob, cat).map(::total))
        assertEquals("Ann" to 3, tournament.standings.first().let { it.name to it.wins })
        game.start()
        assertEquals(Phase.LOBBY, game.phase)
    }

    @Test
    fun `points can be a share of the answers`() {
        val ann = join("Ann")
        val bob = join("Bob")
        picking(ann, bob, rules = TournamentRules(points = Points.SHARE))
        game.pick(ann, letters, Way.USUAL)
        game.advanceTournament(Stage.PICK)
        playNext()
        ann.say("alpha", "bravo", "charlie")
        bob.say("alpha")
        game.end()
        assertEquals(75 to 25, total(ann) to total(bob))
    }

    @Test
    fun `hot potato counts too, with shares going by the best score`() {
        val ann = join("Ann")
        val bob = join("Bob")
        picking(ann, bob, rules = TournamentRules(points = Points.SHARE))
        game.pick(ann, long, Way.POTATO)
        game.advanceTournament(Stage.PICK)
        playNext()
        ann.say("alpha")
        bob.say("bravo")
        ann.say("charlie")
        game.giveUp(bob)
        assertEquals(Phase.FINISHED, game.phase)
        assertEquals(100 to 50, total(ann) to total(bob))
    }

    @Test
    fun `first to it can be picked, with shares going by the best score`() {
        val ann = join("Ann")
        val bob = join("Bob")
        picking(ann, bob, rules = TournamentRules(points = Points.SHARE))
        game.pick(ann, long, Way.FIRST_TO_IT)
        assertTrue(tournament.picks.isEmpty())
        game.pick(ann, letters, Way.FIRST_TO_IT)
        game.advanceTournament(Stage.PICK)
        playNext()
        ann.say("alpha", "bravo")
        bob.say("alpha", "charlie")
        game.end()
        assertEquals(100 to 50, total(ann) to total(bob))
    }

    @Test
    fun `whoever leaves keeps their points and pick, and can come back to them`() {
        val ann = join("Ann")
        val bob = join("Bob")
        picking(ann, bob)
        game.pick(ann, letters, Way.USUAL)
        game.pick(bob, sounds, Way.USUAL)
        playNext()
        bob.say("alpha")
        game.end()
        game.backToLobby()
        game.leave(bob)
        playNext()
        val again = join("bob")
        assertEquals(bob.colour, again.colour)
        again.say("alpha")
        game.end()
        game.backToLobby()
        assertEquals(20, total(bob))
        assertEquals(2, tournament.standings.size)
    }

    @Test
    fun `someone can join partway`() {
        val ann = join("Ann")
        val bob = join("Bob")
        picking(ann, bob)
        game.pick(ann, letters, Way.USUAL)
        game.pick(bob, sounds, Way.USUAL)
        val cat = join("Cat")
        playNext()
        cat.say("alpha")
        game.end()
        assertEquals(10, total(cat))
    }

    @Test
    fun `calling off the countdown keeps the quiz for later`() {
        val ann = join("Ann")
        val bob = join("Bob")
        picking(ann, bob)
        game.pick(ann, letters, Way.USUAL)
        game.advanceTournament(Stage.PICK)
        game.start()
        game.end()
        assertEquals(Stage.PLAY, tournament.stage)
        assertFalse(tournament.next!!.isPlayed)
    }

    @Test
    fun `carries on without a quiz that has been deleted`() {
        val ann = join("Ann")
        val bob = join("Bob")
        picking(ann, bob)
        game.pick(ann, letters, Way.USUAL)
        game.pick(bob, sounds, Way.USUAL)
        val next = tournament.next!!.quiz
        game.retire(next.id, movedTo = null)
        assertEquals(listOf(letters, sounds) - next, listOf(game.selected))
        game.retire(game.selected!!.id, movedTo = null)
        assertEquals(Stage.OVER, tournament.stage)
    }

    @Test
    fun `other quizzes can't be chosen until it ends`() {
        join("Ann")
        join("Bob")
        begin()
        game.select(letters)
        assertNull(game.selected)
        game.endTournament()
        game.select(letters)
        assertEquals(letters, game.selected)
    }
}
