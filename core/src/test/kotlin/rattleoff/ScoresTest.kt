package rattleoff

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScoresTest {
    private val folder = Files.createTempDirectory("rattle").toFile()
    private val file = folder.resolve("rounds.json")
    private val oldBests = folder.resolve("records.json")
    private val scores = Scores(file)

    private fun reopened() = Scores(file, oldBests)

    @Test
    fun `lists each person's best, and remembers it`() {
        assertTrue(scores.add("abc", listOf(Record("Ann", 2, 900), Record("Bob", 1, 100))))
        assertFalse(scores.add("abc", listOf(Record("bob", 2, 950), Record("Ann", 1, 50))))
        assertEquals(listOf(Record("Ann", 2, 900), Record("bob", 2, 950)), reopened().bests("abc"))
        assertEquals(emptyList(), scores.bests("other"))
    }

    @Test
    fun `keeps each target's bests apart, and forgets them together`() {
        scores.add("abc", listOf(Record("Ann", 5, 900)), Setup(target = 5))
        assertTrue(scores.add("abc", listOf(Record("Bob", 4, 900)), Setup(target = 10)))
        assertEquals(listOf("Ann"), reopened().bests("abc", Setup(target = 5)).map { it.name })
        assertEquals(emptyList(), reopened().bests("abc"))
        scores.moveQuiz("abc", to = null)
        assertEquals(emptyList(), scores.bests("abc", Setup(target = 5)) + scores.bests("abc", Setup(target = 10)))
    }

    @Test
    fun `counts tries, and keeps first attempts even when they were beaten or scored nothing`() {
        scores.add("abc", listOf(Record("Ann", 1, 900), Record("Bob", 0, 0)))
        scores.add("abc", listOf(Record("bob", 3, 500), Record("Ann", 2, 700)))
        scores.add("abc", listOf(Record("Ann", 1, 100)))
        scores.add("abc", listOf(Record("Ann", 5, 100)), Setup(target = 5))
        val played = reopened().of("abc")
        assertEquals(mapOf("bob" to 2, "Ann" to 3), played.tries)
        assertEquals(listOf(Record("Ann", 1, 900), Record("Bob", 0, 0)), played.firsts)
    }

    @Test
    fun `knows which quizzes anyone in a group has played, whatever the target`() {
        scores.add("abc", listOf(Record("Ann", 1, 900), Record("Bob", 0, 0)))
        scores.add("def", listOf(Record("Ann", 5, 900)), Setup(target = 5))
        scores.add("ghi", listOf(Record("Cat", 1, 900)))
        assertEquals(setOf("abc"), reopened().playedBy(listOf("bob", "Dan")))
        assertEquals(setOf("abc", "def"), scores.playedBy(listOf("Ann", "Bob")))
        scores.forgetPerson("Ann")
        assertEquals(emptySet(), scores.playedBy(listOf("Ann")))
    }

    @Test
    fun `only races count towards wins`() {
        scores.add("abc", listOf(Record("Ann", 2, 900), Record("Bob", 0, 0)))
        scores.add("abc", listOf(Record("Bob", 3, 900)))
        assertEquals(listOf(Standing("Ann", 1, 1), Standing("Bob", 0, 1)), reopened().standings)
        assertEquals(listOf("Bob", "Ann"), scores.names)
    }

    @Test
    fun `a round where nobody scored isn't kept`() {
        assertFalse(scores.add("abc", listOf(Record("Ann", 0, 0), Record("Bob", 0, 0))))
        assertEquals(emptyList(), scores.names)
    }

    @Test
    fun `forgetting a quiz keeps the wins`() {
        scores.add("abc", listOf(Record("Ann", 2, 900), Record("Bob", 1, 100)))
        scores.moveQuiz("abc", to = null)
        assertEquals(emptyList(), scores.bests("abc"))
        assertEquals(Standing("Ann", 1, 1), reopened().standings.first())
    }

    @Test
    fun `removing someone doesn't change anyone else's wins`() {
        scores.add("abc", listOf(Record("Ann", 2, 900), Record("Bob", 1, 100)))
        scores.add("abc", listOf(Record("Bob", 2, 950), Record("Ann", 1, 100)))
        scores.forgetPerson("ann")
        assertEquals(listOf(Standing("Bob", 1, 2)), reopened().standings)
        assertEquals(listOf(Record("Bob", 2, 950)), scores.bests("abc"))
    }

    @Test
    fun `brings in the best scores kept by earlier versions, once`() {
        oldBests.writeText("""{"abc":{"name":"Ann","score":2,"millis":900}}""")
        val updated = reopened()
        assertEquals(listOf(Record("Ann", 2, 900)), updated.bests("abc"))
        assertEquals(emptyList(), updated.of("abc").firsts)
        assertEquals(listOf(Standing("Ann", 0, 0)), updated.standings)
        assertFalse(updated.add("abc", listOf(Record("Bob", 1, 100))))
        updated.forgetPerson("Ann")
        assertEquals(listOf("Bob"), reopened().names)
    }

    @Test
    fun `scores that can't be read are set aside, not written over`() {
        file.writeText("not scores")
        reopened().add("abc", listOf(Record("Ann", 1, 100)))
        assertEquals(listOf("Ann"), reopened().names)
        assertEquals("not scores", folder.listFiles()!!.single { "unreadable" in it.name }.readText())
    }

    @Test
    fun `reads results saved by v0_10_0`() {
        file.writeText(
            """[{"quizId":"abc","at":1,"results":[{"name":"Ann","score":2,"millis":900}]},""" +
                """{"quizId":"abc","at":2,"results":[{"name":"Bob","score":5,"millis":800}],"target":5,"obscure":true},""" +
                """{"quizId":"abc","at":3,"results":[{"name":"Cat","score":1,"millis":700}],"clues":false},""" +
                """{"quizId":"abc","at":4,"results":[{"name":"Dan","score":9,"millis":600}],"potato":true}]""",
        )
        val setups = listOf(Setup(), Setup(target = 5, obscure = true), Setup(clues = false), Setup(potato = true))
        assertEquals(listOf("Ann", "Bob", "Cat", "Dan"), setups.map { reopened().bests("abc", it).single().name })
        // Saving again keeps to the same format.
        val before = file.readText()
        reopened().forgetPerson("Nobody")
        reopened().moveQuiz("abc", to = "abc")
        assertEquals(before, file.readText())
    }
}
