package rattleoff

import java.io.File

/** A quiz plus how the library knows it. */
class LibraryQuiz(
    val id: String,
    val quiz: Quiz,
    /** For a category with a new prompt every round. This is only its cover until there's one [dealt], which makes the quiz to play. */
    val dealer: Dealer? = null,
    private val dealt: TaggedList.Dealt? = null,
) {
    constructor(dealer: Dealer) : this(dealer.id, Dealer.coverFor(dealer), dealer)

    /** Slow to make on a TV, and only needed for the quiz being played. */
    val matcher: Matcher by lazy { dealt ?: AnswerMatcher(quiz) }
    val isDealt get() = dealt != null

    /** What to name, for the middle of a sentence, if it was dealt. */
    val asking get() = dealt?.text

    /** What was dealt, a part at a time. */
    val parts get() = dealt?.prompt?.parts().orEmpty()

    /** The same category with a new prompt, or the quiz itself if it always asks the same. */
    fun deal(options: Options) = dealer?.deal(options)?.let { LibraryQuiz(id, it.quiz, dealer, it) } ?: this

    /** What the answer in a slot is remembered as. */
    fun nameOf(slot: Int) = dealt?.listNameOf(slot) ?: quiz.slots[slot].answer

    fun allows(options: Options) = if (dealer == null) !options.hard && quiz.allows(options) else options.target in quiz.targets && options.clues

    val subcategory = quiz.subcategory?.trim()?.ifEmpty { null }
}

/** Something people added: a pack, or a single quiz they made. */
class Addition(val id: String, val title: String, val isPack: Boolean, val quizzes: List<LibraryQuiz>)

/** The built-in quizzes, plus the packs and quizzes people have added, which are kept in [addedDir]. */
class QuizLibrary(private val addedDir: File) {
    private val builtIn = loadBuiltIn() + Dealer.all().map(::LibraryQuiz)
    private val builtInById = builtIn.associateBy { it.id }
    private val added = loadAdded()

    val additions: List<Addition> get() = added.values.sortedBy { it.title }

    fun all(): List<LibraryQuiz> = (builtIn + added.values.flatMap { it.quizzes })
        .sortedWith(compareBy<LibraryQuiz> { it.quiz.category }.thenBy(nullsLast()) { it.subcategory }.thenBy { it.dealer !is Dealer.Surprise }.thenBy { it.quiz.title })

    operator fun get(id: String): LibraryQuiz? = builtInById[id] ?: added.values.firstNotNullOfOrNull { pack -> pack.quizzes.find { it.id == id } }

    /**
     * Saves a pack, or a pasted quiz. The same name replaces the earlier version, and a pack takes over any
     * quizzes it shares with other packs, so that packs can be split up or rearranged. Any that are built in are left out. Throws [InvalidQuiz] if it can't be played.
     */
    fun add(text: String): Addition {
        val file = QuizFormat.withoutChatter(text)
        val addition: Addition
        val saved: String
        if (QuizFormat.isPack(file)) {
            val pack = QuizFormat.pack(file)
            addition = additionOf(pack)
            saved = QuizFormat.write(pack)
        } else {
            val quiz = QuizFormat.quiz(file)
            addition = additionOf(quiz)
            saved = QuizFormat.write(quiz)
        }
        fileFor(addition.id).swapIn(saved)
        added[addition.id] = addition
        if (addition.isPack) {
            takeOver(addition.quizzes, added.values.filter { it.id != addition.id })
            removeBuiltIn()
        }
        return addition
    }

    /** Takes quizzes that are now built in out of the packs people added, so they don't show twice. */
    fun removeBuiltIn() = takeOver(builtIn, added.values.toList())

    private fun takeOver(quizzes: List<LibraryQuiz>, others: List<Addition>) {
        for (other in others.filter { it.isPack }) {
            val left = other.quizzes.filter { old -> quizzes.none { it.quiz.isVersionOf(old.quiz) } }
            if (left.size == other.quizzes.size) continue
            if (left.isEmpty()) {
                remove(other.id)
            } else {
                fileFor(other.id).swapIn(QuizFormat.write(Pack(other.title, left.map { it.quiz })))
                added[other.id] = Addition(other.id, other.title, isPack = true, left)
            }
        }
    }

    fun remove(id: String): Boolean {
        added.remove(id) ?: return false
        fileFor(id).delete()
        return true
    }

    private fun fileFor(id: String) = File(addedDir, "$id.json")

    private fun additionOf(pack: Pack): Addition {
        val id = "pack-${slugOf(pack.name)}"
        return Addition(id, pack.name, isPack = true, pack.quizzes.map { LibraryQuiz("$id-${slugOf(it.title)}", it) })
    }

    private fun additionOf(quiz: Quiz): Addition {
        val id = "my-${slugOf(quiz.title).ifEmpty { "quiz" }}"
        return Addition(id, quiz.title, isPack = false, listOf(LibraryQuiz(id, quiz)))
    }

    private fun loadBuiltIn(): List<LibraryQuiz> =
        resource("quizzes/index.txt").lines().filter { it.isNotBlank() }
            .map { name -> LibraryQuiz(name.removeSuffix(".json"), QuizFormat.builtIn(resource("quizzes/$name"))) }

    private fun loadAdded(): MutableMap<String, Addition> =
        addedDir.listFiles { file -> file.extension == "json" }.orEmpty().mapNotNull { file ->
            // One damaged file shouldn't stop the app from opening.
            runCatching {
                val text = file.readText()
                if (QuizFormat.isPack(text)) additionOf(QuizFormat.pack(text)) else additionOf(QuizFormat.quiz(text))
            }.getOrNull()
        }.associateByTo(mutableMapOf()) { it.id }
}
