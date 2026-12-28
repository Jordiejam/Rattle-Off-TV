package rattleoff

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

@Serializable
data class Record(val name: String, val score: Int, val millis: Long) {
    fun beats(other: Record?) = other == null || score > other.score || (score == other.score && millis < other.millis)
}

/** The best result on this TV for each quiz. */
class Records(private val file: File) {
    private val best: MutableMap<String, Record> =
        runCatching { Json.decodeFromString(FORMAT, file.readText()) }.getOrDefault(emptyMap()).toMutableMap()

    operator fun get(quizId: String): Record? = best[quizId]

    /** Returns true if this is a new best. */
    fun submit(quizId: String, record: Record): Boolean {
        if (record.score == 0 || !record.beats(best[quizId])) return false
        best[quizId] = record
        file.absoluteFile.parentFile.mkdirs()
        file.writeText(Json.encodeToString(FORMAT, best))
        return true
    }

    fun forget(quizId: String) {
        if (best.remove(quizId) != null) file.writeText(Json.encodeToString(FORMAT, best))
    }

    private companion object {
        val FORMAT = MapSerializer(String.serializer(), Record.serializer())
    }
}
