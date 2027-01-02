package rattleoff

/** Makes the prompts for a category that has a new one every round. */
abstract class Dealer(val title: String, val id: String) {
    private val recent = ArrayDeque<Prompt>()

    /** The list that the next prompt comes from, which takes a moment to load the first time. */
    abstract val list: TaggedList

    /** Loads what the next prompt needs, so that nobody is held up later. */
    fun warmUp() {
        list
    }

    /** [sharing] is how many people can't use each other's answers. */
    fun deal(options: Options, sharing: Int = 1): TaggedList.Dealt {
        val target = options.target.takeUnless { options.potato } ?: LONG_ENOUGH
        val from = list
        val prompt = from.deal(options.hard, target, recent.toSet(), options.obscure, sharing)
        recent.addLast(prompt)
        if (recent.size > REMEMBERED) recent.removeFirst()
        moveOn()
        return from.quizFor(prompt, TARGETS, SECONDS)
    }

    protected open fun moveOn() = Unit

    /** From one list. */
    class Category(rules: ListRules) : Dealer(rules.title, "deal-${rules.id}") {
        override val list by lazy { TaggedList.load(rules) }
    }

    /** From any of the lists, never the same one twice running. */
    class Surprise(private val categories: List<Category>) : Dealer("Surprise me", "deal-surprise") {
        @Volatile private var next = categories.random()
        override val list get() = next.list

        override fun moveOn() {
            next = (categories - next).random()
        }
    }

    companion object {
        private val TARGETS = listOf(5, 10, 20)
        /** How many answers there should be for a game of hot potato. */
        private const val LONG_ENOUGH = 10
        private const val SECONDS = 60
        private const val REMEMBERED = 40

        /** One for each list, and one for any of them. */
        fun all(): List<Dealer> {
            val categories = TaggedList.rules().map(::Category)
            return listOf(Surprise(categories)) + categories
        }

        /** Stands for [dealer] in the library, until there's a prompt. */
        fun coverFor(dealer: Dealer) = Quiz(title = dealer.title, category = TaggedList.CATEGORY, subcategory = "New every time", seconds = SECONDS, targets = TARGETS, slots = emptyList())
    }
}
