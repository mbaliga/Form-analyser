package xyz.mdhv.formanalyser.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import xyz.mdhv.formanalyser.scoring.FaceLayout
import xyz.mdhv.formanalyser.scoring.scoreFromPlot

class EndScanPhotoTest {
    /** A face whose printed edge is 0.1 of the photo from its centre. */
    private fun marks(x: Float) = listOf(NormalizedTap(x, 0.5f), NormalizedTap(x + 0.1f, 0.5f))

    private fun score(tap: NormalizedTap, marks: List<NormalizedTap>, edge: Double, layout: FaceLayout) =
        plotOf(tap, marks, 0, edge)?.let { scoreFromPlot(it, layout).points }

    @Test
    fun aTripleFaceEndsAtTheSix() {
        val layout = FaceLayout.entries.first { it != FaceLayout.SINGLE }
        for (x in listOf(0.2f, 0.5f, 0.8f)) {
            // Rings of a triple are a fifth of its printed radius: 10, 9, 8, 7, 6 from the middle out.
            assertEquals(10, score(NormalizedTap(x + 0.015f, 0.5f), marks(x), 0.5, layout))
            assertEquals(8, score(NormalizedTap(x + 0.05f, 0.5f), marks(x), 0.5, layout))
            assertEquals(7, score(NormalizedTap(x, 0.5f - 0.07f), marks(x), 0.5, layout))
            assertEquals(6, score(NormalizedTap(x - 0.095f, 0.5f), marks(x), 0.5, layout))
            assertEquals(0, score(NormalizedTap(x + 0.12f, 0.5f), marks(x), 0.5, layout))
        }
    }

    @Test
    fun aFullFaceEndsAtTheOne() {
        assertEquals(1, score(NormalizedTap(0.595f, 0.5f), marks(0.5f), 1.0, FaceLayout.SINGLE))
        assertEquals(6, score(NormalizedTap(0.545f, 0.5f), marks(0.5f), 1.0, FaceLayout.SINGLE))
    }

    @Test
    fun aTapFarOffTheFaceIsRefusedInsteadOfCrashing() {
        assertNull(plotOf(NormalizedTap(0.8f, 0.5f), marks(0.2f), 0, 0.5))
        assertNull(plotOf(NormalizedTap(0.0f, 1.0f), marks(0.9f), 0, 1.0))
    }
}
