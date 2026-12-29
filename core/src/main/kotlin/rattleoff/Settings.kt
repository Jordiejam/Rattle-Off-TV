package rattleoff

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What people have chosen for this TV. */
class Settings(private val file: File) {
    @Serializable
    private data class Saved(val theme: String = "standard")

    private var saved = runCatching { JSON.decodeFromString(Saved.serializer(), file.readText()) }.getOrDefault(Saved())

    /** Only the pages know what the themes are. They show the standard one for a name they don't recognise. */
    var theme: String
        get() = saved.theme
        set(value) {
            if (value.length > MAX_NAME) return
            saved = saved.copy(theme = value)
            file.absoluteFile.parentFile.mkdirs()
            file.writeText(JSON.encodeToString(Saved.serializer(), saved))
        }

    private companion object {
        const val MAX_NAME = 50
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
