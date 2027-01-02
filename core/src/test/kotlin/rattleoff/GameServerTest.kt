package rattleoff

import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json

class GameServerTest {
    private val dataDir = Files.createTempDirectory("rattle").toFile()
    private val server by lazy { GameServer(dataDir) }

    private fun serverTest(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application { with(server) { configure() } }
        block()
    }

    private suspend fun ApplicationTestBuilder.screen(path: String = "/screen") =
        createClient { install(WebSockets) }.webSocketSession(path)

    private suspend inline fun <reified T : Update> DefaultClientWebSocketSession.await(crossinline wanted: (T) -> Boolean = { true }): T =
        withTimeout(6000) {
            while (true) {
                val update = Json.decodeFromString(Update.serializer(), (incoming.receive() as Frame.Text).readText())
                if (update is T && wanted(update)) return@withTimeout update
            }
            error("unreachable")
        }

    @Test
    fun `the host and TV share sound preferences across restarts`() = serverTest {
        val tv = screen("/screen?tv")
        val phone = screen()
        assertEquals(SoundSettings(), tv.await<Update.Sound>().sound)
        phone.send("""{"type":"join","name":"Ann"}""")
        phone.await<Update.Joined>()
        phone.send("""{"type":"sound","sound":{"muted":true,"volume":40}}""")
        val chosen = SoundSettings(true, 40)
        assertEquals(chosen, tv.await<Update.Sound>().sound)
        val guest = screen()
        assertEquals(chosen, guest.await<Update.Sound>().sound)
        guest.send("""{"type":"sound","sound":{"volume":90}}""")
        guest.send("""{"type":"join","name":"Bob"}""")
        guest.await<Update.Joined>()
        tv.send("""{"type":"sound","sound":{"volume":101}}""")
        assertEquals(chosen, tv.await<Update.Sound>().sound)
        assertEquals(chosen, Settings(dataDir.resolve("settings.json")).sound)
    }

    @Test
    fun `only audio files are served from theme folders`() = serverTest {
        val audio = client.get("/web/sounds/split-flap/tick.mp3")
        assertEquals(HttpStatusCode.OK, audio.status)
        assertEquals("audio", audio.contentType()?.contentType)
        assertEquals(HttpStatusCode.NotFound, client.get("/web/sounds/standard/tv.js").status)
    }

    @Test
    fun `a phone can join, play, drop out and carry on`() = serverTest {
        val tv = screen("/screen?tv")
        val phone = screen()
        phone.send("""{"type":"join","name":"Ann"}""")
        val token = phone.await<Update.Joined>().token
        tv.send("""{"type":"select","id":"countries-south-america"}""")
        tv.send("""{"type":"start"}""")
        phone.await<Update.State> { it.phase == Phase.PLAYING }
        phone.send("""{"type":"guess","text":"brazil","entry":"typing"}""")
        assertEquals("Brazil", phone.await<Update.Guessed>().answer)
        phone.close()

        val again = screen()
        again.send("""{"type":"join","name":"Ann","token":"$token"}""")
        assertEquals(listOf("Brazil"), again.await<Update.State>().found.values.toList())
    }

    @Test
    fun `only the TV and the host's phone have the controls`() = serverTest {
        val host = screen()
        host.send("""{"type":"join","name":"Ann"}""")
        host.await<Update.Joined>()
        val guest = screen()
        guest.send("""{"type":"join","name":"Bob"}""")
        guest.await<Update.Joined>()
        guest.send("""{"type":"select","id":"countries-europe"}""")
        host.send("""{"type":"select","id":"countries-asia"}""")
        assertEquals("countries-asia", guest.await<Update.State> { it.selected != null }.selected)
    }

