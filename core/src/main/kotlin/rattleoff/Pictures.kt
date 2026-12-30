package rattleoff

import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/** The pictures that come with the app, for quizzes to use as clues. */
object Pictures {
    private val NAME = Regex("[a-z-]+/[a-z0-9-]+\\.(webp|svg)")
    private val loaded = ConcurrentHashMap<String, String>()

    fun has(name: String) = NAME.matches(name) && find(name) != null

    /** The picture itself rather than its address, which would give away what it shows. */
    fun dataUrl(name: String): String = loaded.getOrPut(name) {
        val type = if (name.endsWith(".svg")) "svg+xml" else "webp"
        "data:image/$type;base64," + Base64.getEncoder().encodeToString(checkNotNull(find(name)) { "Missing $name" }.readBytes())
    }

    private fun find(name: String) = javaClass.classLoader.getResource("pictures/$name")
}
