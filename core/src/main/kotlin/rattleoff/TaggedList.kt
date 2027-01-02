package rattleoff

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One thing that can be asked for, such as mammals: whatever has [value] in its [column] of the list.
 * It's worded with whichever of these it has: a [noun] of its own, or words [before] or [after] another.
 */
@Serializable
data class Tag(
    val column: String,
    val value: String,
    val noun: String? = null,
    val before: String? = null,
    val after: String? = null,
    /** What's said of an answer without it, after its name: "isn't a mammal". */
    val why: String,
)

/** How prompts are made from one of the lists in the lists folder. */
@Serializable
data class ListRules(
    val id: String,
    val title: String,
    /** What they all are, for a prompt without a noun of its own: "animals". */
    val things: String,
    val answerLabel: String,
    val source: String,
    val tags: List<Tag>,
    /** The columns that make sense together, for hard prompts. One can be [LETTER]. */
    val pairs: List<List<String>>,
    /** Columns whose tags only make sense with another, such as colours. */
    val notAlone: List<String> = emptyList(),
) {
    companion object {
        const val LETTER = "letter"
    }
}

/** What to name: everything with all of these [tags] that begins with [letter], if there is one. */
data class Prompt(val tags: List<Tag>, val letter: Char? = null) {
    /** "mammals that live wild in Africa" */
    fun text(things: String) = (tags.mapNotNull { it.before }.asReversed() + (tags.firstNotNullOfOrNull { it.noun } ?: things) + listOfNotNull(letterText) + tags.mapNotNull { it.after })
        .joinToString(" ")

    private val letterText get() = letter?.let { "beginning with $it" }
}

/**
 * One long list of things with tags, such as animals. The best known come first, which settles who gets a shared name.
 * Some tags aren't known for the more obscure ones. Those are never guessed at.
 */
class TaggedList(val rules: ListRules, text: String) {
    /** [fits] and [unsure] have a bit for each of the rules' tags. One that [isTooKnown] doesn't count in obscure mode. */
    class Item(val names: List<String>, val isWellKnown: Boolean, val fame: Int, internal val isTooKnown: Boolean, internal val fits: Long, internal val unsure: Long) {
        val name get() = names.first()
        internal val letters by lazy { names.mapNotNullTo(mutableSetOf(), ::letterOf) }
    }

    /** Tags are asked about by their place in the rules. */
    private class Asked(val mask: Long, val letter: Char?)

    val items: List<Item>
    private val wellKnown: List<Item>

    /** The items with each name, the best known first. */
    private val byKey: Map<String, List<Int>>

    init {
        val lines = text.lineSequence().filter { it.isNotEmpty() }.iterator()
        val columns = lines.next().split('\t')
        val places = rules.tags.map { columns.indexOf(it.column).also { at -> check(at >= 0) { "${rules.id} has no ${it.column}" } } }
        val (others, tooKnown, wikipedias, from) = listOf("other names", "too known", "wikipedias", "from").map(columns::lastIndexOf)
        // Instruments have a column of their own called "from", for the part of the world.
        val used = places.distinct()
        items = lines.asSequence().map { line ->
            val cells = line.split('\t')
            val values = used.associateWith { cells[it].split('+') }
            var fits = 0L
            var unsure = 0L
            rules.tags.forEachIndexed { index, tag ->
                val has = values.getValue(places[index])
                if (tag.value in has) fits = fits or (1L shl index)
                else if (UNKNOWN in has) unsure = unsure or (1L shl index)
            }
            Item(listOf(cells[0]) + cells[others].split('|').filter { it.isNotEmpty() }, cells[from] == BY_HAND, cells[wikipedias].toIntOrNull() ?: 0, cells[tooKnown] == "yes", fits, unsure)
        }.sortedWith(compareByDescending<Item> { it.isWellKnown }.thenByDescending { it.fame }).toList()
        wellKnown = items.takeWhile { it.isWellKnown }
        val byKey = HashMap<String, List<Int>>(items.size * 3)
        items.forEachIndexed { index, item ->
            for (name in item.names) {
                val key = AnswerMatcher.keyOf(name)
                if (key.isEmpty()) continue
                val before = byKey[key]
                if (before == null) byKey[key] = listOf(index) else if (index !in before) byKey[key] = before + index
            }
        }
        this.byKey = byKey
    }

    private val wellKnownKeys = byKey.filterValues { items[it.first()].isWellKnown }

    /** By length, as a typo only changes that by one or two. */
    private val keysByLength by lazy { byKey.keys.groupBy { it.length } }

