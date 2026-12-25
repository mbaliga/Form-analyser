package xyz.mdhv.crocodyl.fencing

import kotlinx.serialization.Serializable
import xyz.mdhv.crocodyl.session.BoutRecord
import xyz.mdhv.crocodyl.session.Stopwatch
import xyz.mdhv.crocodyl.session.TouchRecord

/** Bout formats from the FIE technical rules (t.38 pools, t.39 direct elimination). */
enum class BoutFormat(
    val id: String,
    val label: String,
    val target: Int?,
    val periodS: Int?,
    val periods: Int,
) {
    POOL("pool", "Pool · 5", 5, 180, 1),
    ELIMINATION("elimination", "Elimination · 15", 15, 180, 3),
    PRACTICE("practice", "Open", null, null, 1),
    ;

    companion object {
        const val REST_S = 60
        /** Extra time once priority has been drawn (t.38.2.b, t.40.3). */
        const val DECIDER_S = 60
        /** A sabre elimination bout also breaks when one fencer first reaches eight (t.39.1). */
        const val SABRE_BREAK = 8

        fun fromId(id: String?): BoutFormat? = entries.firstOrNull { it.id == id }
    }
}

enum class Card { YELLOW, RED, BLACK }

enum class BoutEventType { ALLEZ, HALT, TOUCH, DOUBLE, NO_TOUCH, CARD, END_PERIOD, PRIORITY, FINISH }

@Serializable
data class BoutEvent(
    val type: BoutEventType,
    val atMs: Long,
    val side: FencerSide? = null,
    val action: String? = null,
    val zone: String? = null,
    val card: Card? = null,
)

enum class BoutPhase {
    /** Waiting for Allez, at the start of the bout or of a period. */
    READY,
    FENCING,
    HALTED,
    /** Period over with more to come. */
    REST,
    /** Level at the end of time: lots have to be drawn. */
    NEEDS_PRIORITY,
    FINISHED,
}

data class BoutState(
    val phase: BoutPhase = BoutPhase.READY,
    val left: Int = 0,
    val right: Int = 0,
    val period: Int = 1,
    val watch: Stopwatch = Stopwatch(),
    /** Fencing time of the periods already closed. */
    val earlierMs: Long = 0,
    /** Time ran out, or the sabre break was reached; the referee still decides the last phrase. */
    val periodOver: Boolean = false,
    /** Allez was called and the phrase has not been judged yet. */
    val phraseOpen: Boolean = false,
    val decider: Boolean = false,
    val priority: FencerSide? = null,
    val restSinceMs: Long? = null,
    val leftCards: List<Card> = emptyList(),
    val rightCards: List<Card> = emptyList(),
    val doubles: Int = 0,
    val touches: List<BoutEvent> = emptyList(),
    val winner: FencerSide? = null,
    /** Both hit when either hit would have decided the bout, so neither counted. */
    val doubleIgnored: Boolean = false,
) {
    fun score(side: FencerSide): Int = if (side == FencerSide.LEFT) left else right
    fun cards(side: FencerSide): List<Card> = if (side == FencerSide.LEFT) leftCards else rightCards
}

/**
 * A bout is the list of calls that were made in it. The score, clock and result are always worked out
 * from the calls, so undo cannot leave them disagreeing, and closing the app loses nothing.
 *
 * Every call comes from a person. Nothing here watches the fencers.
 */