    @Test
    fun `changing how many to name sends the right number of blanks, and never the list`() = serverTest {
        val phone = screen()
        phone.send("""{"type":"join","name":"Ann"}""")
        phone.send("""{"type":"select","id":"name-cocktails"}""")
        assertEquals(5, phone.await<Update.QuizBoard>().slots.size)
        phone.send("""{"type":"options","options":{"target":10,"timed":true}}""")
        val board = phone.await<Update.QuizBoard>()
        assertEquals(10 to 120, board.slots.size to board.seconds)
        assertEquals(Options(10, timed = true), phone.await<Update.State> { it.options.target == 10 }.options)
    }

    @Test
    fun `the TV's theme reaches every phone and is remembered`() = serverTest {
        val phone = screen()
        assertEquals("standard", phone.await<Update.Theme>().id)
        screen("/screen?tv").send("""{"type":"theme","id":"marbles"}""")
        assertEquals("marbles", phone.await<Update.Theme>().id)
        assertEquals("marbles", Settings(dataDir.resolve("settings.json")).theme)
    }

    @Test
    fun `answers aren't sent to phones before the end`() = serverTest {
        val phone = screen()
        phone.send("""{"type":"join","name":"Ann"}""")
        phone.send("nonsense")
        phone.send("""{"type":"select","id":"countries-south-america"}""")
        phone.send("""{"type":"start"}""")
        val seen = StringBuilder()
        withTimeout(6000) {
            while (!seen.contains("\"phase\":\"playing\"")) seen.append((phone.incoming.receive() as Frame.Text).readText())
        }
        assertFalse(seen.contains("Brazil"))
    }

    @Test
    fun `serves pages, but nothing outside the web folder`() = serverTest {
        assertContains(client.get("/").bodyAsText(), "Rattle Off")
        assertContains(client.get("/join.svg").bodyAsText(), "<svg")
        assertEquals(HttpStatusCode.NotFound, client.get("/web/..%2Fquizzes%2Findex.txt").status)
    }

    @Test
    fun `adds a quiz only from its own page`() = serverTest {
        val quiz = """{"title": "Mine", "slots": [{"answer": "One"}]}"""
        assertEquals(HttpStatusCode.UnsupportedMediaType, client.post("/quizzes") { setBody(quiz) }.status)
        val reply = client.post("/quizzes") {
            contentType(ContentType.Application.Json)
            setBody(quiz)
        }.bodyAsText()
        assertContains(reply, "\"title\":\"Mine\"")
        assertContains(screen().await<Update.Library>().quizzes.map { it.id }, "my-mine")
    }

    @Test
    fun `adds every pack it can from a zip, whatever else is in there`() = serverTest {
        fun zip(vararg files: Pair<String, ByteArray>) = ByteArrayOutputStream().also { bytes ->
            ZipOutputStream(bytes).use { zip -> files.forEach { (name, content) -> zip.putNextEntry(ZipEntry(name)); zip.write(content) } }
        }.toByteArray()
        suspend fun send(zip: ByteArray) = client.post("/zip") { contentType(ContentType.Application.Zip); setBody(zip) }.bodyAsText()
        fun pack(name: String) = """{"name": "$name", "quizzes": [{"title": "Q $name", "slots": [{"answer": "Ann"}]}]}""".toByteArray()

        val mixed = zip("../../A.json" to pack("A"), "__MACOSX/._A.json" to pack("Hidden"), "notes.txt" to pack("Notes"),
            "bad.json" to "{".toByteArray(), "huge.json" to ByteArray(6_000_000), "packs/B.json" to pack("B"))
        val reply = send(mixed)
        assertContains(reply, "bad.json")
        assertContains(reply, "too big")
        assertEquals(listOf("A", "B"), QuizLibrary(dataDir.resolve("quizzes")).additions.map { it.title })

        assertContains(send(zip("C.json" to pack("C"), "bomb.txt" to ByteArray(60_000_000), "D.json" to pack("D"))), "too much")
        assertContains(send(mixed.copyOf(mixed.size / 4)), "damaged")
        assertContains(send("not a zip".toByteArray()), "no packs")
        assertEquals(listOf("A", "B", "C"), QuizLibrary(dataDir.resolve("quizzes")).additions.map { it.title })
        assertEquals(HttpStatusCode.UnsupportedMediaType, client.post("/zip") { setBody(mixed) }.status)
    }

