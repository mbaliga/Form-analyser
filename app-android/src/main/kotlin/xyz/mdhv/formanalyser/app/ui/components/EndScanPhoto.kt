package xyz.mdhv.formanalyser.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import kotlin.math.hypot
import xyz.mdhv.formanalyser.app.data.ScoringRepository
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleSegmented
import xyz.mdhv.formanalyser.scoring.FaceCalibration
import xyz.mdhv.formanalyser.scoring.FaceLayout
import xyz.mdhv.formanalyser.scoring.PlotPoint
import xyz.mdhv.formanalyser.scoring.scoreFromPlot

/** A place in the photo, both ways as a share of its width, so that a circle stays a circle. */
internal data class NormalizedTap(val x: Float, val y: Float)

/**
 * A photo the right way up and small enough to draw. A full-size camera picture can take all the
 * memory there is, and Android refuses to draw one past about 100 MB.
 */
internal fun decodePhoto(open: () -> InputStream?): Bitmap? =
    runCatching {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, size) }
        val options = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (maxOf(size.outWidth, size.outHeight) / inSampleSize > 4096) inSampleSize *= 2
        }
        open()?.use { BitmapFactory.decodeStream(it, null, options) }
            ?.let { upright(it, open()?.use { s -> runCatching { ExifInterface(s) }.getOrNull() }) }
    }.getOrNull()

/**
 * Where [tap] is on the whole face, from the face's own centre and edge marks. The edge is a ring at
 * [edgeRadius] of the whole face, which on a triple is the 6 and not the 1. Null when it is so far
 * off that it can't be an arrow in this face.
 */
internal fun plotOf(tap: NormalizedTap, marks: List<NormalizedTap>, faceIndex: Int, edgeRadius: Double): PlotPoint? {
    val centre = marks[0]
    val edge = marks[1]
    val whole = hypot(edge.x - centre.x, edge.y - centre.y).coerceAtLeast(.001f) / edgeRadius
    val x = (tap.x - centre.x) / whole
    val y = (centre.y - tap.y) / whole
    val limit = 1.5 * edgeRadius
    return if (x in -limit..limit && y in -limit..limit) PlotPoint(x, y, faceIndex) else null
}

/** Cameras store a sideways picture and a note on how to turn it. */
private fun upright(bitmap: Bitmap, exif: ExifInterface?): Bitmap {
    val degrees =
        when (exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees) }, true)
}

/**
 * Human-calibrated End Scan. A target photo is calibrated with centre + outer-ring taps, after
 * which arrow taps are converted to exact normalized target coordinates and provisional ring
 * scores. Nothing changes the scorecard until the existing confirmation gate is accepted.
 */