@Serializable
data class Bout(
    val weapon: FencingWeapon,
    val format: BoutFormat,
    val events: List<BoutEvent> = emptyList(),
) {
    private val limitS: Int? get() = format.periodS

    fun state(nowMs: Long): BoutState = timeOut(events.fold(BoutState()) { s, e -> apply(timeOut(s, e.atMs), e) }, nowMs)

    /** Time left in this period, or null when the format has no clock. */
    fun remainingMs(state: BoutState, nowMs: Long): Long? =
        limitMs(state)?.let { (it - state.watch.elapsedMs(nowMs)).coerceAtLeast(0) }

    fun allez(nowMs: Long): Bout = add(nowMs, BoutEventType.ALLEZ)
    fun halt(nowMs: Long): Bout = add(nowMs, BoutEventType.HALT)
    fun noTouch(nowMs: Long): Bout = add(nowMs, BoutEventType.NO_TOUCH)
    fun double(nowMs: Long): Bout = add(nowMs, BoutEventType.DOUBLE)
    fun endPeriod(nowMs: Long): Bout = add(nowMs, BoutEventType.END_PERIOD)
    fun priority(side: FencerSide, nowMs: Long): Bout = add(nowMs, BoutEventType.PRIORITY, side)
    fun finish(nowMs: Long): Bout = add(nowMs, BoutEventType.FINISH)
    fun touch(side: FencerSide, nowMs: Long): Bout = add(nowMs, BoutEventType.TOUCH, side)
    fun card(side: FencerSide, card: Card, nowMs: Long): Bout =
        if (accepts(BoutEvent(BoutEventType.CARD, nowMs, side, card = card))) {
            copy(events = events + BoutEvent(BoutEventType.CARD, nowMs, side, card = card))
        } else this

    /** Names the last touch after it has been given, so scoring never waits for the detail. */
    fun describeLastTouch(action: TouchAction?, zone: TouchZone?): Bout {
        val index = events.indexOfLast { it.type == BoutEventType.TOUCH }
        if (index < 0) return this
        val named = events[index].copy(action = action?.id, zone = zone?.id)
        return copy(events = events.toMutableList().also { it[index] = named })
    }

    val canUndo: Boolean get() = undoIndex() >= 0

    /**
     * Takes back the last decision. A withdrawn touch or card becomes a plain Halt: the fencing did
     * stop there, so the clock must not run on through it.
     */
    fun undo(): Bout {
        val index = undoIndex()
        if (index < 0) return this
        val event = events[index]
        return copy(
            events = when (event.type) {
                BoutEventType.TOUCH, BoutEventType.DOUBLE, BoutEventType.NO_TOUCH, BoutEventType.CARD ->
                    events.toMutableList().also { it[index] = BoutEvent(BoutEventType.HALT, event.atMs) }
                else -> events.dropLast(1)
            }
        )
    }

    private fun undoIndex(): Int {
        val index = events.indexOfLast { it.type != BoutEventType.ALLEZ && it.type != BoutEventType.HALT }
        if (index < 0) return -1
        // A period or result can only be reopened while nothing has been fenced since.
        val structural = events[index].type in STRUCTURAL
        return if (structural && index != events.lastIndex) -1 else index
    }

    private fun add(nowMs: Long, type: BoutEventType, side: FencerSide? = null): Bout {
        val event = BoutEvent(type, nowMs, side)
        return if (accepts(event)) copy(events = events + event) else this
    }

    private fun accepts(event: BoutEvent): Boolean = isLegal(state(event.atMs), event)

    private fun isLegal(s: BoutState, e: BoutEvent): Boolean = when (e.type) {
        BoutEventType.ALLEZ -> !s.periodOver && s.phase in setOf(BoutPhase.READY, BoutPhase.HALTED, BoutPhase.REST)
        BoutEventType.HALT -> s.phase == BoutPhase.FENCING
        BoutEventType.TOUCH -> s.phraseOpen && e.side != null
        BoutEventType.DOUBLE -> s.phraseOpen && weapon.allowsDouble
        BoutEventType.NO_TOUCH -> s.phraseOpen
        BoutEventType.CARD -> s.phase != BoutPhase.FINISHED && e.side != null && e.card != null
        BoutEventType.END_PERIOD -> s.periodOver && s.phase == BoutPhase.HALTED
        BoutEventType.PRIORITY -> s.phase == BoutPhase.NEEDS_PRIORITY && e.side != null
        BoutEventType.FINISH -> s.phase != BoutPhase.FINISHED
    }

    private fun apply(s: BoutState, e: BoutEvent): BoutState {
        if (!isLegal(s, e)) return s
        val stopped = s.copy(watch = s.watch.stop(e.atMs))
        return when (e.type) {
            BoutEventType.ALLEZ -> {
                val base = if (s.phase == BoutPhase.REST) s.copy(period = s.period + 1, restSinceMs = null) else s
                base.copy(phase = BoutPhase.FENCING, watch = base.watch.start(e.atMs), phraseOpen = true, doubleIgnored = false)
            }
            BoutEventType.HALT -> stopped.copy(phase = BoutPhase.HALTED)
            BoutEventType.NO_TOUCH -> stopped.copy(phase = BoutPhase.HALTED, phraseOpen = false)
            BoutEventType.TOUCH -> {
                val side = e.side!!
                settle(plusOne(stopped, side).copy(phase = BoutPhase.HALTED, phraseOpen = false, touches = s.touches + e))
            }
            BoutEventType.DOUBLE -> {
                val halted = stopped.copy(phase = BoutPhase.HALTED, phraseOpen = false)
                // A double that would decide the bout is not counted (t.38.1.b, t.38.2.b).
                val deciding = s.decider || (format.target?.let { s.left == it - 1 && s.right == it - 1 } ?: false)
                if (deciding) halted.copy(doubleIgnored = true)
                else settle(
                    halted.copy(left = s.left + 1, right = s.right + 1, doubles = s.doubles + 1, touches = s.touches + e)
                )
            }
            BoutEventType.CARD -> {
                val side = e.side!!
                // A second warning is a red card, whatever was tapped.
                val card = if (e.card == Card.YELLOW && s.cards(side).isNotEmpty()) Card.RED else e.card!!
                val phase = if (s.phase == BoutPhase.FENCING) BoutPhase.HALTED else s.phase
                val carded = stopped.copy(
                    phase = phase,
                    leftCards = if (side == FencerSide.LEFT) s.leftCards + card else s.leftCards,
                    rightCards = if (side == FencerSide.RIGHT) s.rightCards + card else s.rightCards,
                )
                when (card) {
                    Card.YELLOW -> carded
                    Card.RED -> settle(plusOne(carded, side.other))
                    Card.BLACK -> finished(carded, side.other)
                }
            }
            BoutEventType.END_PERIOD -> {
                val closed = s.copy(
                    earlierMs = s.earlierMs + s.watch.elapsedMs(e.atMs),
                    watch = Stopwatch(),
                    periodOver = false,
                    phraseOpen = false,
                )
                when {
                    s.decider -> finished(closed, s.priority)
                    s.period < format.periods -> closed.copy(phase = BoutPhase.REST, restSinceMs = e.atMs)
                    s.left == s.right -> closed.copy(phase = BoutPhase.NEEDS_PRIORITY)
                    else -> finished(closed, leader(s))
                }
            }
            BoutEventType.PRIORITY -> s.copy(phase = BoutPhase.READY, decider = true, priority = e.side)
            BoutEventType.FINISH -> finished(
                stopped,
                when {
                    // Time was already up, so the score stands even if nobody pressed "End of time".
                    s.periodOver && s.decider -> s.priority
                    s.periodOver && s.period >= format.periods -> leader(s)
                    // Stopping a pool or elimination bout early leaves it without a winner.
                    else -> if (format.target == null) leader(s) else null
                },
            )
        }
    }

    private fun plusOne(s: BoutState, side: FencerSide): BoutState =
        if (side == FencerSide.LEFT) s.copy(left = s.left + 1) else s.copy(right = s.right + 1)

    /** After the score changed: is the bout won, or the sabre break reached? */
    private fun settle(s: BoutState): BoutState {
        val target = format.target
        val top = maxOf(s.left, s.right)
        return when {
            // The second case is a red card given after time, while lots were still to be drawn.
            (s.decider || s.phase == BoutPhase.NEEDS_PRIORITY) && s.left != s.right -> finished(s, leader(s))
            target != null && top >= target -> finished(s, leader(s))
            weapon == FencingWeapon.SABRE && format == BoutFormat.ELIMINATION &&
                s.period == 1 && top >= BoutFormat.SABRE_BREAK && s.phase == BoutPhase.HALTED ->
                s.copy(periodOver = true)
            else -> s
        }
    }

    private fun leader(s: BoutState): FencerSide? = when {
        s.left > s.right -> FencerSide.LEFT
        s.right > s.left -> FencerSide.RIGHT
        else -> null
    }

    private fun finished(s: BoutState, winner: FencerSide?): BoutState =
        s.copy(phase = BoutPhase.FINISHED, winner = winner, phraseOpen = false, periodOver = false, restSinceMs = null)

    private fun limitMs(s: BoutState): Long? = (if (s.decider) BoutFormat.DECIDER_S else limitS)?.let { it * 1000L }

    /** Stops the clock at the limit, however late the app looked at it. */
    private fun timeOut(s: BoutState, nowMs: Long): BoutState {
        val limit = limitMs(s) ?: return s
        if (s.phase != BoutPhase.FENCING || s.watch.elapsedMs(nowMs) < limit) return s
        return s.copy(phase = BoutPhase.HALTED, watch = Stopwatch(limit), periodOver = true)
    }

    /** [mySide] is null when the user refereed two other people. */
    fun toRecord(id: String, mySide: FencerSide?, opponent: String?, nowMs: Long): BoutRecord {
        val s = state(nowMs)
        val me = mySide ?: FencerSide.LEFT
        fun who(side: FencerSide?): String? = when (side) {
            null -> null
            me -> "me"
            else -> "them"
        }
        return BoutRecord(
            id = id,
            weapon = weapon.id,
            format = format.id,
            fenced = mySide != null,
            myScore = s.score(me),
            theirScore = s.score(me.other),
            winner = who(s.winner),
            fencingTimeS = ((s.earlierMs + s.watch.elapsedMs(nowMs)) / 1000).toInt(),
            myCards = s.cards(me).map { it.name.lowercase() },
            theirCards = s.cards(me.other).map { it.name.lowercase() },
            doubles = s.doubles,
            touches = s.touches.map { TouchRecord(who(it.side) ?: "both", it.action, it.zone) },
            opponent = opponent?.trim()?.take(MAX_NAME)?.ifBlank { null },
        )
    }

    companion object {
        const val MAX_NAME = 40
        private val STRUCTURAL = setOf(BoutEventType.END_PERIOD, BoutEventType.PRIORITY, BoutEventType.FINISH)
    }
}
