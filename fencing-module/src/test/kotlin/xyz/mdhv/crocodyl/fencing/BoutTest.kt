package xyz.mdhv.crocodyl.fencing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import xyz.mdhv.crocodyl.fencing.FencerSide.LEFT
import xyz.mdhv.crocodyl.fencing.FencerSide.RIGHT

class BoutTest {
    private fun epee(format: BoutFormat = BoutFormat.POOL) = Bout(FencingWeapon.EPEE, format)
    private fun foil(format: BoutFormat = BoutFormat.POOL) = Bout(FencingWeapon.FOIL, format)
    private fun sabre(format: BoutFormat = BoutFormat.ELIMINATION) = Bout(FencingWeapon.SABRE, format)

    /** Allez, two seconds of fencing, touch. Each phrase starts ten seconds after the last. */
    private fun Bout.phrases(vararg sides: FencerSide): Bout {
        val start = (events.lastOrNull()?.atMs ?: 0) + 8_000
        return sides.foldIndexed(this) { i, b, side -> b.allez(start + i * 10_000L).touch(side, start + i * 10_000L + 2_000) }
    }

    private fun Bout.end() = state(events.lastOrNull()?.atMs ?: 0)

    @Test
    fun `a touch needs a phrase and stops the clock`() {
        assertEquals(0, foil().touch(LEFT, 0).end().left, "nothing was fenced yet")
        val b = foil().allez(0).touch(LEFT, 4_000)
        assertEquals(1, b.end().left)
        assertEquals(BoutPhase.HALTED, b.end().phase)
        assertEquals(176_000, b.remainingMs(b.state(60_000), 60_000), "the clock does not run between phrases")
        assertEquals(1, b.touch(LEFT, 5_000).end().left, "one phrase gives one touch")
    }

    @Test
    fun `the referee can judge the phrase after halt`() {
        val b = foil().allez(0).halt(3_000).touch(RIGHT, 9_000)
        assertEquals(1, b.end().right)
        assertEquals(177_000, b.remainingMs(b.end(), 9_000))
    }

    @Test
    fun `a pool bout ends at five`() {
        val b = foil().phrases(LEFT, LEFT, RIGHT, LEFT, LEFT, LEFT)
        assertEquals(BoutPhase.FINISHED, b.end().phase)
        assertEquals(LEFT, b.end().winner)
        assertEquals(b, b.allez(999_000), "nothing more can be fenced")
    }

    @Test
    fun `epee scores both on a double and foil does not`() {
        assertEquals(1 to 1, epee().allez(0).double(1_000).end().let { it.left to it.right })
        assertEquals(1, epee().allez(0).double(1_000).end().doubles)
        assertEquals(0 to 0, foil().allez(0).double(1_000).end().let { it.left to it.right })
    }

    @Test
    fun `a double at four all does not decide the bout`() {
        val fourAll = epee().phrases(LEFT, RIGHT, LEFT, RIGHT, LEFT, RIGHT, LEFT, RIGHT)
        val now = fourAll.events.last().atMs
        val doubled = fourAll.allez(now + 1_000).double(now + 2_000)
        assertEquals(4 to 4, doubled.end().let { it.left to it.right })
        assertEquals(BoutPhase.HALTED, doubled.end().phase)
        assertEquals(LEFT, doubled.phrases(LEFT).end().winner)
    }

    @Test
    fun `a double can win the bout for the leader`() {
        val b = epee().phrases(LEFT, LEFT, LEFT, LEFT, RIGHT)
        val now = b.events.last().atMs
        val end = b.allez(now + 1).double(now + 2).end()
        assertEquals(5 to 2, end.left to end.right)
        assertEquals(LEFT, end.winner)
    }

    @Test
    fun `time runs out at the limit however late it is noticed`() {
        val b = foil().phrases(LEFT)
        val t = b.events.last().atMs + 1_000
        val late = b.allez(t).state(t + 3_600_000)
        assertTrue(late.periodOver)
        assertEquals(180_000, late.watch.countedMs)
        assertFalse(b.allez(t).state(t + 177_000).periodOver)
        val done = b.allez(t).endPeriod(t + 3_600_000)
        assertEquals(LEFT, done.end().winner)
    }

    @Test
    fun `the last phrase can still be judged after time`() {
        val b = foil().allez(0).touch(RIGHT, 200_000)
        assertEquals(1, b.end().right)
        assertTrue(b.end().periodOver)
        assertEquals(RIGHT, b.endPeriod(201_000).end().winner)
    }

    @Test
    fun `level at time goes to priority and one deciding minute`() {
        val level = epee().allez(0).endPeriod(180_000)
        assertEquals(BoutPhase.NEEDS_PRIORITY, level.end().phase)
        assertEquals(level, level.allez(181_000), "lots come first")
        val drawn = level.priority(RIGHT, 182_000).allez(190_000)
        assertEquals(60_000, drawn.remainingMs(drawn.state(190_000), 190_000))

        assertEquals(0, drawn.double(195_000).end().left, "a double does not decide it")
        assertEquals(LEFT, drawn.touch(LEFT, 200_000).end().winner)
        assertEquals(RIGHT, drawn.endPeriod(250_000).end().winner, "priority decides when nobody scores")
    }

    @Test
    fun `an elimination bout has three periods with rests`() {
        val first = foil(BoutFormat.ELIMINATION).allez(0).endPeriod(180_000)
        assertEquals(BoutPhase.REST, first.end().phase)
        val second = first.allez(240_000)
        assertEquals(2, second.end().period)
        val third = second.endPeriod(420_000).allez(480_000).endPeriod(660_000)
        assertEquals(BoutPhase.NEEDS_PRIORITY, third.end().phase)
    }

