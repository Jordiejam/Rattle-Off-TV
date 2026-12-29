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
