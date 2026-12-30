package rattleoff

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuizLibraryTest {
    private val folder = Files.createTempDirectory("rattle").toFile()
    private val library = QuizLibrary(folder)

    @Test
    fun `every built-in quiz can be completed by typing its answers`() {
        val quizzes = library.all().filter { it.dealer == null }
        assertTrue(quizzes.size >= 6)
        for (entry in quizzes) {
            assertEquals(emptyList(), entry.quiz.problems(), entry.id)
            assertEquals(emptySet(), AnswerMatcher(entry.quiz).ambiguous, entry.id)
            entry.quiz.slots.forEachIndexed { index, slot ->
                for (text in slot.accept + slot.answer) {
                    assertContains(entry.matcher.match(text, Entry.PAUSED, emptySet()), index, "${entry.id}: $text")
                }
            }
        }
    }

    @Test
    fun `accepts what an AI pastes back, and remembers it`() {
        val pasted = """Here you go!
            ```json
            {"title": "Top Scorers!", "hintLabel": "Points", "slots": [{"answer": "Ann", "hint": 30.1, "note": "extra"}]}
            ```
            Enjoy."""
        val added = library.add(pasted)
        assertEquals("my-top-scorers", added.id)
        assertEquals("30.1", QuizLibrary(folder)["my-top-scorers"]?.quiz?.slots?.single()?.hint)
        assertTrue(library.remove(added.id))
        assertNull(QuizLibrary(folder)[added.id])
    }

    @Test
    fun `explains what is wrong with a quiz`() {
        assertFailsWith<InvalidQuiz> { library.add("no quiz here") }
        assertFailsWith<InvalidQuiz> { library.add("""{"title": "Broken", "slots": [""") }
        assertFailsWith<InvalidQuiz> { library.add("""{"title": "No answers"}""") }
        val error = assertFailsWith<InvalidQuiz> { library.add("""{"title": "", "seconds": 1, "slots": [{"answer": "?"}]}""") }
        assertEquals(3, error.problems.size)
    }

    @Test
    fun `a quiz with targets can be long, but needs enough answers and none twice`() {
        fun quiz(targets: String, count: Int) = """{"title": "Long", "targets": $targets, "slots": [${(1..count).joinToString { """{"answer": "a$it"}""" }}]}"""
        library.add(quiz("[5, 10]", 400))
        assertFailsWith<InvalidQuiz> { library.add(quiz("[]", 400)) }
        assertFailsWith<InvalidQuiz> { library.add(quiz("[5, 10]", 9)) }
        assertFailsWith<InvalidQuiz> { library.add(quiz("[10, 5]", 20)) }
        assertFailsWith<InvalidQuiz> { library.add("""{"title": "Twice", "targets": [1], "slots": [{"answer": "Ann"}, {"answer": "ann"}]}""") }
    }

    private val pack = """{"name": "Pop & Rock", "quizzes": [
        {"title": "One", "slots": [{"answer": "Ann"}]},
        {"title": "Two", "slots": [{"answer": "Bob"}]}
    ]}"""

    @Test
    fun `a pack adds all its quizzes, survives a restart, and goes in one piece`() {
        val added = library.add(pack)
        assertEquals(listOf("pack-pop-rock-one", "pack-pop-rock-two"), added.quizzes.map { it.id })
        val reopened = QuizLibrary(folder)
        assertEquals("Bob", reopened["pack-pop-rock-two"]?.quiz?.slots?.single()?.answer)
        assertEquals("Pop & Rock", reopened.additions.single().title)
        assertTrue(reopened.remove("pack-pop-rock"))
        assertNull(reopened["pack-pop-rock-one"])
        assertEquals(emptyList(), QuizLibrary(folder).additions)
    }

    @Test
    fun `lists quizzes by category, then subcategory, with those without one last`() {
        library.add("""{"name": "Sport", "quizzes": [
            {"title": "A", "category": "Made up", "slots": [{"answer": "Ann"}]},
            {"title": "B", "category": "Made up", "subcategory": " ", "slots": [{"answer": "Ann"}]},
            {"title": "C", "category": "Made up", "subcategory": "NBA", "slots": [{"answer": "Ann"}]},
            {"title": "D", "category": "Made up", "subcategory": "Football", "slots": [{"answer": "Ann"}]}
        ]}""")
        val listed = QuizLibrary(folder).all().map { it.summary() }.filter { it.category == "Made up" }
        assertEquals(listOf("D" to "Football", "C" to "NBA", "A" to null, "B" to null), listed.map { it.title to it.subcategory })
    }

    @Test
    fun `quizzes without a difficulty are medium, and ratings survive a restart`() {
        library.add("""{"name": "Rated", "quizzes": [
            {"title": "A", "category": "Rated", "difficulty": "hard", "slots": [{"answer": "Ann"}]},
            {"title": "B", "category": "Rated", "slots": [{"answer": "Ann"}]}
        ]}""")
        val rated = QuizLibrary(folder).all().map { it.summary() }.filter { it.category == "Rated" }
        assertEquals(listOf(Difficulty.HARD, Difficulty.MEDIUM), rated.map { it.difficulty })
    }

    @Test
    fun `a new pack takes over the quizzes it shares with others, which go once they're empty`() {
        library.add(pack)
        library.add("""{"title": "One", "slots": [{"answer": "Ann"}]}""")
        library.add("""{"name": "Pop", "quizzes": [{"title": "One", "source": "Newer", "slots": [{"answer": "Ann"}]}, {"title": "Two", "slots": [{"answer": "Cat"}]}]}""")
        val packs = { QuizLibrary(folder).additions.filter { it.isPack }.associate { it.title to it.quizzes.map { quiz -> quiz.quiz.title } } }
        assertEquals(mapOf("Pop" to listOf("One", "Two"), "Pop & Rock" to listOf("Two")), packs())
        assertNotNull(library["my-one"])
        library.add("""{"name": "Rock", "quizzes": [{"title": "Two", "slots": [{"answer": "Bob"}]}]}""")
        assertEquals(setOf("Pop", "Rock"), packs().keys)
    }

    @Test
    fun `nothing from a pack is added if any of it is broken`() {
        val error = assertFailsWith<InvalidQuiz> { library.add(pack.replace("\"Two\"", "\"one!\"").replace("Bob", "?")) }
        assertEquals(2, error.problems.size)
        assertFailsWith<InvalidQuiz> { library.add("""{"name": "Empty", "quizzes": []}""") }
        assertEquals(emptyList(), library.additions)
    }

    @Test
    fun `a folder becomes a pack, unless a short name fits two answers`() {
        val beatles = folder.resolve("Beatles").apply { mkdirs() }
        beatles.resolve("a.json").writeText("""{"title": "Names", "slots": [{"answer": "John Lennon"}, {"answer": "Ringo Starr"}]}""")
        val made = Pack.fromFolder(beatles)
        assertEquals("Beatles", made.name)
        assertEquals(made, QuizFormat.pack(QuizFormat.write(made)))
        beatles.resolve("b.json").writeText("""{"title": "Kids", "slots": [{"answer": "Sean Lennon", "accept": ["Beatle"]}, {"answer": "Zak Starkey", "accept": ["Beatle"]}]}""")
        assertContains(assertFailsWith<InvalidQuiz> { Pack.fromFolder(beatles) }.problems.single(), "Beatle")
    }

    @Test
    fun `built-in quizzes can't be removed, and a damaged file is skipped`() {
        assertFalse(library.remove("countries-africa"))
        folder.resolve("bad.json").writeText("{")
        assertNotNull(QuizLibrary(folder)["countries-africa"])
    }

    @Test
    fun `a save that was cut off leaves the last good copy`() {
        library.add("""{"title": "Mine", "slots": [{"answer": "One"}]}""")
        // What's left if the power goes halfway through saving a newer version.
        folder.resolve("my-mine.json.new").writeText("""{"title": "Mi""")
        assertEquals(listOf("Mine"), QuizLibrary(folder).additions.map { it.title })
        library.add("""{"title": "Mine", "slots": [{"answer": "One"}, {"answer": "Two"}]}""")
        assertEquals(listOf("my-mine.json"), folder.list()!!.toList())
        assertEquals(2, QuizLibrary(folder)["my-mine"]!!.quiz.slots.size)
    }
}
