package rattleoff

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** People who share one phone. A team plays under its own name, which no person can have too. */
@Serializable
data class Team(val name: String, val members: List<String>)

/** The teams on this TV, the newest first. */
class Teams(private val file: File) {
    var all: List<Team> = file.readOrSetAside { Json.decodeFromString(TEAMS, it) }.orEmpty()
        private set

    fun find(name: String) = all.find { samePerson(it.name, name) }

    fun add(team: Team) = save(listOf(team) + all)

    /** Takes a team off the list, or a person out of theirs. A team with nobody left goes too. */
    fun forget(name: String) {
        val left = all.filterNot { samePerson(it.name, name) }
            .map { team -> team.copy(members = team.members.filterNot { samePerson(it, name) }) }
            .filter { it.members.isNotEmpty() }
        if (left != all) save(left)
    }

    private fun save(teams: List<Team>) {
        all = teams
        file.swapIn(Json.encodeToString(TEAMS, teams))
    }

    companion object {
        const val FEWEST = 2
        const val MOST = 12
        private val TEAMS = ListSerializer(Team.serializer())
    }
}
