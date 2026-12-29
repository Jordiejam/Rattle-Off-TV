package rattleoff

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UsedAnswersTest {
    private val file = Files.createTempDirectory("rattle").resolve("used.json").toFile()
    private val answers = UsedAnswers(file)

    @Test
    fun `remembers each person's answers and setting, whatever the capitals`() {
        answers.add("Ann", "abc", listOf("Alpha"))
        answers.add("ann", "abc", listOf("Bravo"))
        answers.setNoRepeats("ANN", false)
        val reopened = UsedAnswers(file)
        assertEquals(setOf("Alpha", "Bravo"), reopened.used("Ann", "abc"))
        assertFalse(reopened.noRepeats("Ann"))
        assertTrue(reopened.noRepeats("Bob"))
    }

    @Test
    fun `resets one quiz, follows a moved one, and forgets a person`() {
        answers.add("Ann", "abc", listOf("Alpha"))
        answers.add("Ann", "xyz", listOf("Zulu"))
        answers.reset("Ann", "abc")
        answers.moveQuiz("xyz", to = "new")
        assertEquals(listOf(emptySet(), emptySet(), setOf("Zulu")), listOf("abc", "xyz", "new").map { answers.used("Ann", it) })
        answers.forgetPerson("ann")
        assertEquals(emptySet(), UsedAnswers(file).used("Ann", "new"))
    }

    @Test
    fun `answers that can't be read are set aside, not written over`() {
        file.writeText("not answers")
        UsedAnswers(file).add("Ann", "abc", listOf("Alpha"))
        assertEquals(setOf("Alpha"), UsedAnswers(file).used("Ann", "abc"))
        assertEquals("not answers", file.parentFile.listFiles()!!.single { "unreadable" in it.name }.readText())
    }
}