    @Test
    fun `sabre breaks at eight in the first period only`() {
        val eight = sabre().phrases(*Array(8) { LEFT })
        assertTrue(eight.end().periodOver)
        val now = eight.events.last().atMs
        val second = eight.endPeriod(now + 1_000)
        assertEquals(BoutPhase.REST, second.end().phase)
        assertFalse(second.phrases(LEFT).end().periodOver)
        assertFalse(foil(BoutFormat.ELIMINATION).phrases(*Array(8) { LEFT }).end().periodOver)
    }

    @Test
    fun `cards follow the penalty ladder`() {
        val warned = foil().card(LEFT, Card.YELLOW, 0)
        assertEquals(0, warned.end().right)
        val again = warned.card(LEFT, Card.YELLOW, 1)
        assertEquals(listOf(Card.YELLOW, Card.RED), again.end().leftCards)
        assertEquals(1, again.end().right, "a red card gives the opponent a touch")
        val excluded = foil().phrases(LEFT, LEFT).card(LEFT, Card.BLACK, 99_000)
        assertEquals(RIGHT, excluded.end().winner)
    }

    @Test
    fun `a red card can end the bout`() {
        val b = foil().phrases(RIGHT, RIGHT, RIGHT, RIGHT)
        assertEquals(RIGHT, b.card(LEFT, Card.RED, 99_000).end().winner)
    }

    @Test
    fun `undo takes back the last decision and keeps the clock stopped`() {
        val b = foil().allez(0).touch(LEFT, 4_000)
        val undone = b.undo()
        assertEquals(0, undone.end().left)
        assertEquals(176_000, undone.remainingMs(undone.state(50_000), 50_000))
        assertEquals(1, undone.touch(RIGHT, 51_000).end().right, "the same phrase can be judged again")

        val won = foil().phrases(LEFT, LEFT, LEFT, LEFT, LEFT)
        assertEquals(BoutPhase.HALTED, won.undo().end().phase)
        assertNull(won.undo().end().winner)
        assertFalse(foil().canUndo)
    }

    @Test
    fun `a rest that has been fenced past cannot be undone`() {
        val b = foil(BoutFormat.ELIMINATION).allez(0).endPeriod(180_000)
        assertTrue(b.canUndo)
        assertFalse(b.allez(240_000).canUndo)
    }

    @Test
    fun `open practice has no clock and no target`() {
        val b = Bout(FencingWeapon.SABRE, BoutFormat.PRACTICE).phrases(*Array(20) { RIGHT })
        assertNull(b.remainingMs(b.end(), 0))
        assertEquals(20, b.end().right)
        assertEquals(RIGHT, b.finish(999_000).end().winner)
    }

    @Test
    fun `a pool bout stopped early has no winner`() {
        val s = foil().phrases(LEFT, LEFT, RIGHT).finish(60_000).end()
        assertEquals(BoutPhase.FINISHED, s.phase)
        assertNull(s.winner)
    }

    @Test
    fun `a bout finished after time ran out keeps its winner`() {
        val led = foil().phrases(LEFT, LEFT, RIGHT).allez(100_000).finish(400_000).end()
        assertEquals(BoutPhase.FINISHED to LEFT, led.phase to led.winner)
        // Level at time, with no lots drawn: nobody won.
        assertNull(foil().allez(0).finish(200_000).end().winner)
        // The minute of priority ran out.
        val priority = foil().allez(0).endPeriod(180_000).priority(RIGHT, 181_000).allez(182_000).finish(250_000).end()
        assertEquals(RIGHT, priority.winner)
        // The first of three periods ran out, so there was more to fence.
        assertNull(foil(BoutFormat.ELIMINATION).phrases(LEFT).allez(100_000).finish(400_000).end().winner)
    }

    @Test
    fun `a red card before lots are drawn decides the bout`() {
        val level = foil().allez(0).endPeriod(180_000)
        assertEquals(BoutPhase.NEEDS_PRIORITY, level.end().phase)
        val s = level.card(LEFT, Card.RED, 181_000).end()
        assertEquals(BoutPhase.FINISHED to RIGHT, s.phase to s.winner)
        assertEquals(BoutPhase.NEEDS_PRIORITY, level.card(LEFT, Card.YELLOW, 181_000).end().phase)
    }

    @Test
    fun `a double at the last touch says it did not count`() {
        val level = epee().phrases(LEFT, RIGHT, LEFT, RIGHT, LEFT, RIGHT, LEFT, RIGHT)
        val both = level.allez(200_000).double(201_000)
        assertEquals(4 to 4, both.end().left to both.end().right)
        assertTrue(both.end().doubleIgnored)
        assertFalse(both.allez(202_000).end().doubleIgnored)
    }

    @Test
    fun `the record is written from the fencer's side`() {
        val b = epee().phrases(RIGHT, LEFT).describeLastTouch(TouchAction.RIPOSTE, TouchZone.HAND)
        val r = b.finish(60_000).toRecord("b1", RIGHT, "  Priya  ", 60_000)
        assertEquals(1 to 1, r.myScore to r.theirScore)
        assertEquals(listOf("me", "them"), r.touches.map { it.scorer })
        assertEquals("riposte" to "hand", r.touches.last().let { it.action to it.zone })
        assertEquals("Priya", r.opponent)
        assertNull(r.winner)
        assertEquals(4, r.fencingTimeS)
        assertFalse(b.toRecord("b2", null, null, 0).fenced)
    }
}
