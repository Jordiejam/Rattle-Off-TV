package rattleoff

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TaggedListTest {
    private val rules = ListRules(
        "zoo", "Zoo", "animals", "Animal", "Made up",
        tags = listOf(
            Tag("group", "mammal", noun = "mammals", why = "isn’t a mammal"),
            Tag("group", "insect", noun = "insects", why = "isn’t an insect"),
            Tag("colour", "red", before = "red", why = "isn’t red"),
            Tag("africa", "yes", after = "that live wild in Africa", why = "doesn’t live wild in Africa"),
        ),
        pairs = listOf(listOf("group", "africa"), listOf("group", "letter")),
        notAlone = listOf("colour"),
    )
    private val list = TaggedList(rules, """
        name|other names|group|colour|africa|too known|wikipedias|from
        Platypus beetle|platypus|insect|red|?|no|3|wikidata
        Platypus|duck-billed platypus|mammal|?|none|no|100|hand
        Lion|king of beasts|mammal|?|yes|yes|200|hand
        Otter||mammal|?|yes|yes|90|hand
        Otter shrew||mammal|?|yes|no|10|hand
        Bat||mammal|?|?|no|80|hand
        Bongo antelope||mammal|red|yes|no|5|wikidata
        Ladybird|ladybug|insect|red+yellow|yes|no|70|hand
    """.trimIndent().replace('|', '\t'))

    private fun dealt(vararg tags: Int, letter: Char? = null) = list.quizFor(Prompt(tags.map(rules.tags::get), letter), listOf(5), 60)
    private fun TaggedList.Dealt.name(guess: String, entry: Entry = Entry.ENTER, found: Set<Int> = emptySet()) =
        match(guess, entry, found).map { quiz.slots[it].answer }.singleOrNull()

    @Test
    fun `prompts read well`() {
        assertEquals("mammals beginning with L that live wild in Africa", Prompt(listOf(rules.tags[0], rules.tags[3]), 'L').text("animals"))
        assertEquals("red insects", Prompt(listOf(rules.tags[1], rules.tags[2])).text("animals"))
        assertEquals("animals beginning with L", Prompt(emptyList(), 'L').text("animals"))
        assertEquals("Red insects", dealt(1, 2).quiz.title)
    }

    @Test
    fun `takes anything that fits, by any of its names`() {
        assertEquals("Lion", dealt(0).name("king of beasts"))
        assertEquals("Lion", dealt(0).name("lions"))
        assertEquals("Bongo antelope", dealt(0).name("bongo antelope", Entry.PAUSED))
        assertEquals("Ladybird", dealt(1, 2).name("ladybug"))
    }

    @Test
    fun `the best known has a shared name`() {
        assertEquals("Platypus", dealt(0).name("platypus"))
        assertNull(dealt(1).name("platypus"))
        assertEquals("“Platypus” isn’t an insect", dealt(1).whyNot("platypus"))
    }

    @Test
    fun `says why not, and owns up when it isn't sure`() {
        assertEquals("Not sure about “Bat”, so it doesn’t count", dealt(0, 3).whyNot("bat"))
        assertEquals("“Platypus” doesn’t live wild in Africa", dealt(0, 3).whyNot("platypus"))
        assertEquals("“Ladybug” isn’t a mammal", dealt(0).whyNot("ladybug"))
        assertNull(dealt(0).whyNot("teapot"))
    }

    @Test
    fun `a letter goes by the name that was typed`() {
        assertEquals("King of beasts", dealt(0, letter = 'K').name("king of beasts"))
        assertNull(dealt(0, letter = 'K').name("lion"))
        assertEquals("“Lion” doesn’t begin with K", dealt(0, letter = 'K').whyNot("lion"))
    }

    @Test
    fun `obscure mode allows for what's too well known`() {
        val mammals = Prompt(listOf(rules.tags[0]))
        assertEquals(setOf("Lion", "Otter"), dealt(0).quiz.slots.filter { it.known }.map { it.answer }.toSet())
        assertTrue(list.isFair(mammals, 4, enough = 1.0))
        assertTrue(list.isFair(mammals, 3, enough = 1.0, obscure = true))
        assertTrue(!list.isFair(mammals, 4, enough = 1.0, obscure = true))
    }

    @Test
    fun `mid-word it only takes what's well known, and waits for longer names`() {
        assertEquals("Lion", dealt(0).name("lion", Entry.TYPING))
        assertNull(dealt(0).name("otter", Entry.TYPING))
        assertEquals("Otter", dealt(0).name("otter", Entry.PAUSED))
        assertNull(dealt(0).name("bongo antelope", Entry.TYPING))
    }

    @Test
    fun `every category has plenty to ask`() {
        for (rules in TaggedList.rules()) {
            val list = TaggedList.load(rules)
            for (hard in listOf(false, true)) for (target in listOf(5, 10, 20)) for (obscure in listOf(false, true)) {
                val dealt = mutableSetOf<Prompt>()
                repeat(30) { dealt += list.deal(hard, target, dealt, obscure) }
                // Naming 20 obscure ones is a lot to ask of the shorter lists.
                val fewest = if (target < 20) 10 else if (obscure) 3 else 4
                val which = "${rules.title}, ${if (hard) "hard" else "easy"}, $target${if (obscure) ", obscure" else ""}"
                assertTrue(dealt.size >= fewest, "$which: only ${dealt.size}")
                assertTrue(dealt.all { list.isFair(it, target, enough = 1.5, obscure) }, which)
            }
        }
    }
}
