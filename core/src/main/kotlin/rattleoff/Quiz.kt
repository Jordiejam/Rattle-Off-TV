package rattleoff

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private val SECONDS = 10..3600
private val SLOTS = 1..300
/** Far more fit when they're not all on screen as blanks. */
private val SLOTS_TO_PICK_FROM = 1..2000
private const val MAX_TEXT = 100
/** Marks a missing word in a hint. */
private const val GAP = "__"

/** How hard a quiz is, for choosing between them. It doesn't change how it plays. */
@Serializable
enum class Difficulty {
    @SerialName("easy") EASY,
    @SerialName("medium") MEDIUM,
    @SerialName("hard") HARD,
}

/** One quiz file. Lists and maps share this format: a map quiz simply has a [map] and positioned slots. */
@Serializable
data class Quiz(
    val title: String,
    val category: String = "My quizzes",
    /** A narrower group within the category, such as NBA within Sport. */
    val subcategory: String? = null,
    val difficulty: Difficulty = Difficulty.MEDIUM,
    /** With [targets], the time for the smallest of them. */
    val seconds: Int = 300,
    val answerLabel: String = "Answer",
    val hintLabel: String? = null,
    val source: String? = null,
    val map: QuizMap? = null,
    /** For naming any few of a long list instead of all of it: how many, as choices such as 5, 10 and 20. */
    val targets: List<Int> = emptyList(),
    /** For answers that are too easy to guess at: players pick a blank by its hint, and an answer only counts for that one. */
    val pickClue: Boolean = false,
    /** For playing a few of a long list at a time: how many to pick at random each round. */
    val draw: Int? = null,
    val slots: List<Slot>,
) {
    /** Whether scores at this and [other] compare: the same quiz, even if it has moved to another category or been rated again. */
    fun playsLike(other: Quiz?) =
        other != null && copy(category = other.category, subcategory = other.subcategory, difficulty = other.difficulty) == other

    val hasObscure get() = targets.isNotEmpty() && slots.any { it.known }

    /** Whether it has hints that it can be played without. In a fill-in-the-blanks quiz, or one with [pickClue] or a [draw], they're the question. */
    val hasClues get() = !pickClue && draw == null && targets.isEmpty() && map == null && slots.any { it.hint != null } && slots.none { it.hint.orEmpty().contains(GAP) }

    /** Whether [other] is another version of this quiz, such as one with its map redrawn. */
    fun isVersionOf(other: Quiz) = title == other.title && slots.map { it.answer } == other.slots.map { it.answer }

    /** Everything that stops this quiz being playable, in words its author can act on. */
    fun problems(): List<String> = buildList {
        if (title.isBlank()) add("The quiz needs a title.")
        if (title.length > MAX_TEXT) add("The title is too long.")
        if (seconds !in SECONDS) add("The time limit must be between ${SECONDS.first} and ${SECONDS.last} seconds.")
        val sizes = if (targets.isEmpty() && draw == null) SLOTS else SLOTS_TO_PICK_FROM
        if (slots.size !in sizes) add("A quiz needs between ${sizes.first} and ${sizes.last} answers, this has ${slots.size}.")
        if (targets.isNotEmpty()) {
            if (targets.any { it !in 1..minOf(slots.size, SLOTS.last) }) add("Each target must be at least 1, and no more than there are answers.")
            if (targets != targets.distinct().sorted()) add("The targets must go up in order.")
            if (map != null) add("A map quiz can't have targets.")
            if (hasObscure && slots.count { !it.known } < targets.last()) add("There are too few answers that aren't marked as known.")
            slots.groupBy { AnswerMatcher.keyOf(it.answer) }.values.filter { it.size > 1 }
                .forEach { add("\"${it.first().answer}\" is in the list twice.") }
        }
        if (pickClue) {
            if (targets.isNotEmpty()) add("A quiz where you pick a clue can't have targets.")
            if (map != null) add("A quiz where you pick a clue can't have a map.")
            if (slots.any { !it.hasClue }) add("Every answer needs a hint or picture if players are to pick a clue.")
        }
        if (draw != null) {
            if (draw !in 1..minOf(slots.size - 1, SLOTS.last)) add("The draw must be at least 1, and fewer than there are answers.")
            if (targets.isNotEmpty()) add("A quiz with a draw can't have targets.")
            if (map == null && slots.any { !it.hasClue }) add("Every answer needs a hint or picture if only some are drawn.")
        }
        if (slots.any { it.whole != null && it.picture == null }) add("Only a close-up can have a whole picture.")
        if (slots.any { (it.whole?.credit?.length ?: 0) > MAX_TEXT }) add("A picture's credit is too long.")
        val pictures = slots.mapNotNull { it.picture } + slots.mapNotNull { it.whole?.picture }
        if (pictures.isNotEmpty() && (targets.isNotEmpty() || map != null)) add("A quiz with targets or a map can't have pictures.")
        pictures.filter { !Pictures.has(it) }.forEach { add("The app has no picture called \"$it\".") }
        slots.forEachIndexed { index, slot ->
            val label = "Answer ${index + 1}"
            if (AnswerMatcher.keyOf(slot.answer).isEmpty()) add("$label (\"${slot.answer}\") has no letters or numbers to type.")
            if (slot.answer.length > MAX_TEXT) add("$label is too long.")
            if (map != null && (slot.x == null || slot.y == null)) add("$label needs an x and y position on the map.")
        }
    }
}