@Composable
fun EndScanPhoto(
    maxArrows: Int,
    faceLayout: FaceLayout,
    enabled: Boolean,
    onCandidates: (List<ScoringRepository.EndScanCandidate>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var uri by remember { mutableStateOf<Uri?>(null) }
    // Each face of a triple has its own centre and edge, so its marks are kept apart.
    var marks by remember(uri) { mutableStateOf<Map<Int, List<NormalizedTap>>>(emptyMap()) }
    var faceIndex by remember(uri) { mutableIntStateOf(0) }
    var tooFar by remember(uri) { mutableStateOf(false) }
    val taps = marks[faceIndex].orEmpty()
    val arrowTotal = marks.values.sumOf { (it.size - 2).coerceAtLeast(0) }
    // The outermost ring printed on the face: the 1 on a full face, the 6 on a triple.
    val edgeRadius = (11 - FaceCalibration.defaultBoundaryScore(faceLayout)) / 10.0
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        if (picked != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    picked,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            uri = picked
        }
    }
    val bitmap by produceState<android.graphics.Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            uri?.let { selected ->
                decodePhoto { context.contentResolver.openInputStream(selected) }
            }
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { picker.launch(arrayOf("image/*")) }, enabled = enabled) {
                Text(if (uri == null) "Choose target photo" else "Replace photo")
            }
            if (taps.isNotEmpty()) {
                OutlinedButton(onClick = { marks = marks + (faceIndex to taps.dropLast(1)) }, enabled = enabled) { Text("Undo tap") }
            }
        }
        if (faceLayout != FaceLayout.SINGLE) {
            HyleSegmented(listOf(0, 1, 2), faceIndex, { "Face ${it + 1}" }) {
                faceIndex = it
                tooFar = false
            }
        }
        val image = bitmap
        if (image != null) {
            // The whole photo is shown, whatever its shape: three faces under each other fill a tall one.
            var zoom by remember(uri) { mutableFloatStateOf(1f) }
            var pan by remember(uri) { mutableStateOf(Offset.Zero) }
            Text("Pinch to look closer.", color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.bodySmall)
            Box(
                Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height).clip(RoundedCornerShape(20.dp))
                    .background(Hyle.SurfaceVariant)
                    .pointerInput(uri) {
                        // Two fingers only, so one finger still marks an arrow or scrolls the page.
                        awaitEachGesture {
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.count { it.pressed } >= 2) {
                                    val next = (zoom * event.calculateZoom()).coerceIn(1f, 6f)
                                    val centre = event.calculateCentroid(useCurrent = false)
                                    val moved = if (centre == Offset.Unspecified) pan
                                        else (pan - centre) * (next / zoom) + centre + event.calculatePan()
                                    zoom = next
                                    pan = Offset(
                                        moved.x.coerceIn(size.width * (1 - next), 0f),
                                        moved.y.coerceIn(size.height * (1 - next), 0f),
                                    )
                                    event.changes.forEach { it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
            ) {
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = zoom
                        scaleY = zoom
                        translationX = pan.x
                        translationY = pan.y
                    }
                ) {
                Image(
                    bitmap = image.asImageBitmap(),
                    contentDescription = "Target photo",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
                Canvas(
                    Modifier.fillMaxSize().pointerInput(enabled, marks, faceIndex, maxArrows) {
                        if (!enabled) return@pointerInput
                        detectTapGestures { point ->
                            val tap = NormalizedTap(point.x / size.width, point.y / size.width)
                            tooFar = taps.size >= 2 && plotOf(tap, taps, faceIndex, edgeRadius) == null
                            if (!tooFar && (taps.size < 2 || arrowTotal < maxArrows)) {
                                marks = marks + (faceIndex to taps + tap)
                            }
                        }
                    }
                ) {
                    fun at(tap: NormalizedTap) = Offset(tap.x * size.width, tap.y * size.width)
                    // Marks keep their size on the screen however close the photo is.
                    val px = 1f / zoom
                    taps.getOrNull(0)?.let { centre ->
                        val c = at(centre)
                        drawCircle(Hyle.AlienCyan, 8f * px, c)
                        drawLine(Hyle.AlienCyan, c - Offset(16f * px, 0f), c + Offset(16f * px, 0f), 2f * px)
                        drawLine(Hyle.AlienCyan, c - Offset(0f, 16f * px), c + Offset(0f, 16f * px), 2f * px)
                        taps.getOrNull(1)?.let { edge ->
                            val e = at(edge)
                            val radius = hypot(e.x - c.x, e.y - c.y)
                            drawCircle(Hyle.AlienCyan.copy(alpha = .8f), radius, c, style = Stroke(3f * px))
                        }
                    }
                    taps.drop(2).forEachIndexed { index, tap ->
                        val p = at(tap)
                        drawCircle(Color.White, 11f * px, p)
                        drawCircle(Color.Black, 11f * px, p, style = Stroke(3f * px))
                        drawCircle(Hyle.Accent, 4f * px, p)
                    }
                }
                }
                Surface(
                    modifier = Modifier.align(Alignment.TopCenter).padding(10.dp),
                    color = Hyle.Surface.copy(alpha = .9f),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        when (taps.size) {
                            0 -> "1 · TAP TARGET CENTRE"
                            1 -> "2 · TAP OUTER RING EDGE"
                            else -> "3 · TAP EACH ARROW ($arrowTotal/$maxArrows)"
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        color = Hyle.OnBackground,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (tooFar) {
                Text(
                    if (faceLayout == FaceLayout.SINGLE) "That's well off the target. Enter a miss under Numbers."
                    else "That's well off face ${faceIndex + 1}. Choose the face you're marking first.",
                    color = Hyle.Warning,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Button(
                onClick = {
                    val plots = marks.toSortedMap().flatMap { (face, faceTaps) ->
                        faceTaps.drop(2).mapNotNull { plotOf(it, faceTaps, face, edgeRadius) }
                    }
                    val proposals = plots.map { plot ->
                        val score = scoreFromPlot(plot, faceLayout)
                        ScoringRepository.EndScanCandidate(
                            points = score.points,
                            isX = score.isX,
                            plot = plot,
                            confidence = null,
                        )
                    }
                    onCandidates(proposals)
                    marks = emptyMap()
                },
                enabled = enabled && arrowTotal > 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (arrowTotal == 1) "Review 1 arrow" else "Review $arrowTotal arrows")
            }
        } else {
            Text(
                "Use a clear, straight-on target photo. Crocodyl calculates rings after you mark the target and arrows.",
                color = Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