    @Test
    fun `adding a pack again keeps best scores only where the quiz is the same`() = serverTest {
        suspend fun add(answer: String, subcategory: String = "", difficulty: String = "medium") = client.post("/quizzes") {
            contentType(ContentType.Application.Json)
            setBody("""{"name": "P", "quizzes": [{"title": "Same", "subcategory": "$subcategory", "difficulty": "$difficulty", "slots": [{"answer": "Ann"}]}, {"title": "New", "slots": [{"answer": "$answer"}]}]}""")
        }
        add("Bob")
        val phone = screen()
        phone.send("""{"type":"join","name":"Ann"}""")
        suspend fun bestFor(id: String): Record? {
            phone.send("""{"type":"select","id":"$id"}""")
            return phone.await<Update.State> { it.selected == id && it.phase == Phase.LOBBY }.bests.firstOrNull()
        }
        for ((id, answer) in listOf("pack-p-same" to "Ann", "pack-p-new" to "Bob")) {
            bestFor(id)
            phone.send("""{"type":"start"}""")
            phone.await<Update.State> { it.phase == Phase.PLAYING }
            phone.send("""{"type":"guess","text":"$answer","entry":"enter"}""")
            phone.await<Update.State> { it.phase == Phase.FINISHED }
            phone.send("""{"type":"lobby"}""")
            phone.await<Update.State> { it.phase == Phase.LOBBY }
        }
        add("Cat", subcategory = "Moved", difficulty = "hard")
        phone.await<Update.Library> { library -> library.quizzes.any { it.subcategory == "Moved" } }
        assertEquals(1, bestFor("pack-p-same")?.score)
        assertEquals(null, bestFor("pack-p-new"))
        client.post("/quizzes") {
            contentType(ContentType.Application.Json)
            setBody("""{"name": "Split", "quizzes": [{"title": "Same", "slots": [{"answer": "Ann"}]}]}""")
        }
        assertEquals(1, bestFor("pack-split-same")?.score)
    }

    @Test
    fun `phones hear who has played before, and can't take a name in use`() = serverTest {
        Scores(dataDir.resolve("rounds.json")).add("countries-asia", listOf(Record("Ann", 5, 1000), Record("Bob", 4, 1000)))
        val phone = screen()
        assertEquals(listOf("Ann", "Bob"), phone.await<Update.People>().recent)
        phone.send("""{"type":"join","name":"Ann"}""")
        phone.await<Update.Joined>()
        val other = screen()
        assertEquals(listOf("Ann"), other.await<Update.State>().players.map { it.name })
        other.send("""{"type":"join","name":"ann"}""")
        assertEquals("ann", other.await<Update.Refused>().name)
        other.send("""{"type":"forget","name":"Bob"}""")
        other.send("""{"type":"join","name":"Cat"}""")
        other.await<Update.Joined>()
        phone.send("""{"type":"forget","name":"Ann"}""")
        assertEquals(listOf(Standing("Bob", 0, 1)), other.await<Update.People> { "Ann" !in it.recent }.standings)
    }

    @Test
    fun `quizzes are marked as played only while someone who has played them is connected`() = serverTest {
        Scores(dataDir.resolve("rounds.json")).add("countries-asia", listOf(Record("Ann", 5, 1000)))
        val tv = screen("/screen?tv")
        assertEquals(emptySet(), tv.await<Update.State>().played)
        val phone = screen()
        phone.send("""{"type":"join","name":"ann"}""")
        assertEquals(setOf("countries-asia"), tv.await<Update.State> { it.players.isNotEmpty() }.played)
        phone.close()
        assertEquals(emptySet(), tv.await<Update.State> { it.players.isEmpty() }.played)
    }

