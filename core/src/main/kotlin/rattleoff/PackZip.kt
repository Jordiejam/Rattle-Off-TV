package rattleoff

import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

private const val MAX_FILES = 200
private const val MAX_FILE = 5_000_000
private const val MAX_UNZIPPED = 50_000_000

/** One file from a zip. [text] is null if it's too big to be a pack. */
class ZippedFile(val name: String, val text: String?)

/**
 * The quiz files in a [zip], unpacked one at a time and never written to disk. A small zip can unpack to
 * something enormous, so this throws [InvalidQuiz] once there has been far more than any real set of packs.
 */
fun quizFilesIn(zip: ByteArray): Sequence<ZippedFile> = sequence {
    val input = ZipInputStream(zip.inputStream())
    val buffer = ByteArray(8192)
    var unzipped = 0
    var files = 0
    while (true) {
        val path = input.nextEntry?.name ?: break
        val content = ByteArrayOutputStream()
        var size = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            size += count
            unzipped += count
            if (unzipped > MAX_UNZIPPED) throw InvalidQuiz(listOf("There's too much in that zip, so the rest of it wasn't added."))
            if (size <= MAX_FILE) content.write(buffer, 0, count)
        }
        val name = path.substringAfterLast('/')
        // Macs add a hidden "._" twin of every file.
        if (!name.endsWith(".json", ignoreCase = true) || name.startsWith(".")) continue
        if (++files > MAX_FILES) throw InvalidQuiz(listOf("That zip has more than $MAX_FILES files, so the rest weren't added."))
        yield(ZippedFile(name, if (size > MAX_FILE) null else content.toString("UTF-8")))
    }
}
