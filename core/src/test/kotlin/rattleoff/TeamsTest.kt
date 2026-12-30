package rattleoff

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TeamsTest {
    private var now = 0L
    private val folder = Files.createTempDirectory("rattle").toFile()
    private val scores = Scores(folder.resolve("rounds.json"))
    private val used = UsedAnswers(folder.resolve("used.json"))
    private val teams = Teams(folder.resolve("teams.json"))
    private val game = Game(scores, used, teams) { now }
    private val quiz = LibraryQuiz("abc", Quiz("ABC", seconds = 60, slots = listOf(Slot("Alpha"), Slot("Bravo"), Slot("Charlie"))))
    private val long = LibraryQuiz("long", Quiz("Long", seconds = 60, targets = listOf(2), slots = listOf(Slot("Alpha"), Slot("Bravo"), Slot("Charlie"))))

    private fun join(name: String) = game.join(name, null)!!

    private fun begin(quiz: LibraryQuiz) {
        game.backToLobby()
        game.select(quiz)
        game.start()
        now += Game.COUNTDOWN_MILLIS
        game.tick()
    }

    /** Plays a round alone and leaves. */
    private fun play(name: String, vararg answers: String, quiz: LibraryQuiz = this.quiz) {
        val player = join(name)
        begin(quiz)
        answers.forEach { game.guess(player, it, Entry.ENTER) }
        game.end()
        game.leave(player)
    }

    @Test
    fun `a team's scores are kept apart from its members' own`() {
        game.makeTeam("Crew", listOf("Ann", "Bob"))
        play("Ann", "alpha")
        play("Crew", "alpha", "bravo")
        val (ann) = scores.personal("ann")
        assertEquals(1, ann.own?.score)
        assertEquals(1, ann.tries)
        assertEquals(listOf("Crew" to 2), ann.teams.map { it.name to it.score })
        val (bob) = scores.personal("Bob")
        assertNull(bob.own)
        assertEquals(2, bob.teams.single().score)
        val (crew) = scores.personal("Crew")
        assertEquals(2, crew.own?.score)
        assertTrue(crew.teams.isEmpty())
        assertEquals(listOf("Crew" to true, "Ann" to false), scores.bests("abc").map { it.name to it.team })
        // It's played for everyone in it, and the team isn't listed as a person.
        assertEquals(setOf("abc"), scores.playedBy(listOf("Bob")))
        assertEquals(setOf("Ann", "Bob"), scores.names.toSet())
        assertEquals(setOf("Ann", "Bob"), scores.standings.map { it.name }.toSet())
    }

    @Test
    fun `teams and their scores are still there after a restart`() {
        game.makeTeam("Crew", listOf("Ann", "Bob"))
        play("Crew", "alpha")
        assertEquals(listOf(Team("Crew", listOf("Ann", "Bob"))), Teams(folder.resolve("teams.json")).all)
        assertEquals(1, Scores(folder.resolve("rounds.json")).personal("Bob").single().teams.single().score)
    }

    @Test
    fun `a team needs its own name and at least two people`() {
        play("Ann", "alpha")
        assertFalse(game.makeTeam("ann", listOf("Bob", "Cat")))
        assertFalse(game.makeTeam("Bob", listOf("Bob", "Cat")))
        assertFalse(game.makeTeam(" ", listOf("Bob", "Cat")))
        assertFalse(game.makeTeam("Crew", listOf("Bob", "bob ")))
        assertTrue(game.makeTeam("Crew", listOf("ANN", "Bob")))
        assertFalse(game.makeTeam("crew", listOf("Ann", "Cat")))
        assertEquals(listOf("Ann", "Bob"), teams.find("crew")?.members)
    }

    @Test
    fun `a team only plays alone`() {
        game.makeTeam("Crew", listOf("Ann", "Bob"))
        val ann = join("Ann")
        assertEquals(Refusal.TEAMS_PLAY_ALONE, game.refusal("Crew", null))
        assertNull(game.join("Crew", null))
        game.leave(ann)
        val crew = join("Crew")
        val cat = join("Cat")
        assertTrue(game.teamHasCompany)
        game.select(quiz)
        game.start()
        game.setUpTournament(TournamentRules())
        assertEquals(Phase.LOBBY, game.phase)
        assertNull(game.tournament)
        game.leave(cat)
        begin(quiz)
        assertEquals(Phase.PLAYING, game.phase)
        assertEquals(Refusal.TEAM_PLAYING, game.refusal("Cat", null))
        // Its own phone can come back, even once it has dropped.
        game.leave(crew)
        assertNotNull(game.join("Crew", crew.token))
    }

    @Test
    fun `a team can't join a race that has been dropped`() {
        game.makeTeam("Crew", listOf("Ann", "Bob"))
        val ann = join("Ann")
        begin(quiz)
        game.leave(ann)
        assertEquals(Refusal.TEAMS_PLAY_ALONE, game.refusal("Crew", null))
    }

    @Test
    fun `answers a team has used are only used for the team`() {
        game.makeTeam("Crew", listOf("Ann", "Bob"))
        play("Crew", "alpha", quiz = long)
        assertEquals(setOf("Alpha"), used.used("Crew", "long"))
        assertTrue(used.used("Ann", "long").isEmpty())
    }

    @Test
    fun `forgetting a person takes them out of teams, and forgetting a team keeps its people`() {
        game.makeTeam("Crew", listOf("Ann", "Bob"))
        play("Crew", "alpha")
        scores.forgetPerson("Ann")
        teams.forget("Ann")
        assertEquals(listOf("Bob"), teams.find("Crew")?.members)
        assertTrue(scores.personal("Ann").isEmpty())
        assertEquals(1, scores.personal("Bob").size)
        scores.forgetPerson("Crew")
        teams.forget("Crew")
        assertTrue(teams.all.isEmpty())
        assertTrue(scores.personal("Bob").isEmpty())
        assertEquals(listOf("Bob"), scores.names)
    }
}
