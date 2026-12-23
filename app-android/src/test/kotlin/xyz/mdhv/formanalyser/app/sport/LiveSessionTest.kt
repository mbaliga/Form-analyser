package xyz.mdhv.formanalyser.app.sport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.mdhv.crocodyl.fencing.Bout
import xyz.mdhv.crocodyl.fencing.BoutFormat
import xyz.mdhv.crocodyl.fencing.FencerSide
import xyz.mdhv.crocodyl.fencing.FencingWeapon
import xyz.mdhv.crocodyl.muaythai.RoundPlan
import xyz.mdhv.crocodyl.muaythai.RoundTimer
import xyz.mdhv.crocodyl.session.SegmentKind
import xyz.mdhv.crocodyl.session.SessionClock

class LiveSessionTest {
    private val start = 1_000_000L

    private fun session(sport: String) = LiveSession("s", sport, SessionClock.begin(SegmentKind.MAIN, start))

    @Test
    fun `a session under way survives being written and read back`() {
        val bout = Bout(FencingWeapon.EPEE, BoutFormat.POOL).allez(start).touch(FencerSide.LEFT, start + 4_000)
        val live = session("fencing").copy(
            bout = LiveBout("b", bout, FencerSide.RIGHT, "Sam"),
            timer = LiveRounds(RoundTimer(RoundPlan(3, 180, 60)).start(start), "pads", mapOf(2 to "sparring"), mapOf(1 to listOf("teeps"))),
            climb = LiveClimb("c", "boulder", "v_scale", "V3", "slab", listOf(start)),
        )
        assertEquals(live, LiveSession.decode(LiveSession.encode(live)))
    }

    @Test
    fun `unreadable text is dropped instead of crashing the screen`() {
        assertNull(LiveSession.decode(null))
        assertNull(LiveSession.decode("{\"id\":1"))
        assertNull(LiveSession.decode(LiveSession.encode(session("chess"))))
    }

    @Test
    fun `finishing keeps a bout that was still open`() {
        val bout = Bout(FencingWeapon.FOIL, BoutFormat.POOL).allez(start).touch(FencerSide.RIGHT, start + 4_000)
        val document = session("fencing").copy(bout = LiveBout("b", bout, FencerSide.RIGHT)).toDocument(start + 60_000, "  ")
        val record = document.bouts.single()
        assertEquals(1, record.myScore)
        assertNull("a bout cut off by the end of the session was not won", record.winner)
        assertEquals(60, document.segments.single().durationS)
        assertNull(document.note)
    }

    @Test
    fun `an untouched bout and an untried climb leave no record`() {
        val document = session("fencing").copy(
            bout = LiveBout("b", Bout(FencingWeapon.FOIL, BoutFormat.POOL), null),
            climb = LiveClimb("c", "boulder", "v_scale", "V3", "slab"),
        ).toDocument(start + 1_000, null)
        assertTrue(document.isEmpty)
    }

    @Test
    fun `the plan is kept with the rounds, also when the timer is still open`() {
        val timer = LiveRounds(RoundTimer(RoundPlan(3, 180, 60)).start(start), "pads")
        // Ten seconds to get ready, one round, its rest, and a minute of the second round.
        val document = session("muay_thai").copy(timer = timer, plannedRounds = 5).toDocument(start + 310_000, null)
        assertEquals(8, document.plannedRounds)
        assertEquals(listOf(180, 60), document.rounds.map { it.workS })
        assertEquals(listOf(180, 180), document.rounds.map { it.plannedS })
    }

    @Test
    fun `only a named climb names its film`() {
        val climb = LiveClimb("c", "boulder", "v_scale", "V3", "slab", listOf(start), " Arete ")
        assertEquals("Arete / V3", climb.filmLabel())
        assertEquals("Arete", climb.close("sent", null).name)
        assertNull(climb.copy(name = " ").filmLabel())
        assertNull(climb.copy(name = " ").close("sent", null).name)
    }

    @Test
    fun `focus carries on until it is changed`() {
        val rounds = LiveRounds(RoundTimer(RoundPlan(4, 180, 60)), "pads", mapOf(3 to "sparring"))
        assertEquals(listOf("pads", "pads", "sparring", "sparring"), (1..4).map { rounds.focusOf(it).id })
    }
}
