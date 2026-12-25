package xyz.mdhv.formanalyser.app.domain

import kotlin.math.abs
import org.json.JSONObject
import xyz.mdhv.crocodyl.engine.baseline.BaselineBuilder
import xyz.mdhv.crocodyl.engine.baseline.BaselineModel
import xyz.mdhv.crocodyl.engine.deviation.DeviationResult
import xyz.mdhv.crocodyl.engine.deviation.DeviationScorer
import xyz.mdhv.crocodyl.engine.fatigue.FatigueTracker
import xyz.mdhv.crocodyl.engine.fatigue.FatigueTrajectory
import xyz.mdhv.crocodyl.engine.model.FeatureVector
import xyz.mdhv.crocodyl.engine.model.Rep
import xyz.mdhv.crocodyl.engine.sport.FeatureScoreRelation
import xyz.mdhv.crocodyl.engine.sport.SignalScoreCorrelation
import xyz.mdhv.formanalyser.archery.ArcheryModule
import xyz.mdhv.formanalyser.archery.FormFeatureExtractor
import xyz.mdhv.formanalyser.archery.pose.PoseSequence

/**
 * Bridges the app to the (free, vision) engine + archery module: segment/extract a captured
 * pose sequence into per-shot form features, build & score against a baseline, and surface
 * fatigue + signal->score correlation. The math lives in the modules; this is glue + JSON.
 */
object ArcheryAnalyzer {

    /** Segment a pose capture into shots and extract each shot's form feature vector. */
    fun analyze(sequence: PoseSequence): List<FeatureVector> =
        ArcheryModule.segmenter.segment(sequence).map { ArcheryModule.extractor.extract(it) }

    /** Features plus per-shot timing spans (for the idle-trimmed session duration, Phase 2 §A4). */
    data class ShotAnalysis(
        val features: List<FeatureVector>,
        val spans: List<xyz.mdhv.formanalyser.wellness.ShotSpan>,
        val recordingSeconds: Double,
    )

    fun analyzeWithSpans(sequence: PoseSequence): ShotAnalysis {
        val shots = ArcheryModule.segmenter.segment(sequence)
        val features = shots.map { ArcheryModule.extractor.extract(it) }
        val spans = shots.map {
            xyz.mdhv.formanalyser.wellness.ShotSpan(
                drawStartS = sequence.secondsAt(it.drawStart),
                releaseS = sequence.secondsAt(it.releaseStart),
            )
        }
        return ShotAnalysis(features, spans, sequence.durationSeconds)
    }

    /** Real time since the first frame. Counting frames drifts whenever the archer is out of view. */
    private fun PoseSequence.secondsAt(index: Int): Double =
        (frames[index.coerceIn(0, frames.size - 1)].tNanos - frames.first().tNanos) / 1e9

    fun buildBaseline(goodShots: List<FeatureVector>): BaselineModel {
        val builder = BaselineBuilder()
        goodShots.forEach { builder.add(it) }
        return builder.build()
    }

    fun score(baseline: BaselineModel, features: FeatureVector): DeviationResult =
        DeviationScorer(baseline, ArcheryModule.deviationWeights).score(features)

    /**
     * How this session's shots differ on average from the baseline, largest first, leaving out
     * differences no bigger than the baseline shots' own spread. Empty without a baseline or with
     * too few shots.
     */
    fun formDeltas(baseline: BaselineModel, shots: List<FeatureVector>): List<FormChange> {
        if (!baseline.isReady() || shots.size < MIN_SHOTS_FOR_CHANGE) return emptyList()
        return baseline.metrics.mapNotNull { (feature, stats) ->
            val values = shots.mapNotNull { it[feature] }
            if (values.size < MIN_SHOTS_FOR_CHANGE) return@mapNotNull null
            val mean = values.average()
            FormChange(feature, mean - stats.mean, stats.z(mean), values.size)
        }
            .filter { abs(it.z) >= 1.0 && !(it.feature.endsWith("Deg") && abs(it.delta) < CAMERA_NOISE_DEG) }
            .sortedByDescending { abs(it.z) }
    }

    /**
     * What set one shot apart from the baseline, or null when nothing did. A single shot always
     * differs a little somewhere, so only something well outside the baseline shots' own spread counts.
     */
    fun standout(baseline: BaselineModel, shot: FeatureVector): String? =
        baseline.metrics.mapNotNull { (feature, stats) ->
            val value = shot[feature] ?: return@mapNotNull null
            feature.takeUnless { it.endsWith("Deg") && abs(value - stats.mean) < CAMERA_NOISE_DEG }?.let { it to abs(stats.z(value)) }
        }.filter { it.second >= STANDS_OUT }.maxByOrNull { it.second }?.first

    /** Baseline spreads. With several angles to each shot, less than this turns up by chance in most of them. */
    private const val STANDS_OUT = 2.0

    data class FormChange(val feature: String, val delta: Double, val z: Double, val shots: Int)

    private const val MIN_SHOTS_FOR_CHANGE = 6

    /** A side camera can't be trusted with less than this. */
    private const val CAMERA_NOISE_DEG = 2.0

    fun featureUnit(feature: String): String = when {
        feature.endsWith("Deg") -> "degrees"
        feature.endsWith("DurationS") -> "seconds"
        else -> "shoulder widths"
    }

    /** Form degradation across the session — fatigue via bow-arm-angle decay (handoff §3.3). */
    fun fatigue(shotsInOrder: List<FeatureVector>): FatigueTrajectory? {
        val series = shotsInOrder.map { it[FormFeatureExtractor.BOW_ARM_ANGLE] ?: Double.NaN }
        return FatigueTracker.analyze(series, higherIsBetter = true)
    }

    fun correlations(reps: List<Rep>): List<FeatureScoreRelation> =
        SignalScoreCorrelation.correlate(reps)

    // ---- feature <-> JSON for storage -------------------------------------------------

    fun featuresToJson(features: FeatureVector): String {
        val obj = JSONObject()
        for ((k, v) in features) obj.put(k, v)
        return obj.toString()
    }

    fun featuresFromJson(json: String): FeatureVector {
        val obj = JSONObject(json)
        val out = LinkedHashMap<String, Double>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            out[k] = obj.getDouble(k)
        }
        return out
    }
}