/** One blank to fill in. Slots sharing the same [answer] are all filled by a single guess, unless players pick a clue. */
@Serializable
data class Slot(
    val answer: String,
    val accept: List<String> = emptyList(),
    val hint: String? = null,
    /** One of the app's own [Pictures] to show as a clue, such as "flags/fr.webp". */
    val picture: String? = null,
    /** The whole of what [picture] is a close-up of, shown when the round ends. */
    val whole: WholePicture? = null,
    /** Too well known to count in obscure mode. A quiz with none of these doesn't offer it. */
    val known: Boolean = false,
    val x: Double? = null,
    val y: Double? = null,
    /** An area of the map to colour in, as an SVG path. Without one, a map slot is a dot. */
    val shape: String? = null,
    /** Where to place a leader-line label beside a diagram shape instead of writing inside it. */
    val callout: Callout? = null,
) {
    val hasClue get() = !hint.isNullOrBlank() || picture != null
}

/** A [picture], and the part of it the close-up showed: how far across and down it starts, and its size, as fractions of the whole. */
@Serializable
data class WholePicture(
    val picture: String,
    val x: Double,
    val y: Double,
    val size: Double,
    /** Who to thank for it, such as "Jane Smith, CC BY 2.0", in small print once it has zoomed out. */
    val credit: String? = null,
)

/** The backdrop for a map quiz. Slot positions use the same [width] by [height] coordinates. */
@Serializable
data class QuizMap(
    val width: Double,
    val height: Double,
    /** Areas that aren't part of the quiz, as an SVG path. */
    val land: String? = null,
    /** A backdrop in its own colours, whatever the theme, such as a game's board. Its areas stay clear until they're found. */
    val art: List<Art> = emptyList(),
    /** A light colour to write names in, for art that's dark. Without one they're black. */
    val ink: String? = null,
    val paths: List<MapPath> = emptyList(),
    val insets: List<Inset> = emptyList(),
    /** Labelled reference cells (such as the periodic table) kept visible underneath drawn markers. */
    val cells: List<MapCell> = emptyList(),
    /** Shows drawn slots in a compact list beside the map instead of writing full names inside tiny shapes. */
    val sideList: Boolean = false,
)

/** A zoomed-in copy of the [from] part of a map, drawn in a [box] somewhere empty. */
@Serializable
data class Inset(val box: Box, val from: Box, val land: String? = null)

@Serializable
data class Box(val x: Double, val y: Double, val width: Double, val height: Double)

/** A reference grid cell with a centred [label] (and optional small [sub] in its top-left corner). */
@Serializable
data class MapCell(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val label: String,
    val sub: String? = null,
    val dashed: Boolean = false,
)

/** A leader-line callout pointing from a slot's (x, y) anchor through [elbow] to a label at ([x], [y]). */
@Serializable
data class Callout(val x: Double, val y: Double, val elbow: Double, val side: String = "left")

/** A solid (or stroked) piece of a picture, as an SVG path. */
@Serializable
data class Art(val color: String, val path: String, val stroke: String? = null, val width: Double? = null)

@Serializable
data class MapPath(val color: String, val width: Double, val points: List<List<Double>>)
