package rattleoff

import kotlin.test.Test
import kotlin.test.assertEquals

class AnswerMatcherTest {
    private fun matcher(vararg slots: Slot) = AnswerMatcher(Quiz("Test", slots = slots.toList()))
    private fun matcher(vararg answers: String) = matcher(*answers.map { Slot(it) }.toTypedArray())
    private fun AnswerMatcher.enter(guess: String) = match(guess, Entry.ENTER, emptySet())
    private fun AnswerMatcher.typing(guess: String, found: Set<Int> = emptySet()) = match(guess, Entry.TYPING, found)

    @Test
    fun `ignores case, accents, punctuation and spacing`() {
        val matcher = matcher("Côte d'Ivoire", "King's Cross St. Pancras", "Elephant & Castle", "Guinea-Bissau", "The Gambia")
        assertEquals(setOf(0), matcher.typing("cote divoire"))
        assertEquals(setOf(1), matcher.typing("kings cross saint pancras"))
        assertEquals(setOf(2), matcher.typing("elephant and castle"))
        assertEquals(setOf(3), matcher.typing("guinea bissau"))
        assertEquals(setOf(4), matcher.typing("gambia"))
    }

    @Test
    fun `one guess fills every slot with that answer, including by its other spellings`() {
        val matcher = matcher(Slot("Edgware Road", listOf("Edgware Rd")), Slot("Angel"), Slot("Edgware Road"))
        assertEquals(setOf(0, 2), matcher.typing("edgware road"))
        assertEquals(setOf(0, 2), matcher.typing("edgware rd"))
    }

    @Test
    fun `a spelling that fits two answers is ignored`() {
        val matcher = matcher(Slot("LeBron James", listOf("James", "LeBron")), Slot("James Harden", listOf("James", "Harden")))
        assertEquals(emptySet(), matcher.enter("james"))
        assertEquals(setOf(0), matcher.enter("lebron"))
        assertEquals(setOf("James"), matcher.ambiguous)
    }

    @Test
    fun `a surname fills everyone who shares it`() {
        val matcher = matcher(Slot("Karl Malone", listOf("Malone")), Slot("Moses Malone", listOf("Malone")), Slot("Bob Cousy", listOf("Cousy")))
        assertEquals(emptySet(), matcher.ambiguous)
        assertEquals(setOf(0, 1), matcher.typing("malone"))
        assertEquals(setOf(0, 1), matcher.enter("mallone"))
        assertEquals(setOf(1), matcher.typing("moses malone"))
    }

    @Test
    fun `an answer beats another answer's spelling`() {
        val matcher = matcher(Slot("Congo"), Slot("DR Congo", listOf("Congo")))
        assertEquals(setOf(0), matcher.enter("congo"))
    }

    @Test
    fun `waits mid-word when a longer answer is still possible`() {
        val matcher = matcher("Niger", "Nigeria")
        assertEquals(emptySet(), matcher.typing("niger"))
        assertEquals(setOf(0), matcher.match("niger", Entry.PAUSED, emptySet()))
        assertEquals(setOf(0), matcher.typing("niger", found = setOf(1)))
    }

    @Test
    fun `forgives small typos only on enter`() {
        val matcher = matcher("Tottenham Court Road", "Holborn")
        assertEquals(emptySet(), matcher.typing("tottenam court raod"))
        assertEquals(setOf(0), matcher.enter("tottenam court raod"))
        assertEquals(setOf(1), matcher.enter("holbron"))
        assertEquals(emptySet(), matcher.enter("holding"))
    }

    @Test
    fun `never mistakes one real answer for another`() {
        assertEquals(emptySet(), matcher("Iran").enter("iraq"))
        assertEquals(emptySet(), matcher("Australia").enter("austria"))
        assertEquals(emptySet(), matcher("Slovakia").enter("slovenia"))
        // One letter from both, so there's no telling which was meant.
        assertEquals(emptySet(), matcher("Zambia", "Gambia").enter("ambia"))
    }

    @Test
    fun `empty guesses match nothing`() {
        assertEquals(emptySet(), matcher("Oval").enter("  !"))
    }
}
