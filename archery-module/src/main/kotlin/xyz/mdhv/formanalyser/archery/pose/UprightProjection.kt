package xyz.mdhv.formanalyser.archery.pose

/**
 * Turns the pose model's image-normalised landmarks into upright, square-pixel coordinates.
 *
 * Two separate distortions have to be undone before any angle means anything:
 *
 * 1. **Rotation.** CameraX hands the analyser the sensor's own buffer, which is sideways whenever
 *    the phone is held upright, together with the clockwise rotation that would make it upright.
 *    MediaPipe rotates internally to find the body, then projects the landmarks back onto the buffer
 *    it was given, so the result is still sideways. Read directly, an upright spine measures as
 *    lying flat and a level shoulder line as vertical.
 * 2. **Aspect.** x is a fraction of the width and y a fraction of the height. On a 3:4 frame a true
 *    45° segment reads as 37° in portrait and 53° in landscape, so the same posture would score
 *    differently depending on how the phone was propped.
 *
 * Output coordinates share one unit, the upright image height: y runs 0..1 downward and x runs
 * 0..(width / height).
 */
class UprightProjection(bufferWidth: Int, bufferHeight: Int, rotationDegrees: Int) {
    private val turn: Int = Math.floorMod(rotationDegrees, 360)

    /** Width of the upright frame in units of its height. */
    val aspect: Double

    init {
        require(bufferWidth > 0 && bufferHeight > 0) { "frame dimensions must be positive" }
        require(turn % 90 == 0) { "rotation must be a multiple of 90 degrees" }
        val sideways = turn == 90 || turn == 270
        val uprightWidth = if (sideways) bufferHeight else bufferWidth
        val uprightHeight = if (sideways) bufferWidth else bufferHeight
        aspect = uprightWidth.toDouble() / uprightHeight
    }

    fun project(landmark: Landmark): Landmark {
        val (u, v) = when (turn) {
            90 -> 1.0 - landmark.y to landmark.x
            180 -> 1.0 - landmark.x to 1.0 - landmark.y
            270 -> landmark.y to 1.0 - landmark.x
            else -> landmark.x to landmark.y
        }
        return landmark.copy(x = u * aspect, y = v)
    }
}
