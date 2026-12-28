package rattleoff

import kotlinx.serialization.Serializable

private val SECONDS = 10..3600
private val SLOTS = 1..300
private const val MAX_TEXT = 100

/** One quiz file. Lists and maps share this format: a map quiz simply has a [map] and positioned slots. */
@Serializable
data class Quiz(
    val title: String,
    val category: String = "My quizzes",
    val seconds: Int = 300,
    val answerLabel: String = "Answer",
    val hintLabel: String? = null,
    val source: String? = null,
    val map: QuizMap? = null,
    val slots: List<Slot>,
) {
    /** Everything that stops this quiz being playable, in words its author can act on. */
    fun problems(): List<String> = buildList {
        if (title.isBlank()) add("The quiz needs a title.")
        if (title.length > MAX_TEXT) add("The title is too long.")
        if (seconds !in SECONDS) add("The time limit must be between ${SECONDS.first} and ${SECONDS.last} seconds.")
        if (slots.size !in SLOTS) add("A quiz needs between ${SLOTS.first} and ${SLOTS.last} answers, this has ${slots.size}.")
        slots.forEachIndexed { index, slot ->
            val label = "Answer ${index + 1}"
            if (AnswerMatcher.keyOf(slot.answer).isEmpty()) add("$label (\"${slot.answer}\") has no letters or numbers to type.")
            if (slot.answer.length > MAX_TEXT) add("$label is too long.")
            if (map != null && (slot.x == null || slot.y == null)) add("$label needs an x and y position on the map.")
        }
    }
}

/** One blank to fill in. Slots sharing the same [answer] are all filled by a single guess. */
@Serializable
data class Slot(
    val answer: String,
    val accept: List<String> = emptyList(),
    val hint: String? = null,
    val x: Double? = null,
    val y: Double? = null,
    /** An area of the map to colour in, as an SVG path. Without one, a map slot is a dot. */
    val shape: String? = null,
)

/** The backdrop for a map quiz. Slot positions use the same [width] by [height] coordinates. */
@Serializable
data class QuizMap(
    val width: Double,
    val height: Double,
    /** Areas that aren't part of the quiz, as an SVG path. */
    val land: String? = null,
    val paths: List<MapPath> = emptyList(),
    val insets: List<Inset> = emptyList(),
)

/** A zoomed-in copy of the [from] part of a map, drawn in a [box] somewhere empty. */
@Serializable
data class Inset(val box: Box, val from: Box, val land: String? = null)

@Serializable
data class Box(val x: Double, val y: Double, val width: Double, val height: Double)

@Serializable
data class MapPath(val color: String, val width: Double, val points: List<List<Double>>)
