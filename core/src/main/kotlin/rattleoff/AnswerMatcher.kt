package rattleoff

import java.text.Normalizer
import kotlin.math.abs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** How the guess was sent, which decides how forgiving to be. */
@Serializable
enum class Entry {
    /** Mid-word. "Niger" waits, because the player may be on their way to "Nigeria". */
    @SerialName("typing") TYPING,

    /** Stopped typing, so "Niger" means Niger. */
    @SerialName("paused") PAUSED,

    /** Pressed enter, so small typos are forgiven. */
    @SerialName("enter") ENTER,
}

/** Decides which slots of a quiz a typed guess fills. */
class AnswerMatcher(quiz: Quiz) {
    private val slotsByKey: Map<String, Set<Int>>

    /** Accepted spellings ignored because they would fit more than one answer. There are none if players pick a clue, as that settles which, or in a picture quiz. */
    val ambiguous: Set<String>

    init {
        val answers = quiz.slots.withIndex().groupBy({ keyOf(it.value.answer) }, { it.index })
        // Pictures that look the same, such as two flags, list each other's names so that either one fills both.
        val shareable = quiz.pickClue || quiz.slots.all { it.picture != null }
        val spellings = quiz.slots
            .flatMap { slot -> slot.accept.map { Spelling(it, keyOf(it), keyOf(slot.answer)) } }
            .filter { it.key.isNotEmpty() && it.key != it.answerKey }
        val (clear, unclear) = spellings.groupBy { it.key }.values.partition { same ->
            shareable || (same.first().key !in answers && same.distinctBy { it.answerKey }.size == 1)
        }
        slotsByKey = answers.mapValues { it.value.toSet() } +
            clear.associate { same ->
                val key = same.first().key
                key to same.flatMap { answers.getValue(it.answerKey) }.toSet() + answers[key].orEmpty()
            }
        ambiguous = unclear.map { it.first().text }.toSet()
    }

    /** The slots this guess names, whether or not they were already found. Empty means no match. */
    fun match(guess: String, entry: Entry, found: Set<Int>): Set<Int> {
        val key = keyOf(guess)
        if (key.isEmpty()) return emptySet()
        val exact = slotsByKey[key]
        return when {
            exact == null -> if (entry == Entry.ENTER) closest(key) else emptySet()
            entry == Entry.TYPING && startsAnother(key, exact, found) -> emptySet()
            else -> exact
        }
    }

    private fun startsAnother(key: String, exact: Set<Int>, found: Set<Int>) = slotsByKey.any { (other, slots) ->
        other.length > key.length && other.startsWith(key) && slots != exact && !found.containsAll(slots)
    }

    /** The single nearest answer within its typo allowance, or nothing if two are equally near. */
    private fun closest(key: String): Set<Int> {
        val near = slotsByKey
            .filterKeys { abs(it.length - key.length) <= typosAllowed(it) }
            .map { (other, slots) -> Candidate(slots, typos(key, other), typosAllowed(other)) }
            .filter { it.typos <= it.allowed }
        val best = near.minOfOrNull { it.typos } ?: return emptySet()
        return near.filter { it.typos == best }.map { it.slots }.distinct().singleOrNull() ?: emptySet()
    }

    private class Spelling(val text: String, val key: String, val answerKey: String)
    private class Candidate(val slots: Set<Int>, val typos: Int, val allowed: Int)

    companion object {
        private val ACCENTS = Regex("\\p{M}+")
        private val APOSTROPHES = Regex("['’‘`]")
        private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")
        private val SAME_WORD = mapOf("saint" to "st", "mount" to "mt")

        /** Text reduced to what matters: no case, accents, punctuation, spaces or leading "the". */
        fun keyOf(text: String): String {
            val words = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
                .replace(ACCENTS, "")
                .replace(APOSTROPHES, "")
                .replace("&", " and ")
                .split(SEPARATORS)
                .filter { it.isNotEmpty() }
                .map { SAME_WORD[it] ?: it }
            val meaningful = if (words.size > 1 && words.first() == "the") words.drop(1) else words
            return meaningful.joinToString("")
        }

        /** Strict on purpose: Iran/Iraq and Austria/Australia must never pass for each other. */
        private fun typosAllowed(key: String) = when {
            key.length < 5 -> 0
            key.length < 10 -> 1
            else -> 2
        }

        /** Edit distance, counting two swapped letters as a single typo. */
        private fun typos(a: String, b: String): Int {
            var beforeLast = IntArray(b.length + 1)
            var last = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val row = IntArray(b.length + 1)
                row[0] = i
                for (j in 1..b.length) {
                    val change = if (a[i - 1] == b[j - 1]) 0 else 1
                    row[j] = minOf(last[j] + 1, row[j - 1] + 1, last[j - 1] + change)
                    if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                        row[j] = minOf(row[j], beforeLast[j - 2] + 1)
                    }
                }
                beforeLast = last
                last = row
            }
            return last[b.length]
        }
    }
}