    /** Every prompt there's enough to say about, by kind: a column for an easy one, or a pair of them. */
    private val easy by lazy { (rules.tags.map { it.column }.distinct() - rules.notAlone.toSet() + ListRules.LETTER).map { promptsFor(listOf(it)) } }
    private val hard by lazy { rules.pairs.map(::promptsFor) }

    private fun promptsFor(columns: List<String>): List<Prompt> {
        val letters = if (ListRules.LETTER in columns) ('A'..'Z').toList() else listOf(null)
        return (columns - ListRules.LETTER).fold(listOf(emptyList<Tag>())) { made, column -> made.flatMap { tags -> rules.tags.filter { it.column == column }.map { tags + it } } }
            .flatMap { tags -> letters.map { Prompt(tags, it) } }
    }

    private fun Prompt.asked() = Asked(tags.fold(0L) { mask, tag -> mask or (1L shl rules.tags.indexOf(tag)) }, letter)

    private fun Item.fits(asked: Asked) = fits and asked.mask == asked.mask && (asked.letter == null || asked.letter in letters)

    /** Whether nobody can say: everything that's known about it fits. */
    private fun Item.isUnsure(asked: Asked) = !fits(asked) && (fits or unsure) and asked.mask == asked.mask && (asked.letter == null || asked.letter in letters)

    private fun fittingCount(prompt: Prompt) = prompt.asked().let { asked -> wellKnown.count { it.fits(asked) } }

    /** Whether there are plenty of well-known answers for naming [target], even in obscure mode if that's on, and few of those that nobody can be sure of. */
    fun isFair(prompt: Prompt, target: Int, enough: Double = ENOUGH, obscure: Boolean = false, sharing: Int = 1): Boolean {
        val asked = prompt.asked()
        val fitting = wellKnown.filter { it.fits(asked) }
        val barred = if (obscure) fitting.count { it.isTooKnown } else 0
        return fitting.size - barred >= target * (if (sharing == 1) enough else maxOf(enough, sharing * JUST_ENOUGH)) && wellKnown.count { it.isUnsure(asked) } <= fitting.size * MOST_UNSURE
    }

    /** One tag, or two if [hard]. Each kind is as likely as any other, however many prompts it has. Rather than go back to one in [avoid], it settles for slightly fewer answers. When [sharing] people can't use each other's answers, there have to be enough for all of them. */
    fun deal(hard: Boolean, target: Int, avoid: Set<Prompt> = emptySet(), obscure: Boolean = false, sharing: Int = 1): Prompt {
        val kinds = (if (hard) this.hard else easy).shuffled()
        for (enough in listOf(ENOUGH, JUST_ENOUGH)) {
            for (kind in kinds) return kind.shuffled().firstOrNull { it !in avoid && isFair(it, target, enough, obscure, sharing) } ?: continue
        }
        val all = kinds.flatten().shuffled()
        if (sharing == 1) return all.firstOrNull { isFair(it, target, obscure = obscure) } ?: all.maxBy(::fittingCount)
        // With too many people for the rest, it's one of the biggest.
        val biggest = all.map { it to fittingCount(it) }.sortedByDescending { it.second }.take(BIGGEST).map { it.first }.shuffled()
        return biggest.firstOrNull { it !in avoid } ?: biggest.first()
    }

    fun quizFor(prompt: Prompt, targets: List<Int>, seconds: Int) = Dealt(prompt, targets, seconds)

