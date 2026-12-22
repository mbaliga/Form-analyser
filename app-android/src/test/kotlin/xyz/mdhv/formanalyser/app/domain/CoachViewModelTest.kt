package xyz.mdhv.formanalyser.app.domain

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import xyz.mdhv.formanalyser.app.ai.AiSettings
import xyz.mdhv.formanalyser.app.awaitUntil
import xyz.mdhv.formanalyser.app.data.AppDatabase
import xyz.mdhv.formanalyser.app.data.AthleteEntity
import xyz.mdhv.formanalyser.coach.CoachIntent
import xyz.mdhv.formanalyser.coach.CoachModel
import xyz.mdhv.formanalyser.coach.CompletionRequest
import xyz.mdhv.formanalyser.coach.CompletionResponse
import xyz.mdhv.formanalyser.coach.CompletionResult
import xyz.mdhv.formanalyser.coach.LlmClient
import xyz.mdhv.formanalyser.coach.LlmError
import xyz.mdhv.formanalyser.coach.LlmErrorKind
import xyz.mdhv.formanalyser.coach.ModelKind

/**
 * Exercises [CoachViewModel] with a REAL [xyz.mdhv.formanalyser.app.data.Repository]
 * (Robolectric-backed Room, same reasoning as [ScoringViewModelTest]) but a hand-written [LlmClient]:
 * the real one needs the MediaPipe runtime and a model file, and Robolectric supplies neither.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CoachViewModelTest {

    private lateinit var app: Application
    private lateinit var settings: AiSettings
    private lateinit var viewModel: CoachViewModel
    private val client = FakeLlmClient()
    private var fileIsUsable = true

    /** A minimal, pure-JVM [LlmClient] test double. */
    private class FakeLlmClient : LlmClient {
        val requests = mutableListOf<CompletionRequest>()
        var failure: LlmError? = null

        override fun supports(model: CoachModel) = true

        override fun complete(request: CompletionRequest): CompletionResult {
            requests += request
            failure?.let { return CompletionResult.Failure(it) }
            return CompletionResult.Success(
                CompletionResponse(text = "Solid follow-through this week.", modelId = request.model.id)
            )
        }
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        // Same isolation rationale as ScoringViewModelTest: AppDatabase.get() is a process-wide
        // singleton, so each test starts from a database no other test method has touched.
        AppDatabase.resetForTests()
        app.deleteDatabase("form-analyser.db")
        settings = AiSettings(app)
        runBlocking {
            settings.clearAll()
            AppDatabase.get(app)
                .athleteDao()
                .upsert(AthleteEntity(id = "athlete-1", displayName = "Test Athlete", bodyMassKg = 70.0))
        }
        viewModel = CoachViewModel(app, client, settings, isInstalled = { it != null && fileIsUsable })
    }

    @After
    fun tearDown() {
        runBlocking { settings.clearAll() }
        AppDatabase.resetForTests()
    }

    private fun install() = runBlocking { settings.setOnDeviceModelPath("/private/on-device-models/gemma.task") }

    private fun askAndWait(): CoachAskState {
        viewModel.ask(CoachIntent.SESSION_DEBRIEF, medicalGrant = false)
        return viewModel.ask.awaitUntil { it is CoachAskState.Ready || it is CoachAskState.Error }
    }

    @Test
    fun load_withNoModelInstalled_stillReadsTheDataAndOffersNoModel() {
        viewModel.load()

        viewModel.loaded.awaitUntil { it }
        assertNull(viewModel.modelFile.value)
    }

    @Test
    fun load_namesTheInstalledFile_andTreatsAnUnusableOneAsAbsent() {
        install()
        viewModel.load()
        assertEquals("gemma.task", viewModel.modelFile.awaitUntil { it != null })

        fileIsUsable = false
        viewModel.load()
        viewModel.modelFile.awaitUntil { it == null }
    }

    @Test
    fun ask_withNoModelInstalled_reportsItWithoutReachingAClient() {
        assertTrue(askAndWait() is CoachAskState.Error)
        assertTrue(client.requests.isEmpty())
    }

    @Test
    fun ask_groundsOverRealFactsAndReturnsTheModelsAnswer() {
        install()

        val ready = askAndWait() as CoachAskState.Ready

        assertEquals("Solid follow-through this week.", ready.text)
        assertEquals("gemma.task", ready.modelFile)
        // Redaction and the prompt are bound to a model that runs on the phone, never a hosted one.
        assertEquals(ModelKind.ON_DEVICE, client.requests.single().model.kind)
    }

    @Test
    fun ask_whenTheModelFails_showsItsErrorRatherThanCrashing() {
        install()
        client.failure = LlmError(LlmErrorKind.PROVIDER_ERROR, "On-device inference failed")

        val error = askAndWait() as CoachAskState.Error

        assertEquals("On-device inference failed", error.message)
    }
}
