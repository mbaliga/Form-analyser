package xyz.mdhv.formanalyser.app.sport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import xyz.mdhv.crocodyl.session.BoutRecord
import xyz.mdhv.crocodyl.session.ClimbRecord
import xyz.mdhv.crocodyl.session.MovementReview
import xyz.mdhv.crocodyl.session.RoundRecord
import xyz.mdhv.crocodyl.session.SessionDocument
import xyz.mdhv.crocodyl.session.SessionSegment
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.crocodyl.session.TouchRecord

class SportSummaryTest {
    private fun bout(id: String, winner: String?, fenced: Boolean = true, touches: List<TouchRecord> = emptyList()) =
        BoutRecord(id, "epee", "pool", fenced, 5, 3, winner, touches = touches)

    @Test
    fun `fencing line counts only bouts that were fenced and decided`() {
        val document = SessionDocument(bouts = listOf(bout("a", "me"), bout("b", "them"), bout("c", "me", fenced = false)))
        assertEquals("2 bouts, 1 won / Épée", SportSummary.line(Sport.FENCING, document, 600))
        assertEquals("1 bout / Épée", SportSummary.line(Sport.FENCING, SessionDocument(bouts = listOf(bout("a", null))), 600))
        val refereed = SessionDocument(bouts = listOf(bout("c", "me", fenced = false)))
        assertEquals("1 bout refereed / Épée", SportSummary.line(Sport.FENCING, refereed, 600))
    }

    @Test
    fun `a session with only a warm-up falls back to the time`() {
        assertEquals("Fencing / 10 min", SportSummary.line(Sport.FENCING, SessionDocument(), 600))
        assertEquals("Archery / 1 h 05", SportSummary.line(Sport.ARCHERY, SessionDocument(), 3900))
    }

    @Test
    fun `rounds and climbs are counted`() {
        val rounds = SessionDocument(rounds = listOf(RoundRecord("pads", 180), RoundRecord("pads", 180), RoundRecord("sparring", 60)))
        assertEquals("3 rounds / 7 min / Pads", SportSummary.line(Sport.MUAY_THAI, rounds, 900))
        val climbs = SessionDocument(
            climbs = listOf(
                ClimbRecord("a", "boulder", "v_scale", "V3", attempts = 2, result = "sent"),
                ClimbRecord("b", "boulder", "v_scale", "V5", attempts = 4, result = "not_sent"),
            )
        )
        assertEquals("2 climbs, 1 sent / Hardest V3", SportSummary.line(Sport.CLIMBING, climbs, 900))
    }

    @Test
    fun `an unnamed touch is not counted as any action`() {
        val touches = listOf(TouchRecord("me", "riposte"), TouchRecord("me"), TouchRecord("them", "attack"), TouchRecord("me", "riposte"))
        val bouts = listOf(bout("a", "me", touches = touches))
        assertEquals(listOf("Riposte" to 2), SportSummary.actionsScored(bouts, "me"))
        assertEquals(listOf("Attack" to 1), SportSummary.actionsScored(bouts, "them"))
    }

    @Test
    fun `a bout says how it ended and a climb how it went`() {
        assertEquals("Sam / Won", SportSummary.boutResult(bout("a", "me").copy(opponent = "Sam")))
        assertEquals("Stopped early", SportSummary.boutResult(bout("a", null)))
        assertEquals("Level", SportSummary.boutResult(bout("a", null).copy(format = "practice")))
        assertEquals("Refereed", SportSummary.boutResult(bout("a", "me", fenced = false)))
        val lead = ClimbRecord("a", "lead", "french", "6a", "overhang", 1, "sent", "onsight")
        assertEquals("Sent, onsight / 1 attempt / Lead / Overhang", SportSummary.climbResult(lead))
        assertEquals("Not sent / 3 attempts", SportSummary.climbResult(ClimbRecord("a", "boulder", "v_scale", "V3", attempts = 3, result = "not_sent")))
    }

    @Test
    fun `features never carry names`() {
        val named = bout("a", "me").copy(opponent = "Someone")
        val features = SportSummary.features(SessionDocument(segments = listOf(SessionSegment("main", 600)), bouts = listOf(named)))
        assertEquals(600.0, features["segment_main_s"])
        assertEquals(1.0, features["bouts_won"])
        assertFalse(features.toString().contains("Someone"))
    }

    @Test
    fun `a countdown shows zero only at the end`() {
        assertEquals("3:00", SportSummary.countdown(180_000))
        assertEquals("0:01", SportSummary.countdown(1))
        assertEquals("0:00", SportSummary.countdown(0))
        assertEquals("1:02:03", SportSummary.clock(3_723_000))
    }

    @Test
    fun `a corrected score decides who won, unless the bout was stopped early`() {
        assertEquals("them", bout("a", "me").corrected(3, 5).winner)
        assertEquals("me", bout("a", "me").corrected(5, 3).winner)
        assertEquals(null, bout("a", null).copy(myScore = 2, theirScore = 1).corrected(2, 3).winner)
        assertEquals("Time ran out", "me", bout("a", null).copy(myScore = 0, theirScore = 0).corrected(4, 3, decided = true).winner)
        val open = bout("a", null).copy(format = "practice", myScore = 3, theirScore = 3)
        assertEquals("me", open.corrected(4, 3).winner)
        assertEquals(null, open.corrected(4, 3).corrected(3, 3).winner)
    }

    @Test
    fun `a lowered score keeps no more touches than it has`() {
        val touches = listOf("me", "them", "me", "both").map { xyz.mdhv.crocodyl.session.TouchRecord(it) }
        val b = bout("a", "me").copy(myScore = 3, theirScore = 2, touches = touches)
        assertEquals(listOf("me", "them"), b.corrected(1, 2).touches.map { it.scorer })
        assertEquals("A raised score names nothing new", touches, b.corrected(5, 2).touches)
    }

    @Test
    fun `a corrected climb keeps no flash after more than one try or without a send`() {
        val climb = ClimbRecord("c", "boulder", "v", "V4", result = "sent", ascent = "flash")
        val flash = xyz.mdhv.crocodyl.bouldering.Ascent.FLASH
        assertEquals("flash", climb.corrected("V5", 1, "sent", flash).ascent)
        assertEquals(null, climb.corrected("V5", 2, "sent", flash).ascent)
        assertEquals(null, climb.corrected("V5", 1, "not_sent", flash).ascent)
        assertEquals("A cleared grade keeps the old one", "V4", climb.corrected(" ", 1, "sent", flash).grade)
    }

    @Test
    fun `a round taken out is not missing from the plan`() {
        val rounds = List(3) { RoundRecord("pads", 180) }
        val document = SessionDocument(rounds = rounds, plannedRounds = 5)
        assertEquals(4, document.with(document.counted.copy(rounds = rounds.drop(1))).plannedRounds)
        assertEquals(0, document.with(document.counted.copy(rounds = emptyList())).plannedRounds)
    }

    @Test
    fun `a film follows its climb when the grade is corrected`() {
        val arete = ClimbRecord("c", "boulder", "v", "V4", result = "sent", name = "Arete")
        val slab = ClimbRecord("d", "boulder", "v", "V2", result = "sent", name = "Slab")
        fun film(label: String?) = MovementReview("climb", 30, 1.0, label = label)
        val document = SessionDocument(climbs = listOf(arete, slab), reviews = listOf(film("Arete / V4"), film("Slab / V2"), film(null)))
        val corrected = document.with(document.counted.copy(climbs = listOf(arete.copy(grade = "V5"), slab)))
        assertEquals(listOf("Arete / V5", "Slab / V2", null), corrected.reviews.map { it.label })
    }
}