    @Test
    fun `in a race the TV learns who has what, but not the answer, and phones aren't told`() = serverTest {
        val tv = screen("/screen?tv")
        val ann = screen()
        ann.send("""{"type":"join","name":"Ann"}""")
        val annId = ann.await<Update.Joined>().id
        val bob = screen()
        bob.send("""{"type":"join","name":"Bob"}""")
        val bobId = bob.await<Update.Joined>().id
        tv.send("""{"type":"select","id":"countries-south-america"}""")
        tv.send("""{"type":"options","options":{"target":null,"timed":true,"firstToIt":false}}""")
        tv.send("""{"type":"start"}""")
        ann.await<Update.State> { it.phase == Phase.PLAYING }
        ann.send("""{"type":"guess","text":"brazil","entry":"enter"}""")
        ann.await<Update.Guessed>()
        bob.send("""{"type":"guess","text":"brazil","entry":"enter"}""")
        val onTv = tv.await<Update.State> { state -> state.claimed.values.any { it.size == 2 } }
        assertEquals(setOf(annId, bobId), onTv.claimed.values.single().toSet())
        assertEquals(emptyMap(), onTv.found)
        assertEquals(null, onTv.reveal)
        assertEquals(2, onTv.players.map { it.colour }.toSet().size)
        assertEquals(emptyMap(), bob.await<Update.State> { it.found.isNotEmpty() }.claimed)
        tv.send("""{"type":"end"}""")
        val over = tv.await<Update.State> { it.phase == Phase.FINISHED }
        assertEquals(listOf(listOf(annId, bobId)), over.reveal!!.map { it.foundBy }.filter { it.isNotEmpty() })
    }

    @Test
    fun `someone who leaves can come back as someone else, in a colour nobody is using`() = serverTest {
        val team = screen()
        team.send("""{"type":"join","name":"Team"}""")
        team.await<Update.Joined>()
        val other = screen()
        other.send("""{"type":"join","name":"Bob"}""")
        other.await<Update.Joined>()
        team.close()
        other.await<Update.State> { it.players.size == 1 }
        val me = screen()
        me.send("""{"type":"join","name":"Me"}""")
        val players = me.await<Update.State> { it.players.size == 2 }.players
        assertEquals(setOf("Bob", "Me"), players.map { it.name }.toSet())
        assertEquals(2, players.map { it.colour }.toSet().size)
    }

    @Test
    fun `playing alone, the TV follows what's typed, but not once there's a race`() = serverTest {
        val tv = screen("/screen?tv")
        val ann = screen()
        ann.send("""{"type":"join","name":"Ann"}""")
        ann.await<Update.Joined>()
        tv.send("""{"type":"select","id":"countries-south-america"}""")
        tv.send("""{"type":"start"}""")
        ann.await<Update.State> { it.phase == Phase.PLAYING }
        ann.send("""{"type":"guess","text":"bra","entry":"typing"}""")
        ann.send("""{"type":"guess","text":"brazil","entry":"typing"}""")
        val typing = tv.await<Update.Guessed>()
        assertEquals(listOf("bra", Entry.TYPING, Outcome.MISS), listOf(typing.text, typing.entry, typing.outcome))
        assertEquals("Brazil", tv.await<Update.Guessed>().answer)

        val bob = screen()
        bob.send("""{"type":"join","name":"Bob"}""")
        bob.await<Update.Joined>()
        tv.await<Update.State> { it.players.size == 2 }
        ann.send("""{"type":"guess","text":"chile","entry":"enter"}""")
        ann.await<Update.Guessed> { it.answer == "Chile" }
        // Anything sent to the TV about the guess would come before the score it changed.
        withTimeout(6000) {
            while (true) {
                val update = Json.decodeFromString(Update.serializer(), (tv.incoming.receive() as Frame.Text).readText())
                assertFalse(update is Update.Guessed)
                if (update is Update.State && update.players.any { it.score == 2 }) break
            }
        }
    }

