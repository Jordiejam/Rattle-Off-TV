package rattleoff

import java.io.File
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    when {
        args.isEmpty() -> play()
        args.first() == "pack" && args.size >= 3 -> makePacks(args.drop(1).dropLast(1).map(::File), File(args.last()))
        else -> {
            System.err.println("To play, use no options. To make packs: pack <folder of quizzes>... <where to put them>")
            exitProcess(2)
        }
    }
}

/** Runs the same game as the TV app, using browser tabs as the TV and phones. */
private fun play() {
    val port = System.getenv("PORT")?.toInt() ?: GameServer.DEFAULT_PORT
    val server = GameServer(
        dataDir = File("data"),
        port = port,
        webDir = System.getProperty("rattleoff.web")?.let(::File),
    )
    println("TV screen:  http://localhost:$port/tv")
    println("Phones:     ${server.joinUrl()}")
    println("Extra test players in one browser: http://localhost:$port/?player=2, ?player=3 ...")
    server.start(wait = true)
}

/** Checks each folder of quizzes and turns it into a pack file named after it. */
private fun makePacks(folders: List<File>, destination: File) {
    destination.mkdirs()
    var failed = false
    for (folder in folders) {
        try {
            val pack = Pack.fromFolder(folder)
            destination.resolve("${pack.name}.json").writeText(QuizFormat.write(pack))
            println("${pack.name}: ${pack.quizzes.size} quizzes")
        } catch (e: InvalidQuiz) {
            failed = true
            System.err.println("${folder.name} wasn't made:")
            e.problems.forEach { System.err.println("  $it") }
        }
    }
    if (failed) exitProcess(1)
}
