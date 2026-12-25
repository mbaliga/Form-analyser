package xyz.mdhv.formanalyser.app.sport

import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import xyz.mdhv.crocodyl.session.BoutRecord
import xyz.mdhv.crocodyl.session.ClimbRecord
import xyz.mdhv.crocodyl.session.MovementReview
import xyz.mdhv.crocodyl.session.RoundRecord
import xyz.mdhv.crocodyl.session.SessionDocument
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.crocodyl.session.TouchRecord

class SportTrendsTest {
    private val usual = Locale.getDefault()

    @Before fun plainNumbers() = Locale.setDefault(Locale.US)
    @After fun restore() = Locale.setDefault(usual)

    private fun bout(weapon: String, vararg touches: TouchRecord) =
        BoutRecord("b", weapon, "pool", true, 5, 3, "me", touches = touches.toList())

    @Test
    fun `fencing says what scores and where, and names the weapon only when there are several`() {
        val epee = bout("epee", TouchRecord("me", "riposte", "hand"), TouchRecord("me", null, "hand"), TouchRecord("them", "attack", "arm"))
        assertEquals(
            listOf(
                "Épée" to "1 won, 0 lost / touches 5 to 3",
                "You score with" to "Riposte 1",
                "You land on" to "Hand 2",
                "Scored against you" to "Attack 1",
                "You are hit on" to "Arm 1",
            ),
            SportTrends.lines(Sport.FENCING, listOf(SessionDocument(bouts = listOf(epee)))),
        )
        val both = SportTrends.lines(Sport.FENCING, listOf(SessionDocument(bouts = listOf(epee, bout("foil", TouchRecord("me", "attack"))))))
        assertTrue("Foil / you score with" to "Attack 1" in both)
    }

    @Test
    fun `lunges show how steady they are becoming`() {
        fun film(spread: Double) = SessionDocument(reviews = listOf(MovementReview("footwork", 40, .9, mapOf("lunge_spread_pct" to spread))))
        assertEquals(listOf("Lunge width varies by" to "14%  >  9%"), SportTrends.lines(Sport.FENCING, listOf(film(14.0), film(9.0))))
        assertEquals(emptyList<Any>(), SportTrends.lines(Sport.FENCING, listOf(film(14.0))))
    }

    @Test
    fun `rounds are set against the plan and techniques against each other`() {
        val session = SessionDocument(
            rounds = listOf(
                RoundRecord("pads", 180, techniques = listOf("kicks", "teeps"), plannedS = 180),
                RoundRecord("pads", 100, techniques = listOf("kicks"), plannedS = 180),
            ),
            plannedRounds = 3,
        )
        val old = SessionDocument(rounds = listOf(RoundRecord("sparring", 180)))
        assertEquals(
            listOf(
                "3 rounds" to "8 min",
                "Against the plan" to "2 of 3 rounds, 1 cut short",
                "Working on" to "Pads 2, Sparring 1",
                "Rounds with" to "Kicks 2, Teeps 1",
                "Not worked on" to "Punches, Elbows, Knees, Clinch, Defence, Footwork",
            ),
            SportTrends.lines(Sport.MUAY_THAI, listOf(old, session)),
        )
    }

    private fun climb(scale: String, grade: String, attempts: Int, sent: Boolean, name: String? = null) =
        ClimbRecord("c", "boulder", scale, grade, attempts = attempts, result = if (sent) "sent" else "not_sent", name = name)

    @Test
    fun `many boulder grades never hide the routes`() {
        val boulders = (0..8).map { climb("v_scale", "V$it", 2, true) }
        val lines = SportTrends.lines(Sport.CLIMBING, listOf(SessionDocument(climbs = boulders + climb("french", "6a", 1, true))))
        assertEquals("6a French" to "1 of 1 sent / 1 attempt to send", lines.last())
        assertEquals("V8 V" to "1 of 1 sent / 2 attempts to send", lines.first())
        assertEquals(6, lines.size)
    }

    @Test
    fun `attempts from before the last month count towards a send`() {
        val before = SessionDocument(climbs = listOf(climb("v_scale", "V5", 20, false, "Arete"), climb("v_scale", "V3", 4, true, "Slab")))
        val now = SessionDocument(climbs = listOf(climb("v_scale", "V5", 1, true, "Arete"), climb("v_scale", "V3", 1, true, "Slab")))
        assertEquals(
            // The slab was sent long ago, so this month says nothing about how long it takes.
            listOf("V5 V" to "1 of 1 sent / 21 attempts to send", "V3 V" to "1 of 1 sent / 1 attempt"),
            SportTrends.lines(Sport.CLIMBING, listOf(now), listOf(before)),
        )
    }

    @Test
    fun `a named climb is followed over sessions`() {
        val sessions = listOf(
            SessionDocument(climbs = listOf(climb("v_scale", "V5", 6, false, "Arete"))),
            SessionDocument(climbs = listOf(climb("v_scale", "V5", 3, true, "arete"), climb("v_scale", "V6", 1, false, "Roof"))),
        )
        assertEquals(
            listOf("Roof V6" to "1 attempt / 1 visit", "arete V5" to "Sent after 9 attempts / 2 visits"),
            SportTrends.projects(sessions),
        )
    }
}
