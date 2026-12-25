package xyz.mdhv.formanalyser.app.capture

/** Whether a denied camera permission can still be requested, or must be changed in app settings. */
internal fun cameraPermissionRequiresSettings(
    requestCompleted: Boolean,
    granted: Boolean,
    shouldShowRationale: Boolean,
): Boolean = requestCompleted && !granted && !shouldShowRationale

/**
 * Capture is safe to begin only once a session is saved and the camera can be used. The recording also
 * has to be worth something: either the phone can read the pose, or the video itself is kept. The pose
 * library exists for 64-bit ARM phones only, so an older phone can still film.
 */
internal fun captureCanStart(
    hasCameraHardware: Boolean,
    permissionGranted: Boolean,
    poseModelAvailable: Boolean,
    sessionReady: Boolean,
    keepsVideo: Boolean = false,
): Boolean = hasCameraHardware && permissionGranted && (poseModelAvailable || keepsVideo) && sessionReady
