package xyz.mdhv.crocodyl.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionCodecTest {
    private val document = SessionDocument(
        segments = listOf(SessionSegment("warm_up", 600), SessionSegment("main", 1800)),
        bouts = listOf(
            BoutRecord("b", "epee", "pool", true, 5, 3, "me", 140, listOf("yellow"), doubles = 1,
                touches = listOf(TouchRecord("me", "riposte", "hand"), TouchRecord("both")), opponent = "Sam"),
        ),
        rounds = listOf(RoundRecord("pads", 180, 60, listOf("kicks"))),
        climbs = listOf(ClimbRecord("c", "lead", "french", "6b", "overhang", 2, "sent", "redpoint")),
        reviews = listOf(MovementReview("lunge", 30, 0.8, mapOf("lunges" to 6.0))),
        note = "Tired",
    )

    @Test fun roundTrips() = assertEquals(document, SessionCodec.decode(SessionCodec.encode(document)))

    @Test fun alwaysWritesItsVersion() =
        assertTrue(SessionCodec.encode(SessionDocument()).contains("\"schemaVersion\":2"))

    @Test fun ignoresFieldsFromALaterVersion() {
        val later = """{"schemaVersion":3,"note":"hi","heartRate":[1,2],"climbs":[{"id":"c","discipline":"boulder","gradeSystem":"v_scale","grade":"V2","result":"sent","holds":9}]}"""
        assertEquals("V2", SessionCodec.decode(later)?.climbs?.single()?.grade)
    }

    @Test fun readsTheFirstMuayThaiJournal() {
        val v1 = """{"schemaVersion":1,"focus":"pads","rounds":[{"index":1,"workSeconds":180,"restSeconds":60,"effortRpe":7},{"index":2,"workSeconds":180,"restSeconds":60,"effortRpe":null}]}"""
        assertEquals(listOf(RoundRecord("pads", 180, 60), RoundRecord("pads", 180, 60)), SessionCodec.decode(v1)?.rounds)
    }

    @Test fun readsTheFirstBoulderingJournal() {
        val v1 = """{"schemaVersion":1,"problems":[{"id":"p","gradeSystem":"font","gradeLabel":"6A+","style":"slab","attempts":3,"outcome":"top"}]}"""
        val climb = SessionCodec.decode(v1)!!.climbs.single()
        assertEquals(ClimbRecord("p", "boulder", "font", "6A+", "slab", 3, "sent"), climb)
    }

    @Test fun refusesTextThatIsNotASession() {
        assertNull(SessionCodec.decode("not json"))
        assertNull(SessionCodec.decode("[1,2]"))
    }

    @Test fun sportIdsNeverChange() {
        // Stored in the database and in exports people already have.
        assertEquals(listOf("archery", "fencing", "muay_thai", "bouldering"), Sport.entries.map { it.id })
    }
}
