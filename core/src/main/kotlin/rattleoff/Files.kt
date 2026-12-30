package rattleoff

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Written alongside and then swapped in, because TVs get switched off at the wall. */
fun File.swapIn(text: String) {
    absoluteFile.parentFile.mkdirs()
    val fresh = File("$path.new")
    fresh.writeText(text)
    Files.move(fresh.toPath(), toPath(), StandardCopyOption.REPLACE_EXISTING)
}

/**
 * What [read] makes of this file, or null if there isn't one. A file that can't be read is renamed and left
 * alone, so that starting afresh never writes over what was in it.
 */
fun <T> File.readOrSetAside(read: (String) -> T): T? {
    if (!exists()) return null
    return runCatching { read(readText()) }.getOrElse {
        renameTo(File("$path.unreadable-${System.currentTimeMillis()}"))
        null
    }
}

/** The text of a file packed into the app. */
internal fun resource(path: String): String =
    checkNotNull(QuizLibrary::class.java.classLoader.getResource(path)) { "Missing $path" }.readText()