    @Test
    fun `whole list scores are dropped for built-in quizzes that now draw, and drawn ones are kept`() = serverTest {
        Scores(dataDir.resolve("rounds.json")).run {
            add("european-capitals", listOf(Record("Ann", 40, 1000)))
            add("european-capitals", listOf(Record("Bob", 12, 1000)), drawn = true)
            add("us-presidents", listOf(Record("Ann", 30, 1000)))
        }
        // Starts the server.
        client.get("/")
        val scores = Scores(dataDir.resolve("rounds.json"))
        assertEquals(listOf("Bob"), scores.bests("european-capitals").map { it.name })
        assertEquals(30, scores.bests("us-presidents").single().score)
    }

    @Test
    fun `quizzes that are now built in leave the packs people added, and keep their best scores`() = serverTest {
        val builtIn = QuizLibrary(dataDir.resolve("none"))["us-states"]!!.quiz
        val pack = QuizFormat.write(Pack("Old", listOf(builtIn, Quiz("Mine", slots = listOf(Slot("Ann"))))))
        dataDir.resolve("quizzes").apply { mkdirs() }.resolve("pack-old.json").writeText(pack)
        Scores(dataDir.resolve("rounds.json")).run {
            add("pack-old-us-states", listOf(Record("Ann", 5, 1000)))
            add("pack-old-mine", listOf(Record("Ann", 1, 1000)))
        }
        UsedAnswers(dataDir.resolve("used.json")).add("Ann", "pack-old-us-states", listOf("Ohio"))
        suspend fun check() {
            // Starts the server, if it hasn't yet.
            client.get("/")
            assertEquals(listOf("Mine"), QuizLibrary(dataDir.resolve("quizzes")).additions.single().quizzes.map { it.quiz.title })
            val scores = Scores(dataDir.resolve("rounds.json"))
            assertEquals(listOf(5, 1), listOf("us-states", "pack-old-mine").map { scores.bests(it).single().score })
            assertEquals(setOf("Ohio"), UsedAnswers(dataDir.resolve("used.json")).used("Ann", "us-states"))
        }
        check()
        client.post("/quizzes") {
            contentType(ContentType.Application.Json)
            setBody(pack)
        }
        check()
    }

    @Test
    fun `other websites can't connect as a screen`() = serverTest {
        suspend fun from(origin: String) = createClient { install(WebSockets) }.webSocketSession("/screen?tv") {
            header(HttpHeaders.Host, "192.168.1.5:8080")
            header(HttpHeaders.Origin, origin)
        }
        from("http://192.168.1.5:8080").await<Update.State>()
        assertEquals(CloseReason.Codes.VIOLATED_POLICY, from("http://example.com").closeReason.await()?.knownReason)
    }

    @Test
    fun `picks for a tournament stay secret until everyone has made theirs`() = serverTest {
        val tv = screen("/screen?tv")
        val ann = screen()
        ann.send("""{"type":"join","name":"Ann"}""")
        ann.await<Update.Joined>()
        val bob = screen()
        bob.send("""{"type":"join","name":"Bob"}""")
        bob.await<Update.Joined>()
        // Only someone in charge can open one.
        bob.send("""{"type":"tournament"}""")
        ann.send("""{"type":"tournament","rules":{"each":1,"points":"share"}}""")
        ann.send("""{"type":"advance","from":"setup"}""")
        ann.send("""{"type":"advance","from":"veto"}""")
        ann.send("""{"type":"pick","id":"countries-asia"}""")
        val waiting = tv.await<Update.State> { it.tournament?.taken?.isNotEmpty() == true }.tournament!!
        assertEquals(TournamentRules(1, Points.SHARE), waiting.rules)
        assertEquals(emptyList(), waiting.lineup)
        bob.await<Update.State> { it.tournament?.stage == Stage.PICK }
        bob.send("""{"type":"pick","id":"countries-europe"}""")
        assertEquals(2, tv.await<Update.State> { it.tournament?.stage == Stage.PLAY }.tournament!!.lineup.size)
    }
}