    /** A quiz with every answer to a [prompt]. Its own matcher, as an answer has to be told apart from everything else on the list. */
    inner class Dealt internal constructor(val prompt: Prompt, targets: List<Int>, seconds: Int) : Matcher {
        private val asked = prompt.asked()

        /** The items for each slot, the best known first. */
        private val fitting = items.indices.filter { items[it].fits(asked) }
        private val slotOf = fitting.withIndex().associate { (slot, item) -> item to slot }

        /** What to name, for the middle of a sentence. */
        val text = prompt.text(rules.things)
        val quiz = Quiz(
            title = text.replaceFirstChar { it.uppercase() },
            category = CATEGORY,
            seconds = seconds,
            answerLabel = rules.answerLabel,
            source = rules.source,
            targets = targets,
            slots = fitting.map { item -> Slot(asAnswer(nameFor(items[item])), known = items[item].isTooKnown) },
        )

        /** What the list calls the answer in a slot, which is the same whatever the prompt. */
        fun listNameOf(slot: Int) = items[fitting[slot]].name

        private fun nameFor(item: Item) = if (prompt.letter == null) item.name else item.names.first { letterOf(it) == prompt.letter }

        override fun match(guess: String, entry: Entry, found: Set<Int>): Set<Int> {
            val key = AnswerMatcher.keyOf(guess)
            if (key.isEmpty()) return emptySet()
            val item = find(key, entry) ?: return emptySet()
            val slot = slotOf[item]?.takeIf { beginsRight(key, item) } ?: return emptySet()
            if (entry == Entry.TYPING && (!items[item].isWellKnown || startsAnother(key, item, found))) return emptySet()
            return setOf(slot)
        }

        /** Why something on the list doesn't count, or null if it isn't on there at all. */
        override fun whyNot(guess: String): String? {
            val key = AnswerMatcher.keyOf(guess)
            val item = items[find(key, Entry.ENTER) ?: return null]
            val name = item.names.firstOrNull { AnswerMatcher.keyOf(it) == key } ?: item.name
            val shown = "“${asAnswer(name)}”"
            val wrong = rules.tags.withIndex().firstOrNull { (index, tag) -> tag in prompt.tags && (item.fits or item.unsure) and (1L shl index) == 0L }?.value?.why
                ?: "doesn’t begin with ${prompt.letter}".takeIf { prompt.letter != null && letterOf(name) != prompt.letter }
            return if (wrong != null) "$shown $wrong" else "Not sure about $shown, so it doesn’t count"
        }

        /** The item that a guess means. If a name is shared, the best known has it, unless another well-known one fits. */
        private fun find(key: String, entry: Entry): Int? {
            pick(byKey[key])?.let { return it }
            if (entry == Entry.TYPING) return null
            PLURALS.filter { key.endsWith(it) && key.length > it.length + 2 }.firstNotNullOfOrNull { pick(byKey[key.dropLast(it.length)]) }?.let { return it }
            if (entry != Entry.ENTER) return null
            return closest(key, wellKnownKeys) ?: key.takeIf { it.length >= SAFE_TYPOS }?.let { closest(it, byKey) }
        }

        private fun pick(sharing: List<Int>?): Int? = sharing?.let { all -> all.firstOrNull { items[it].isWellKnown && it in slotOf } ?: all.first() }

        /** Of the names within their typo allowance, one that fits if any does, then the nearest, then the best known. */
        private fun closest(key: String, among: Map<String, List<Int>>): Int? {
            var best: Int? = null
            var bestRank = Int.MAX_VALUE
            for (other in (-2..2).asSequence().flatMap { keysByLength[key.length + it].orEmpty() }) {
                val typos = AnswerMatcher.typosWithin(key, other) ?: continue
                val item = pick(among[other] ?: continue)!!
                val fits = item in slotOf && beginsRight(other, item)
                val rank = typos + if (fits) 0 else NOT_FITTING
                if (rank < bestRank || (rank == bestRank && item < best!!)) {
                    best = item
                    bestRank = rank
                }
            }
            return best
        }

        /** For a letter, it has to be a name with that letter that was meant, not another name for the same thing. */
        private fun beginsRight(key: String, item: Int) = prompt.letter == null || key.first().uppercaseChar() == prompt.letter && items[item].letters.contains(prompt.letter)

        private fun startsAnother(key: String, item: Int, found: Set<Int>) = wellKnownKeys.any { (other, sharing) ->
            other.length > key.length && other.startsWith(key) && sharing.any { it != item && slotOf[it]?.let { slot -> slot !in found } == true }
        }
    }

    companion object {
        const val CATEGORY = "Name 5"
        private const val UNKNOWN = "?"
        private const val BY_HAND = "hand"

        /** A prompt needs this many times as many well-known answers as are to be named. */
        private const val ENOUGH = 3.0
        private const val JUST_ENOUGH = 1.5
        private const val BIGGEST = 20
        /** For each well-known answer that fits, how many there can be that nobody is sure of. */
        private const val MOST_UNSURE = 0.7
        /** Names this short are too close to other words for typos in anything obscure. */
        private const val SAFE_TYPOS = 8
        private const val NOT_FITTING = 100
        private val PLURALS = listOf("s", "es")

        /** The lists have everyday words in lower case. Something like "iPhone" is left alone. */
        private fun asAnswer(name: String) = if (name.getOrNull(1)?.isUpperCase() == true) name else name.replaceFirstChar { it.uppercase() }

        private fun letterOf(name: String) = AnswerMatcher.keyOf(name).firstOrNull()?.uppercaseChar()

        fun rules(): List<ListRules> = Json.decodeFromString(resource("lists/lists.json"))

        fun load(rules: ListRules) = TaggedList(rules, resource("lists/${rules.id}.tsv"))
    }
}
