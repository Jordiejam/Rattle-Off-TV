package rattleoff

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class SoundSettings(val muted: Boolean = false, val volume: Int = 70)

/** What people have chosen for this TV. */
class Settings(private val file: File) {
    @Serializable
    private data class Saved(val theme: String = "standard", val sound: SoundSettings = SoundSettings())

    private var saved = runCatching { JSON.decodeFromString(Saved.serializer(), file.readText()) }.getOrDefault(Saved())

    /** Only the pages know what the themes are. They show the standard one for a name they don't recognise. */
    var theme: String
        get() = saved.theme
        set(value) {
            if (value.length > MAX_NAME) return
            save(saved.copy(theme = value))
        }

    var sound: SoundSettings
        get() = saved.sound
        set(value) {
            if (value.volume in 0..100) save(saved.copy(sound = value))
        }

    private fun save(next: Saved) {
        if (next == saved) return
        file.absoluteFile.parentFile.mkdirs()
        file.writeText(JSON.encodeToString(Saved.serializer(), next))
        saved = next
    }

    private companion object {
        const val MAX_NAME = 50
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
