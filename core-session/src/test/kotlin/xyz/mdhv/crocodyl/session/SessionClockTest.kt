package xyz.mdhv.crocodyl.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SessionClockTest {
    private val clock = SessionClock.begin(SegmentKind.WARM_UP, 0)

    @Test fun recordsEachPartInOrder() {
        val done = clock.switchTo(SegmentKind.DRILLS, 600_000).switchTo(SegmentKind.MAIN, 1_200_000).finish(3_000_000)
        assertEquals(
            listOf(SessionSegment("warm_up", 600), SessionSegment("drills", 600), SessionSegment("main", 1800)),
            done,
        )
    }

    @Test fun pausesAreNotTraining() {
        val paused = clock.pause(60_000)
        assertTrue(paused.isPaused)
        val resumed = paused.resume(500_000)
        assertEquals(90_000, resumed.segmentMs(530_000))
        assertEquals(listOf(SessionSegment("warm_up", 90)), resumed.finish(530_000))
    }

    @Test fun aPartOnlyPassedThroughIsNotRecorded() {
        val done = clock.switchTo(SegmentKind.DRILLS, 300_000).switchTo(SegmentKind.CORE, 302_000).finish(400_000)
        assertEquals(listOf("warm_up", "core"), done.map { it.kind })
    }

    @Test fun returningAfterAPassedPartContinuesTheSameOne() {
        val done = clock.switchTo(SegmentKind.DRILLS, 60_000).switchTo(SegmentKind.WARM_UP, 61_000).finish(121_000)
        assertEquals(listOf(SessionSegment("warm_up", 120)), done)
    }

    @Test fun totalCountsEveryPart() {
        assertEquals(700_000, clock.switchTo(SegmentKind.MAIN, 600_000).totalMs(700_000))
    }

    @Test fun aClockSetBackwardsLosesNothing() {
        val watch = Stopwatch().start(1_000_000).stop(1_060_000).start(500_000)
        assertEquals(60_000, watch.elapsedMs(400_000))
    }

    @Test fun startingARunningWatchDoesNotRestartIt() {
        assertEquals(5_000, Stopwatch().start(0).start(4_000).elapsedMs(5_000))
    }
}
