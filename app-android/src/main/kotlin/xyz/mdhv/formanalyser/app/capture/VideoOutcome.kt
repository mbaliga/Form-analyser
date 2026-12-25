package xyz.mdhv.formanalyser.app.capture

import androidx.camera.video.VideoRecordEvent.Finalize

/**
 * Whether a finished recording left a file that plays. CameraX also reports an error when a
 * recording ended early, for instance because the app left the screen, but the file is good up to
 * that moment.
 */
internal fun videoIsPlayable(error: Int): Boolean =
    error == Finalize.ERROR_NONE ||
        error == Finalize.ERROR_SOURCE_INACTIVE ||
        error == Finalize.ERROR_INSUFFICIENT_STORAGE ||
        error == Finalize.ERROR_FILE_SIZE_LIMIT_REACHED ||
        error == Finalize.ERROR_DURATION_LIMIT_REACHED
