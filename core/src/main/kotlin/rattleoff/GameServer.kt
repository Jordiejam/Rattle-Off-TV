package rattleoff

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.defaultForFilePath
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.contentLength
import io.ktor.server.request.contentType
import io.ktor.server.request.receive
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import java.io.EOFException
import java.io.File
import java.util.zip.ZipException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Serves the TV and phone pages and keeps every screen up to date with one [Game].
 * [webDir] serves the pages from disk instead of the jar, so edits show on refresh.
 */
class GameServer(
    dataDir: File,
    private val port: Int = DEFAULT_PORT,
    private val webDir: File? = null,
    clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val library = QuizLibrary(File(dataDir, "quizzes"))
    private val scores = Scores(File(dataDir, "rounds.json"), oldBests = File(dataDir, "records.json"))
    private val settings = Settings(File(dataDir, "settings.json"))
    private val usedAnswers = UsedAnswers(File(dataDir, "used.json"))
    private val teams = Teams(File(dataDir, "teams.json"))
    private val game = Game(scores, usedAnswers, teams, clock)

    /** Everything touching the game or the screens takes turns through this. */
    private val turn = Mutex()
    private val screens = mutableSetOf<Screen>()
    private var timer: Job? = null

    init {
        // An update may have built in some of the packs on this TV.
        changingLibrary { library.removeBuiltIn() }
        // Built-in quizzes that became a draw. Packs don't need this, as adding the new version drops the old scores.
        scores.dropWholeList(setOf("best-picture-winners", "european-capitals"))
    }

    private val engine by lazy { embeddedServer(CIO, port = port, host = "0.0.0.0") { configure() } }

    fun start(wait: Boolean = false) {
        engine.start(wait)
    }

    fun stop() = engine.stop(gracePeriodMillis = 0, timeoutMillis = 500)

    fun joinUrl() = JoinAddress.url(port)

    fun Application.configure() {
        val scope: CoroutineScope = this
        install(WebSockets) {
            // Notices a phone that has gone without saying goodbye.
            pingPeriod = 5.seconds
            timeout = 10.seconds
            maxFrameSize = MAX_MESSAGE
        }
        routing {
            get("/") { call.respondPage("phone.html") }
            get("/tv") { call.respondPage("tv.html") }
            get("/create") { call.respondPage("create.html") }
            get("/web/sounds/{theme}/{file}") {
                call.respondPage("sounds/${call.parameters["theme"]}/${call.parameters["file"]}")
            }
            get("/web/{file}") { call.respondPage(call.parameters["file"]!!) }
            get("/join") { call.respondText(joinUrl()) }
            get("/join.svg") { call.respondText(JoinAddress.qrSvg(joinUrl()), ContentType.Image.SVG) }
            post("/quizzes") { call.addQuiz() }
            post("/zip") { call.addZip() }
            delete("/quizzes/{id}") { call.removeQuiz(call.parameters["id"]!!) }
            webSocket("/screen") {
                if (!call.isFromOwnPage()) return@webSocket close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Not from this game's page"))
                Screen(this, isTv = call.request.queryParameters["tv"] != null).run(scope)
            }
        }
    }

    /** Browsers say which site a connection comes from, so other websites can't take the controls through a visitor's browser. */
    private fun ApplicationCall.isFromOwnPage(): Boolean {
        val origin = request.headers[HttpHeaders.Origin] ?: return true
        return origin.substringAfter("://") == request.headers[HttpHeaders.Host]
    }

    private suspend fun ApplicationCall.respondPage(name: String) {
        val bytes = if (SAFE_NAME.matches(name)) webFile(name) else null
        if (bytes == null) return respondText("Not found", status = HttpStatusCode.NotFound)
        // An updated app must never show yesterday's page.
        response.header("Cache-Control", "no-cache")
        respondBytes(bytes, ContentType.defaultForFilePath(name))
    }

    private fun webFile(name: String): ByteArray? =
        if (webDir != null) File(webDir, name).takeIf { it.isFile }?.readBytes()
        else javaClass.classLoader.getResource("web/$name")?.readBytes()

    private suspend fun ApplicationCall.addQuiz() {
        // Insisting on JSON stops other websites from posting here through a visitor's browser.
        if (!request.contentType().match(ContentType.Application.Json)) return respondText("Expected JSON", status = HttpStatusCode.UnsupportedMediaType)
        if ((request.contentLength() ?: Long.MAX_VALUE) > MAX_UPLOAD) return respondText("Too big", status = HttpStatusCode.PayloadTooLarge)
        respondText(JSON.encodeToString(AddReply.serializer(), add(receiveText())), ContentType.Application.Json)
    }

    /** Adds every pack in a zip that it can, with a reply for each. */
    private suspend fun ApplicationCall.addZip() {
        // Like insisting on JSON, this stops other websites from posting here.
        if (!request.contentType().match(ContentType.Application.Zip)) return respondText("Expected a zip", status = HttpStatusCode.UnsupportedMediaType)
        if ((request.contentLength() ?: Long.MAX_VALUE) > MAX_UPLOAD) return respondText("Too big", status = HttpStatusCode.PayloadTooLarge)
        val zip = receive<ByteArray>()
        val replies = mutableListOf<AddReply>()
        try {
            for (file in quizFilesIn(zip)) {
                replies += (file.text?.let { add(it) } ?: AddReply(problems = listOf("It's too big to be a pack."))).copy(file = file.name)
            }
            if (replies.isEmpty()) replies += AddReply(problems = listOf("There are no packs in it."))
        } catch (e: InvalidQuiz) {
            replies += AddReply(problems = e.problems)
        } catch (_: ZipException) {
            replies += AddReply(problems = DAMAGED_ZIP)
        } catch (_: EOFException) {
            replies += AddReply(problems = DAMAGED_ZIP)
        }
        respondText(JSON.encodeToString(ListSerializer(AddReply.serializer()), replies), ContentType.Application.Json)
    }

    private suspend fun add(text: String): AddReply = turn.withLock {
        try {
            val added = changingLibrary { library.add(text) }
            AddReply(added.summary(), ignored = added.quizzes.flatMap { (it.matcher as AnswerMatcher).ambiguous })
        } catch (e: InvalidQuiz) {
            AddReply(problems = e.problems)
        }
    }

    private suspend fun ApplicationCall.removeQuiz(id: String) {
        val removed = turn.withLock { changingLibrary { library.remove(id) } }
        respondText("", status = if (removed) HttpStatusCode.NoContent else HttpStatusCode.NotFound)
    }

    /** Forgets the scores for quizzes that [change] removes or alters, unless the same quiz is still here, perhaps in another pack. */
    private fun <T> changingLibrary(change: () -> T): T {
        val before = library.all()
        val result = change()
        for (old in before) {
            if (old.quiz.playsLike(library[old.id]?.quiz)) continue
            val to = library.all().find { old.quiz.playsLike(it.quiz) }
            scores.moveQuiz(old.id, to?.id)
            // Unlike scores, used answers still make sense if the quiz has changed.
            if (to != null) usedAnswers.moveQuiz(old.id, to.id)
            game.retire(old.id, movedTo = to)
        }
        val update = libraryUpdate()
        screens.forEach { it.send(update) }
        showState()
        return result
    }

    private fun libraryUpdate() = Update.Library(library.all().map { it.summary() }, library.additions.map { it.summary() })

    /** Null for a quiz that isn't in the library, which has no title to show. */
    private fun summaryOf(scores: PersonalScores) = library[scores.quizId]?.quiz?.let { quiz ->
        RecordSummary(quiz.titleFor(scores.setup), scores.setup, quiz.mostFor(scores.setup), scores.own, scores.tries, scores.teams)
    }

    private fun pickTheme(id: String) {
        settings.theme = id
        screens.forEach { it.send(Update.Theme(settings.theme)) }
    }

    private fun showState() = screens.forEach { it.showState() }

    /** Wakes up whenever the countdown or round is due to end. */
    private fun runTimer(scope: CoroutineScope) {
        timer?.cancel()
        timer = scope.launch {
            while (true) {
                delay(turn.withLock { game.remaining } ?: break)
                turn.withLock {
                    val selected = game.selected
                    game.tick()
                    getReady(selected, scope)
                    showState()
                }
            }
        }
    }

    /** Loads what a quiz needs if it isn't the one [before], so it's ready for the first guess without holding anyone up. */
    private fun getReady(before: LibraryQuiz?, scope: CoroutineScope) {
        val quiz = game.selected?.takeIf { it !== before } ?: return
        scope.launch(Dispatchers.Default) { if (quiz.dealer != null) quiz.dealer.warmUp() else quiz.matcher }
    }

    /** One connected TV or phone. */
    private inner class Screen(private val session: DefaultWebSocketServerSession, private val isTv: Boolean) {
        /** Queued so that one slow phone never holds up the others. */
        private val outbox = Channel<Update>(Channel.UNLIMITED)
        private var player: Player? = null
        private var shownQuiz: LibraryQuiz? = null
        private var shownOptions: Options? = null
        private var shownAsked: List<Slot>? = null
        private var shownStandings: List<Standing>? = null
        private var shownTeams: List<Team>? = null

        fun send(update: Update) {
            outbox.trySend(update)
        }

        fun showState() {
            val quiz = game.selected
            // The timer only changes the state, not the board.
            val options = game.options.copy(timed = true)
            if (quiz != null && (quiz !== shownQuiz || options != shownOptions || game.asked !== shownAsked)) send(quiz.board(game.options, game.asked))
            shownQuiz = quiz
            shownOptions = options
            shownAsked = game.asked
            if (scores.standings !== shownStandings || teams.all !== shownTeams) send(Update.People(game.people, scores.standings, teams.all))
            shownStandings = scores.standings
            shownTeams = teams.all
            send(game.stateFor(player))
        }

        suspend fun run(scope: CoroutineScope) {
            val writer = session.launch {
                for (update in outbox) session.send(Frame.Text(JSON.encodeToString(Update.serializer(), update)))
            }
            try {
                turn.withLock {
                    screens += this
                    send(Update.Theme(settings.theme))
                    send(Update.Sound(settings.sound))
                    send(libraryUpdate())
                    showState()
                }
                for (frame in session.incoming) {
                    val request = (frame as? Frame.Text)?.let { parse(it.readText()) } ?: continue
                    turn.withLock { handle(request, scope) }
                }
            } finally {
                // Must happen even when the connection was cut off, or a ghost would keep the controls.
                withContext(NonCancellable) {
                    turn.withLock {
                        screens -= this@Screen
                        player?.let(game::leave)
                        this@GameServer.showState()
                    }
                }
                writer.cancel()
            }
        }

        private fun parse(text: String): Request? =
            try {
                JSON.decodeFromString(Request.serializer(), text)
            } catch (_: IllegalArgumentException) {
                null
            }

        private fun handle(request: Request, scope: CoroutineScope) {
            val due = game.deadline
            val selected = game.selected
            when (request) {
                is Request.Join -> join(request)
                is Request.Guess -> guess(request)
                is Request.GiveUp -> player?.let { game.giveUp(it, request.on) }
                is Request.NoRepeats -> player?.let { game.setNoRepeats(it, request.on) }
                Request.ResetUsed -> player?.let(game::resetUsed)
                Request.MyRecords -> player?.let { send(Update.MyRecords(scores.personal(it.name).mapNotNull(::summaryOf))) }
                is Request.Veto -> player?.let { vetoer -> request.group.takeIf { group -> library.all().any { it.group == group } }?.let { game.veto(vetoer, it) } }
                is Request.Pick -> player?.let { picker -> library[request.id]?.let { game.pick(picker, it, request.way) } }
                is Request.Control -> if (isTv || (player != null && player == game.host)) control(request)
            }
            getReady(selected, scope)
            if (game.deadline != due) runTimer(scope)
            // A miss changes nothing for anyone else, and most keystrokes are misses.
            if (request !is Request.Guess && request !is Request.SetSound) this@GameServer.showState()
        }

        private fun join(request: Request.Join) {
            if (isTv || player != null) return
            if (request.members != null && !game.makeTeam(request.name, request.members)) return send(Update.Refused(request.name, Refusal.TAKEN))
            val refusal = game.refusal(request.name, request.token)
            player = game.join(request.name, request.token)
            send(player?.let { Update.Joined(it.id, it.token) } ?: Update.Refused(request.name, refusal!!))
        }

        private fun guess(request: Request.Guess) {
            val guesser = player ?: return
            val due = game.deadline
            val turn = game.potato
            if (turn != null && turn.holder !== guesser) return
            val result = game.guess(guesser, request.text.take(MAX_GUESS), request.entry, request.clue)
            val answer = result.slots.firstOrNull()?.let { game.asked[it].answer }
            val reply = Update.Guessed(request.text, request.entry, result.outcome, answer, result.slots, request.clue, result.note)
            send(reply)
            // A team sharing one phone can follow along on the TV, and so can everyone in hot potato. In a race it would give answers away.
            if (game.phase == Phase.PLAYING && (game.players.size == 1 || turn != null)) screens.filter { it.isTv }.forEach { it.send(reply) }
            if (result.outcome == Outcome.FOUND || game.phase != Phase.PLAYING || game.deadline != due) this@GameServer.showState()
        }

        private fun control(request: Request.Control) {
            when (request) {
                is Request.Select -> library[request.id]?.let(game::select)
                is Request.Choose -> game.choose(request.options)
                Request.Start -> game.start()
                is Request.Skip -> game.skip(request.prompt)
                Request.End -> game.end()
                Request.Lobby -> game.backToLobby()
                is Request.SetUpTournament -> game.setUpTournament(request.rules)
                is Request.Advance -> game.advanceTournament(request.from)
                Request.EndTournament -> game.endTournament()
                is Request.SetSound -> {
                    settings.sound = request.sound
                    screens.forEach { it.send(Update.Sound(settings.sound)) }
                }
                is Request.PickTheme -> pickTheme(request.id)
                is Request.ForgetPerson -> {
                    scores.forgetPerson(request.name)
                    usedAnswers.forgetPerson(request.name)
                    teams.forget(request.name)
                }
            }
        }
    }

    @Serializable
    private data class AddReply(
        val added: AdditionSummary? = null,
        val ignored: List<String> = emptyList(),
        val problems: List<String> = emptyList(),
        /** Which file in a zip this is about, or null if it's the whole of what was sent. */
        val file: String? = null,
    )

    companion object {
        const val DEFAULT_PORT = 8080
        private const val MAX_MESSAGE = 4_096L
        private const val MAX_UPLOAD = 5_000_000L
        private val DAMAGED_ZIP = listOf("The zip is damaged, so anything not listed here wasn't added.")
        private const val MAX_GUESS = 100
        private val SAFE_NAME = Regex("sounds/[a-z-]+/[a-z-]+\\.mp3|[a-z-]+\\.[a-z0-9]+")
        private val JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
