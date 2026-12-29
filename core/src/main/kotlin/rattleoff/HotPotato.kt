package rattleoff

/** The better known it is, the less it's worth. */
val Slot.points get() = if (known) 1 else 2

/**
 * One game of hot potato. Whoever holds the potato has to name something nobody has said yet, which passes it on.
 * Run out of time and it costs a life and some points. It ends once there's nobody left to pass to, or for someone
 * playing alone, once they're out. The most points wins, which needn't be whoever lasted the longest.
 */
class HotPotato(players: List<Player>, private val slots: List<Slot>, private val obscure: Boolean) {
    private class Seat(val player: Player) {
        var points = 0
        var lives = LIVES

        /** The turn on which they went out. */
        var outOn = Int.MAX_VALUE
    }

    private val seats = players.map(::Seat)
    private var current = 0
    private var lap = 1
    private val saidSlots = linkedSetOf<Int>()

    /** Goes up each time the potato moves, or comes straight back to someone playing alone. */
    var turn = 1
        private set

    /** In the order they were said. */
    val said: Set<Int> get() = saidSlots
    val holder: Player get() = seats[current].player

    /** Who gets it after the [holder], unless there's nobody else. */
    val next: Player? get() = seats[seatAfter(current)].player.takeIf { it !== holder }
    val turnMillis get() = secondsOn(lap) * 1000L

    /** Those who started the game. Anyone who joins later has to wait for the next one. */
    val lives: Map<Int, Int> get() = seats.associate { it.player.id to it.lives }
    val ranked: List<Player> get() = seats.sortedWith(compareByDescending<Seat> { it.points }.thenByDescending { it.outOn }).map { it.player }

    val isOver: Boolean
        get() = seats.count { it.lives > 0 } < minOf(2, seats.size) || slots.indices.all { it in saidSlots || (obscure && slots[it].known) }

    fun points(player: Player) = seat(player)?.points ?: 0
    fun isIn(player: Player) = (seat(player)?.lives ?: 0) > 0

    /** The holder names these, which are almost always just one. */
    fun answer(named: Set<Int>) {
        saidSlots += named
        seats[current].points += named.maxOf { slots[it].points }
        pass()
    }

    /** The holder runs out of time. */
    fun loseLife() {
        val seat = seats[current]
        seat.lives--
        seat.points = (seat.points - LIFE_COST).coerceAtLeast(0)
        if (seat.lives == 0) seat.outOn = turn
        pass()
    }

    /** Giving up costs no points. */
    fun drop(player: Player) {
        val seat = seat(player)?.takeIf { it.lives > 0 } ?: return
        seat.lives = 0
        seat.outOn = turn
        if (player === holder) pass()
    }

    private fun seat(player: Player) = seats.find { it.player === player }

    private fun pass() {
        val next = seatAfter(current)
        if (next <= current) lap++
        current = next
        turn++
    }

    /** The next seat round with someone still in it, which can be the same one. */
    private fun seatAfter(seat: Int) = (1..seats.size).map { (seat + it) % seats.size }.firstOrNull { seats[it].lives > 0 } ?: seat

    companion object {
        const val LIVES = 2
        const val LIFE_COST = 2

        /** Seconds a turn: five times round at 15, five at 10, then 5 until it's over. */
        fun secondsOn(lap: Int) = when {
            lap <= 5 -> 15
            lap <= 10 -> 10
            else -> 5
        }
    }
}
