package xyz.mdhv.formanalyser.app

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import android.view.KeyEvent
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.core.content.FileProvider
import androidx.room.Room
import androidx.room.withTransaction
import com.google.mediapipe.framework.image.BitmapImageBuilder
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.UUID
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.data.ScoringRepository
import xyz.mdhv.formanalyser.app.data.Repository
import xyz.mdhv.formanalyser.app.data.AppDataReset
import xyz.mdhv.formanalyser.app.data.AppDatabase
import xyz.mdhv.formanalyser.app.data.AppPrefs
import xyz.mdhv.formanalyser.app.data.AthleteEntity
import xyz.mdhv.formanalyser.app.data.CheckinEntity
import xyz.mdhv.formanalyser.app.data.DocumentEntity
import xyz.mdhv.formanalyser.app.data.InjuryEntity
import xyz.mdhv.formanalyser.app.data.PainLogEntity
import xyz.mdhv.formanalyser.app.data.ScoreSessionEntity
import xyz.mdhv.formanalyser.app.data.SessionEntity
import xyz.mdhv.formanalyser.app.data.SportSessionEntity
import xyz.mdhv.formanalyser.app.ai.AiSettings
import xyz.mdhv.formanalyser.app.domain.ExportViewModel
import xyz.mdhv.formanalyser.app.exchange.AndroidKeyProvider
import xyz.mdhv.formanalyser.app.vault.Vault
import xyz.mdhv.formanalyser.exchange.ExportTier

/**
 * Small on-device contract for the release-critical app boundary.
 *
 * Robolectric covers database and migration behavior. This suite intentionally exercises the real
 * Android activity/WebView stack so a CI emulator catches manifest, WebView, asset-origin, or
 * release-packaging regressions that JVM tests cannot observe.
 */
@RunWith(AndroidJUnit4::class)
class ProductionSmokeTest {
    @Test
    fun signedExportOmitsRetractedRowsFromEveryRetractableTable() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val application = context.applicationContext as android.app.Application
        val suffix = UUID.randomUUID().toString()
        val testDatabaseName = "export-privacy-$suffix.db"
        val database = Room.databaseBuilder(context, AppDatabase::class.java, testDatabaseName).build()
        val athleteId = "export-qa-athlete-$suffix"
        val timestamp = System.currentTimeMillis()
        val pairs =
            mapOf(
                "sessions" to ("session-active-$suffix" to "session-deleted-$suffix"),
                "score_session" to ("score-active-$suffix" to "score-deleted-$suffix"),
                "sport_session" to ("sport-active-$suffix" to "sport-deleted-$suffix"),
                "checkin" to ("checkin-active-$suffix" to "checkin-deleted-$suffix"),
                "pain_log" to ("pain-active-$suffix" to "pain-deleted-$suffix"),
                "injury" to ("injury-active-$suffix" to "injury-deleted-$suffix"),
            )
        val shareDirectory = File(context.cacheDir, "share").apply { mkdirs() }
        val destination = File(shareDirectory, "retraction-$suffix.croc")
        val uri: Uri =
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                destination,
            )
        val viewModel = ExportViewModel(application, database)

        try {
            database.sessionDao().insert(
                SessionEntity(pairs.getValue("sessions").first, athleteId, timestamp, 25.0, 18),
            )
            database.sessionDao().insert(
                SessionEntity(
                    pairs.getValue("sessions").second,
                    athleteId,
                    timestamp + 1,
                    25.0,
                    18,
                    deletedAt = timestamp,
                ),
            )
            listOf(false, true).forEach { retracted ->
                val id = if (retracted) pairs.getValue("score_session").second else pairs.getValue("score_session").first
                database.scoringDao().upsertSession(
                    ScoreSessionEntity(
                        id = id,
                        athleteId = athleteId,
                        rigId = null,
                        roundId = "wa-18m",
                        roundName = "Export QA",
                        distanceMeters = 18,
                        targetFaceCm = 40,
                        arrowsPerEnd = 3,
                        endCount = 2,
                        scoringKind = "CUMULATIVE",
                        faceLayout = "SINGLE",
                        startedAt = timestamp,
                        updatedAt = timestamp,
                        deletedAt = if (retracted) timestamp else null,
                    ),
                )
                val sportId = if (retracted) pairs.getValue("sport_session").second else pairs.getValue("sport_session").first
                database.sportSessionDao().insert(
                    SportSessionEntity(
                        id = sportId,
                        athleteId = athleteId,
                        sportId = "recurve",
                        startedAtEpochMs = timestamp,
                        durationSeconds = 600,
                        perceivedEffortRpe = 3,
                        summary = "Synthetic export QA",
                        detailsJson = "{}",
                        featuresJson = "{}",
                        deletedAt = if (retracted) timestamp else null,
                    ),
                )
                val checkinId = if (retracted) pairs.getValue("checkin").second else pairs.getValue("checkin").first
                database.wellnessDao().insertCheckin(
                    CheckinEntity(
                        id = checkinId,
                        athleteId = athleteId,
                        ts = timestamp,
                        kind = "STANDALONE",
                        energy = 3,
                        deletedAt = if (retracted) timestamp else null,
                    ),
                )
                val painId = if (retracted) pairs.getValue("pain_log").second else pairs.getValue("pain_log").first
                database.bodyDao().insertPain(
                    PainLogEntity(
                        id = painId,
                        athleteId = athleteId,
                        ts = timestamp,
                        regionId = "shoulder_r",
                        intensity = 2,
                        tagsJson = "[]",
                        deletedAt = if (retracted) timestamp else null,
                    ),
                )
                val injuryId = if (retracted) pairs.getValue("injury").second else pairs.getValue("injury").first
                database.bodyDao().upsertInjury(
                    InjuryEntity(
                        id = injuryId,
                        athleteId = athleteId,
                        onset = "2026-10-18",
                        regionsJson = "[\"shoulder_r\"]",
                        severity = 1,
                        mechanism = "UNKNOWN",
                        status = "ACTIVE",
                        deletedAt = if (retracted) timestamp else null,
                    ),
                )
            }

            viewModel.setTier(ExportTier.FULL)
            ExportViewModel.HealthGroup.entries.forEach { viewModel.setGrant(it, true) }
            viewModel.export(uri)
            val outcome = withTimeout(30_000) { viewModel.outcome.first { it != null }!! }
            assertTrue("Synthetic signed export failed: ${outcome.message}", outcome.ok)

            val payloads = mutableMapOf<String, JSONArray>()
            ZipInputStream(destination.inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.name.startsWith("tables/") && entry.name.endsWith(".json")) {
                        payloads[entry.name.removePrefix("tables/").removeSuffix(".json")] =
                            JSONArray(zip.readBytes().toString(Charsets.UTF_8))
                    }
                    zip.closeEntry()
                }
            }
            pairs.forEach { (table, ids) ->
                val rows = payloads[if (table == "sessions") "session" else table]
                assertNotNull("Signed archive omitted $table", rows)
                val exportedIds = (0 until rows!!.length()).map { rows.getJSONObject(it).getString("id") }
                assertTrue("Active $table row was not exported", ids.first in exportedIds)
                assertFalse("Retracted $table row was exported", ids.second in exportedIds)
            }
            val manifest = ZipInputStream(destination.inputStream()).use { zip ->
                assertEquals("manifest.json", zip.nextEntry?.name)
                JSONObject(zip.readBytes().toString(Charsets.UTF_8))
            }
            assertEquals("SHA256withECDSA/CrocodylEnvelopeV2", manifest.getString("signatureAlgorithm"))
            val publicKey =
                KeyFactory.getInstance("EC").generatePublic(
                    X509EncodedKeySpec(Base64.decode(manifest.getString("publicKeyBase64"), Base64.DEFAULT)),
                )
            val includedTables =
                manifest.getJSONArray("includedTables").let { tables ->
                    (0 until tables.length()).map(tables::getString)
                }
            val envelope =
                AndroidKeyProvider.envelopePayload(
                    manifest.getString("contentChecksum"),
                    includedTables,
                    manifest.getString("tierName"),
                )
            val signature = Signature.getInstance(AndroidKeyProvider.SIGNATURE_ALGORITHM)
            signature.initVerify(publicKey)
            signature.update(envelope.toByteArray(Charsets.UTF_8))
            assertTrue(
                "Signed .croc consent envelope did not verify",
                signature.verify(Base64.decode(manifest.getString("signatureBase64"), Base64.DEFAULT)),
            )
        } finally {
            destination.delete()
            database.close()
            context.deleteDatabase(testDatabaseName)
        }
    }

    @Test
    fun aDocumentTravelsWithAnExportAndOpensOnTheOtherSide() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val application = context.applicationContext as android.app.Application
        val suffix = UUID.randomUUID().toString()
        val names = listOf("document-from-$suffix.db", "document-to-$suffix.db")
        val (from, to) = names.map { Room.databaseBuilder(context, AppDatabase::class.java, it).build() }
        val vault = Vault(context)
        val id = "document-$suffix"
        val content = ByteArray(200_000) { (it * 31).toByte() }
        val destination = File(File(context.cacheDir, "share").apply { mkdirs() }, "document-$suffix.croc")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", destination)
        try {
            val stored = vault.encrypt(content.inputStream(), id)
            from.bodyDao().insertDocument(
                DocumentEntity(id, "athlete-$suffix", 1L, "Scan", "image/jpeg", stored.encPath, stored.sha256, stored.sizeBytes),
            )
            val sender = ExportViewModel(application, from)
            sender.setTier(ExportTier.FULL)
            sender.setGrant(ExportViewModel.HealthGroup.DOCUMENTS, true)
            sender.export(uri)
            val sent = withTimeout(30_000) { sender.outcome.first { it != null }!! }
            assertTrue(sent.message, sent.ok)

            // The other phone has neither the row nor the file.
            assertTrue(vault.delete(stored.encPath))
            val receiver = ExportViewModel(application, to)
            receiver.inspectImport(uri)
            withTimeout(30_000) { while (receiver.importPreview.value == null && receiver.importOutcome.value == null) delay(50) }
            assertNotNull(receiver.importOutcome.value?.message, receiver.importPreview.value)
            receiver.importInspected()
            val taken = withTimeout(30_000) { receiver.importOutcome.first { it != null }!! }
            assertTrue(taken.message, taken.ok)

            val row = to.bodyDao().documentById(id)!!
            val opened = vault.decryptToView(row.encPath, id, "jpg")
            assertTrue("The document came back changed", content.contentEquals(opened.readBytes()))
        } finally {
            destination.delete()
            vault.discardOrphan(id)
            vault.wipeViewCache()
            listOf(from, to).forEach { it.close() }
            names.forEach(context::deleteDatabase)
        }
    }

    @Test
    fun coachWorksWithNoModelAndOffersToSetOneUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = AppPrefs(context)
        val wasOnboarded = prefs.onboarded.first()
        AiSettings(context).setOnDeviceModelPath(null)
        prefs.setOnboarded(true)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                assertTextEventually(instrumentation, "Find your rhythm.")
                scrollScreenUntilText(instrumentation, "What your own numbers say", forward = true)
                clickTextEventually(instrumentation, "Coach")
                assertTextEventually(instrumentation, "WHAT YOUR DATA SAYS")
                scrollScreenUntilText(instrumentation, "Set up a model", forward = true)
                clickTextEventually(instrumentation, "Set up a model")
                assertTextEventually(instrumentation, "OpenAI")
            }
        } finally {
            prefs.setOnboarded(wasOnboarded)
        }
    }

    @Test
    fun aKeySurvivesTheEncryptedVaultRoundTrip() {
        val vault = xyz.mdhv.formanalyser.app.ai.KeyVault(ApplicationProvider.getApplicationContext())
        val provider = xyz.mdhv.formanalyser.coach.Provider.DEEPSEEK
        vault.setKey(provider, "smoke-key")
        try {
            assertEquals("smoke-key", vault.getKey(provider))
        } finally {
            vault.clearKey(provider)
        }
        assertFalse(vault.hasKey(provider))
    }

    @Test
    fun fullLocalDataWipeRemovesDatabaseFilesAndResetsPreferencesOnDevice() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = AppPrefs(context)
        val aiSettings = AiSettings(context)
        val database = AppDatabase.get(context)
        withContext(kotlinx.coroutines.Dispatchers.IO) {
            database.athleteDao().upsert(AthleteEntity("wipe-smoke-athlete", "Wipe smoke", 70.0))
        }
        prefs.setOnboarded(true)
        prefs.setThemeMode("DARK")
        aiSettings.setSelectedModelId("wipe-smoke-model")
        aiSettings.setMedicalGrantDefault(true)
        aiSettings.setKeepPrivate(false)
        aiSettings.setOnDeviceModelPath("/private/wipe-smoke.task")
        val cachedPrivateExport = File(context.cacheDir, ".wipe-smoke.partial").apply {
            writeText("private")
        }
        val vaultMarker = File(context.filesDir, "vault/wipe-smoke").apply {
            parentFile?.mkdirs()
            writeText("private")
        }

        AppDataReset.wipe(context)

        assertFalse("Wipe left the Room database file", context.getDatabasePath("form-analyser.db").exists())
        assertFalse("Wipe left private export cache data", cachedPrivateExport.exists())
        assertFalse("Wipe left encrypted vault data", vaultMarker.exists())
        assertFalse("Wipe did not reset onboarding", prefs.onboarded.first())
        assertEquals("SYSTEM", prefs.themeMode.first())
        assertEquals(AiSettings.DEFAULT_MODEL_ID, aiSettings.selectedModelId.first())
        assertFalse(aiSettings.medicalGrantDefault.first())
        assertTrue(aiSettings.keepPrivate.first())
        assertNull(aiSettings.onDeviceModelPath.first())
        val freshDatabase = withContext(kotlinx.coroutines.Dispatchers.IO) { AppDatabase.get(context) }
        assertEquals(
            "Wipe left the seeded athlete in the replacement database",
            null,
            withContext(kotlinx.coroutines.Dispatchers.IO) {
                freshDatabase.athleteDao().firstOrNull()
            },
        )
    }

    @Test
    fun settingsWipeRequiresTypedConfirmationAndReturnsToOnboarding() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = AppPrefs(context)
        val aiSettings = AiSettings(context)
        val wasOnboarded = prefs.onboarded.first()
        val previousTheme = prefs.themeMode.first()
        withContext(kotlinx.coroutines.Dispatchers.IO) {
            AppDatabase.get(context).athleteDao()
                .upsert(AthleteEntity("wipe-ui-athlete", "Wipe UI", 70.0))
        }
        prefs.setOnboarded(true)
        prefs.setThemeMode("DARK")
        aiSettings.setMedicalGrantDefault(true)
        val cachedPrivateExport = File(context.cacheDir, ".wipe-ui.partial").apply {
            writeText("private")
        }
        val vaultMarker = File(context.filesDir, "vault/wipe-ui").apply {
            parentFile?.mkdirs()
            writeText("private")
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()

        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                assertTextEventually(instrumentation, "Find your rhythm.")
                clickBottomTabEventually(instrumentation, "Settings")
                assertTextEventually(instrumentation, "Settings")
                scrollScreenUntilText(instrumentation, "Data", forward = true)
                clickTextEventually(instrumentation, "Data")
                assertTextEventually(instrumentation, "Everything runs on this device — nothing is stored anywhere else, so a wipe has no undo.")
                scrollScreenUntilText(instrumentation, "Wipe everything", forward = true)
                clickTextEventually(instrumentation, "Wipe everything")
                assertTextEventually(instrumentation, "Type WIPE to confirm")
                scrollScreenUntilText(instrumentation, "Erase all data", forward = true)
                assertTextEventually(instrumentation, "Erase all data")
                clickTextEventually(instrumentation, "Erase all data")
                assertTextEventually(instrumentation, "Type WIPE to confirm")

                setEditableTextEventually(instrumentation, "WIPE")
                assertTextEventually(instrumentation, "WIPE")
                scrollScreenUntilText(instrumentation, "Erase all data", forward = true)
                clickTextEventually(instrumentation, "Erase all data")

                assertTextEventually(instrumentation, "What do you train?", timeoutMs = 20_000)
                val replacementDatabase = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    AppDatabase.get(context).athleteDao().firstOrNull()
                }
                assertNull("Settings wipe retained the seeded athlete", replacementDatabase)
                assertFalse("Settings wipe left private vault content", vaultMarker.exists())
                assertFalse("Settings wipe left cached export data", cachedPrivateExport.exists())
                assertFalse("Settings wipe did not reset onboarding", prefs.onboarded.first())
                assertEquals("SYSTEM", prefs.themeMode.first())
                assertFalse(aiSettings.medicalGrantDefault.first())

                // Without closing the app: every screen has to work on the new stores.
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    AppDatabase.get(context).athleteDao().upsert(AthleteEntity("wipe-ui-again", "Again", 70.0))
                }
                prefs.setOnboarded(true)
                assertTextEventually(instrumentation, "Find your rhythm.")
                clickBottomTabEventually(instrumentation, "Settings")
                assertTextEventually(instrumentation, "Settings")
                scrollScreenUntilText(instrumentation, "Data", forward = true)
            }
        } finally {
            prefs.setOnboarded(wasOnboarded)
            prefs.setThemeMode(previousTheme)
        }
    }

    @Test
    fun mainActivityLaunchesWithoutProcessFailure() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertTrue(activity.isFinishing.not())
            }
        }
    }

    @Test
    fun mainActivityRemovesOrphanedSafExportStagingOnStartup() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val orphan = File(context.cacheDir, ".croc-export-interrupted.partial")
        val unrelated = File(context.cacheDir, "unrelated.partial")
        orphan.writeText("incomplete private archive")
        unrelated.writeText("unrelated cache file")
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                assertFalse("Orphaned SAF export staging survived startup", orphan.exists())
                assertTrue("Startup cleanup touched an unrelated cache file", unrelated.exists())
            }
        } finally {
            orphan.delete()
            unrelated.delete()
        }
    }

    @Test
    fun removedSportPhotographsAreNotPackaged() {
        // The four Unsplash photographs were removed for licence reasons; the heroes render their
        // gradient fallback surfaces instead. A packaged copy would mean the licence problem is back.
        val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
        listOf(
            "atelier/cinematic/muay-thai-training.jpg",
            "atelier/cinematic/bouldering-session.jpg",
            "atelier/cinematic/recurve-training.jpg",
            "atelier/cinematic/fencing-training.jpg",
            "atelier/cinematic/sports-manifest.json",
        ).forEach { path ->
            val packaged = runCatching { assets.open(path).use { true } }.getOrDefault(false)
            assertFalse("$path must not be packaged in the app", packaged)
        }
    }

    @Test
    fun firstRunOnboardingPresentsTheCinematicRangeEntry() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = xyz.mdhv.formanalyser.app.data.AppPrefs(context)
        val wasOnboarded = runBlocking { prefs.onboarded.first() }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        try {
            runBlocking { prefs.setOnboarded(false) }
            ActivityScenario.launch(MainActivity::class.java).use {
                assertTextEventually(instrumentation, "CROCODYL  /  YOUR TRAINING SPACE")
                assertTextEventually(instrumentation, "What do you train?")
                listOf("Archery", "Fencing", "Muay Thai", "Climbing").forEach {
                    assertTextEventually(instrumentation, it)
                }
            }
        } finally {
            runBlocking { prefs.setOnboarded(wasOnboarded) }
        }
    }

    @Test
    fun bocalStyleDockNavigationSelectsCalendar() {
        val prefs = xyz.mdhv.formanalyser.app.data.AppPrefs(
            ApplicationProvider.getApplicationContext(),
        )
        val wasOnboarded = runBlocking { prefs.onboarded.first() }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        try {
            runBlocking { prefs.setOnboarded(true) }
            ActivityScenario.launch(MainActivity::class.java).use {
                assertAnyTextEventually(
                    instrumentation,
                    listOf("Opening your training space", "Find your rhythm.", "Saved data needs recovery"),
                    timeoutMs = 30_000,
                )
                assertTextEventually(instrumentation, "Find your rhythm.", timeoutMs = 30_000)
                assertTextEventually(instrumentation, "Home")
                assertTextEventually(instrumentation, "Train")
                assertTextEventually(instrumentation, "Score")
                assertTextEventually(instrumentation, "Crocodyl navigation")
                assertTextEventually(instrumentation, "Quick add")
                assertTextEventually(instrumentation, "Settings")
                assertTextEventually(instrumentation, "Progress")
                assertTextEventually(instrumentation, "Body")
                assertTextEventually(instrumentation, "Calendar")
                if (InstrumentationRegistry.getArguments().getString("captureDockVisual") == "true") {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, "crocodyl-bocal-floating-dock-home.png")
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Crocodyl QA")
                    }
                    val resolver = instrumentation.targetContext.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: error("Could not create the Bocal dock visual-QA media record")
                    val screenshot = instrumentation.uiAutomation.takeScreenshot()
                        ?: error("Could not capture the Bocal dock visual-QA screenshot")
                    try {
                        resolver.openOutputStream(uri)?.use { output ->
                            assertTrue(
                                "Could not write the Bocal dock visual-QA screenshot",
                                screenshot.compress(Bitmap.CompressFormat.PNG, 100, output),
                            )
                        } ?: error("Could not open the Bocal dock visual-QA media stream")
                    } finally {
                        screenshot.recycle()
                    }
                }
                swipePrimaryNavigationRail(instrumentation, "Home", "Calendar")
                assertTextEventually(instrumentation, "← prev")
                clickBottomTabEventually(instrumentation, "Calendar")
                assertTextEventually(instrumentation, "← prev")
                clickBottomTabEventually(instrumentation, "Home")
                assertTextEventually(instrumentation, "Find your rhythm.")
                clickBottomTabEventually(instrumentation, "Quick add")
                assertTextEventually(instrumentation, "Film your form")
                instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                assertTextEventually(instrumentation, "Find your rhythm.")
                clickBottomTabEventually(instrumentation, "Settings")
                assertTextEventually(instrumentation, "Settings")
            }
        } finally {
            runBlocking { prefs.setOnboarded(wasOnboarded) }
        }
    }

    @Test
    fun onboardedAthleteCanVisitEveryPrimaryTab() {
        val appContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = xyz.mdhv.formanalyser.app.data.AppPrefs(appContext)
        val wasOnboarded = runBlocking { prefs.onboarded.first() }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        try {
            runBlocking { prefs.setOnboarded(true) }
            ActivityScenario.launch(MainActivity::class.java).use {
                assertTextEventually(instrumentation, "CROCODYL  /  ARCHERY")
                assertTextAbsent(instrumentation, "Crocodyl")
                assertTextEventually(instrumentation, "Find your rhythm.")
                assertTextEventually(instrumentation, "ACTIVE RIG")
                assertTextEventually(instrumentation, "Train")
                assertTextEventually(instrumentation, "Score")
                assertTextEventually(instrumentation, "Settings")
                scrollScreenUntilText(instrumentation, "Arrow, down to each part.", forward = true)
                assertTextEventually(instrumentation, "Arrow, down to each part.")
                clickBottomTabEventually(instrumentation, "Train")
                assertTextEventually(instrumentation, "New session")
                assertTextEventually(instrumentation, "Choose a round or enter distance to begin.")

                clickBottomTabEventually(instrumentation, "Progress")
                assertTextEventually(instrumentation, "Training, in context")
                assertTextEventually(
                    instrumentation,
                    "Understand what changes performance. No projections, no causal shortcuts.",
                )
                scrollScreenUntilText(instrumentation, "Finish a scored round to see it here.", forward = true)

                clickBottomTabEventually(instrumentation, "Body")
                assertTextEventually(instrumentation, "Context")
                clickTextEventually(instrumentation, "Today")
                clickTextEventually(instrumentation, "Choose region from list")
                assertTextEventually(instrumentation, "Choose body region")
                clickTextEventually(instrumentation, "Back of neck")
                assertTextEventually(instrumentation, "Intensity")
                clickTextEventually(instrumentation, "Cancel")
                assertTextEventually(instrumentation, "Choose region from list")

                clickBottomTabEventually(instrumentation, "Calendar")
                assertTextEventually(instrumentation, "← prev")

                clickBottomTabEventually(instrumentation, "Home")
                // Home keeps its place, and the label sits above the heading, so scroll to the label.
                scrollScreenUntilText(instrumentation, "CROCODYL  /  ARCHERY", forward = false)
                assertTextEventually(instrumentation, "Find your rhythm.")

                scrollScreenUntilText(instrumentation, "Score", forward = false)
                clickTextEventually(instrumentation, "Score")
                assertTextEventually(instrumentation, "Every arrow,\naccounted for.")
                assertTextEventually(instrumentation, "Quick score")
                clickTextEventually(instrumentation, "Choose round")
                assertTextEventually(instrumentation, "WA Recurve 70 m · 72 arrows")
                clickTextEventually(instrumentation, "Cancel")
                assertTextEventually(instrumentation, "Quick score")
            }
        } finally {
            runBlocking { prefs.setOnboarded(wasOnboarded) }
        }
    }

    @Test
    fun aPlannedCompetitionAndADrinkAreKeptAndShown() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = xyz.mdhv.formanalyser.app.data.AppPrefs(context)
        val wasOnboarded = runBlocking { prefs.onboarded.first() }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val repository = Repository(context)
        try {
            runBlocking { prefs.setOnboarded(true) }
            ActivityScenario.launch(MainActivity::class.java).use {
                assertTextEventually(instrumentation, "CROCODYL  /  ARCHERY")
                clickBottomTabEventually(instrumentation, "Calendar")
                clickTextEventually(instrumentation, "+ Plan")
                clickTextEventually(instrumentation, "Competition")
                setEditableTextEventually(instrumentation, "Smoke Open")
                scrollScreenUntilText(instrumentation, "Save", forward = true)
                clickTextEventually(instrumentation, "Save")
                scrollScreenUntilText(instrumentation, "Smoke Open", forward = true)

                scrollScreenUntilText(instrumentation, "+ Log", forward = false)
                clickTextEventually(instrumentation, "+ Log")
                clickTextEventually(instrumentation, "Water")
                clickTextEventually(instrumentation, "+ 330 ml")
                assertTextEventually(instrumentation, "330 ml")

                scrollScreenUntilText(instrumentation, "Back to types", forward = true)
                clickTextEventually(instrumentation, "Back to types")
                assertTextEventually(instrumentation, "Wellness check-in")
                waitForScreenToSettle(instrumentation)
                clickTextEventually(instrumentation, "Back to previous screen")
                assertTextEventually(instrumentation, "← prev")
                clickBottomTabEventually(instrumentation, "Home")
                scrollScreenUntilText(instrumentation, "Smoke Open", forward = true)
            }
            runBlocking {
                val athlete = repository.currentAthlete()!!.id
                assertEquals("Smoke Open", repository.log.planned(athlete).single().title)
                assertEquals(330, repository.log.waterSince(athlete, 0L).single().ml)
            }
        } finally {
            runBlocking {
                repository.currentAthlete()?.id?.let { athlete ->
                    repository.log.planned(athlete).forEach { repository.log.deletePlanned(it.id) }
                    repository.log.waterSince(athlete, 0L).forEach { repository.log.deleteWater(it.id) }
                }
                prefs.setOnboarded(wasOnboarded)
            }
        }
    }

    @Test
    fun unsavedInjuryChangesRequireConfirmationForSystemAndToolbarBack() {
        val appContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = xyz.mdhv.formanalyser.app.data.AppPrefs(appContext)
        val wasOnboarded = runBlocking { prefs.onboarded.first() }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        try {
            runBlocking { prefs.setOnboarded(true) }
            ActivityScenario.launch(MainActivity::class.java).use {
                assertTextEventually(instrumentation, "CROCODYL  /  ARCHERY")
                clickBottomTabEventually(instrumentation, "Body")
                assertTextEventually(instrumentation, "Body & recovery")
                clickTextEventually(instrumentation, "Injuries")
                scrollScreenUntilText(instrumentation, "Log injury", forward = true)
                clickTextEventually(instrumentation, "Log injury")
                scrollScreenUntilText(instrumentation, "Notes", forward = true)
                setEditableTextEventually(instrumentation, "unsaved QA note")
                assertTextEventually(instrumentation, "unsaved QA note")

                clickTextEventually(instrumentation, "Back to previous screen")
                assertTextEventually(instrumentation, "Discard changes?")
                assertTextEventually(instrumentation, "What you have filled in here has not been saved.")
                clickTextEventually(instrumentation, "Keep editing")
                assertTextEventually(instrumentation, "unsaved QA note")

                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTextEventually(instrumentation, "Discard changes?")
                clickTextEventually(instrumentation, "Discard")
                assertTextEventually(instrumentation, "Body & recovery")
            }
        } finally {
            runBlocking { prefs.setOnboarded(wasOnboarded) }
        }
    }

    @Test
    fun unsavedPhysioPlanChangesRequireConfirmationForSystemAndToolbarBack() {
        val appContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = xyz.mdhv.formanalyser.app.data.AppPrefs(appContext)
        val wasOnboarded = runBlocking { prefs.onboarded.first() }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        try {
            runBlocking { prefs.setOnboarded(true) }
            ActivityScenario.launch(MainActivity::class.java).use {
                assertTextEventually(instrumentation, "CROCODYL  /  ARCHERY")
                clickBottomTabEventually(instrumentation, "Body")
                assertTextEventually(instrumentation, "Body & recovery")
                clickTextEventually(instrumentation, "Physio")
                scrollScreenUntilText(instrumentation, "New physio plan", forward = true)
                clickTextEventually(instrumentation, "New physio plan")
                assertTextEventually(instrumentation, "New physio plan")
                setEditableTextEventually(instrumentation, "Unsent rehab plan")
                assertTextEventually(instrumentation, "Unsent rehab plan")

                clickTextEventually(instrumentation, "Back to previous screen")
                assertTextEventually(instrumentation, "Discard changes?")
                clickTextEventually(instrumentation, "Keep editing")
                assertTextEventually(instrumentation, "Unsent rehab plan")

                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTextEventually(instrumentation, "Discard changes?")
                clickTextEventually(instrumentation, "Discard")
                assertTextEventually(instrumentation, "Body & recovery")
            }
        } finally {
            runBlocking { prefs.setOnboarded(wasOnboarded) }
        }
    }

    @Test
    fun unsavedPhysioScheduleSurvivesActivityRecreation() {
        val appContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = xyz.mdhv.formanalyser.app.data.AppPrefs(appContext)
        val wasOnboarded = runBlocking { prefs.onboarded.first() }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        try {
            runBlocking { prefs.setOnboarded(true) }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                assertTextEventually(instrumentation, "CROCODYL  /  ARCHERY")
                clickBottomTabEventually(instrumentation, "Body")
                clickTextEventually(instrumentation, "Physio")
                scrollScreenUntilText(instrumentation, "New physio plan", forward = true)
                clickTextEventually(instrumentation, "New physio plan")
                scrollScreenUntilText(instrumentation, "MO", forward = true)
                clickTextEventually(instrumentation, "MO")

                scenario.recreate()

                scrollScreenUntilText(instrumentation, "MO", forward = true)
                clickTextEventually(instrumentation, "Back to previous screen")
                assertTextEventually(instrumentation, "Discard changes?")
                clickTextEventually(instrumentation, "Discard")
                assertTextEventually(instrumentation, "Body & recovery")
            }
        } finally {
            runBlocking { prefs.setOnboarded(wasOnboarded) }
        }
    }

    @Test
    fun unsavedPhysioExerciseSurvivesActivityRecreation() {
        val appContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = xyz.mdhv.formanalyser.app.data.AppPrefs(appContext)
        val wasOnboarded = runBlocking { prefs.onboarded.first() }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        try {
            runBlocking { prefs.setOnboarded(true) }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                assertTextEventually(instrumentation, "CROCODYL  /  ARCHERY")
                clickBottomTabEventually(instrumentation, "Body")
                clickTextEventually(instrumentation, "Physio")
                scrollScreenUntilText(instrumentation, "New physio plan", forward = true)
                clickTextEventually(instrumentation, "New physio plan")
                scrollScreenUntilText(instrumentation, "Exercise 1", forward = true)
                setEditableTextEventually(instrumentation, "Unsent exercise")
                assertTextEventually(instrumentation, "Unsent exercise")

                scenario.recreate()

                scrollScreenUntilText(instrumentation, "Exercise 1", forward = true)
                assertTextEventually(instrumentation, "Unsent exercise")
                clickTextEventually(instrumentation, "Back to previous screen")
                assertTextEventually(instrumentation, "Discard changes?")
                clickTextEventually(instrumentation, "Discard")
                assertTextEventually(instrumentation, "Body & recovery")
            }
        } finally {
            runBlocking { prefs.setOnboarded(wasOnboarded) }
        }
    }

    @Test
    fun unsavedInjuryRegionSurvivesActivityRecreation() {
        val appContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = xyz.mdhv.formanalyser.app.data.AppPrefs(appContext)
        val wasOnboarded = runBlocking { prefs.onboarded.first() }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        try {
            runBlocking { prefs.setOnboarded(true) }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                assertTextEventually(instrumentation, "CROCODYL  /  ARCHERY")
                clickBottomTabEventually(instrumentation, "Body")
                clickTextEventually(instrumentation, "Injuries")
                scrollScreenUntilText(instrumentation, "Log injury", forward = true)
                clickTextEventually(instrumentation, "Log injury")
                scrollScreenUntilText(instrumentation, "Choose regions from list", forward = false)
                clickTextEventually(instrumentation, "Choose regions from list")
                clickTextEventually(instrumentation, "Back of neck")
                clickTextEventually(instrumentation, "Done")
                assertTextAbsent(instrumentation, "Choose body regions")

                scenario.recreate()

                clickTextEventually(instrumentation, "Back to previous screen")
                assertTextEventually(instrumentation, "Discard changes?")
                clickTextEventually(instrumentation, "Discard")
                assertTextEventually(instrumentation, "Body & recovery")
            }
        } finally {
            runBlocking { prefs.setOnboarded(wasOnboarded) }
        }
    }

    @Test
    fun unsavedPhysioRegionSurvivesActivityRecreation() {
        val appContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = xyz.mdhv.formanalyser.app.data.AppPrefs(appContext)
        val wasOnboarded = runBlocking { prefs.onboarded.first() }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        try {
            runBlocking { prefs.setOnboarded(true) }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                assertTextEventually(instrumentation, "CROCODYL  /  ARCHERY")
                clickBottomTabEventually(instrumentation, "Body")
                clickTextEventually(instrumentation, "Physio")
                scrollScreenUntilText(instrumentation, "New physio plan", forward = true)
                clickTextEventually(instrumentation, "New physio plan")
                scrollScreenUntilText(instrumentation, "Choose regions from list", forward = true)
                clickTextEventually(instrumentation, "Choose regions from list")
                clickTextEventually(instrumentation, "Back of neck")
                clickTextEventually(instrumentation, "Done")

                scenario.recreate()

                clickTextEventually(instrumentation, "Back to previous screen")
                assertTextEventually(instrumentation, "Discard changes?")
                clickTextEventually(instrumentation, "Discard")
                assertTextEventually(instrumentation, "Body & recovery")
            }
        } finally {
            runBlocking { prefs.setOnboarded(wasOnboarded) }
        }
    }

    @Test
    fun startingTrainingPersistsTheSelectedRoundAndSkippedPrecheckin() {
        val appContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = xyz.mdhv.formanalyser.app.data.AppPrefs(appContext)
        val scoringRepository = ScoringRepository(appContext)
        val repository = Repository(appContext)
        val database = xyz.mdhv.formanalyser.app.data.AppDatabase.get(appContext)
        val wasOnboarded = runBlocking { prefs.onboarded.first() }
        val hasCameraHardware =
            appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        val cameraPermissionWasGranted =
            appContext.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var athleteId: String? = null
        var preexistingSessionIds = emptySet<String>()
        var preexistingTrainingDefaults: xyz.mdhv.formanalyser.app.data.SessionDefaultEntity? = null
        var startedAt = 0L
        try {
            runBlocking { prefs.setOnboarded(true) }
            ActivityScenario.launch(MainActivity::class.java).use {
                assertTextEventually(instrumentation, "CROCODYL  /  ARCHERY")
                waitForAthlete(scoringRepository)
                val athlete = runBlocking { repository.currentAthlete() }
                assertNotNull("The main shell did not initialize a training profile", athlete)
                athleteId = athlete!!.id
                preexistingTrainingDefaults =
                    runBlocking { database.athleteFeatureDao().defaults(athlete.id) }
                preexistingSessionIds =
                    runBlocking { repository.allSessions(athlete.id) }.map { it.id }.toSet()
                startedAt = System.currentTimeMillis()

                clickBottomTabEventually(instrumentation, "Train")
                clickTextEventually(instrumentation, "WA Recurve 70 m · 72 arrows")
                clickTextEventually(instrumentation, "Start recording")
                assertTextEventually(instrumentation, "Quick check-in")
                clickTextEventually(instrumentation, "Skip")
                if (hasCameraHardware && !cameraPermissionWasGranted) {
                    dismissCameraPermissionPromptIfShown(instrumentation)
                    assertAnyTextEventually(
                        instrumentation,
                        listOf(
                            "Camera permission is required to analyse form.",
                            "Camera access is blocked. Allow it in app settings to analyse form.",
                        ),
                    )
                } else if (hasCameraHardware) {
                    assertTextEventually(
                        instrumentation,
                        "No archer detected — frame the full body, side-on.",
                    )
                    assertTextAbsent(instrumentation, "Camera permission is required to analyse form.")
                    assertTextAbsent(
                        instrumentation,
                        "Camera access is blocked. Allow it in app settings to analyse form.",
                    )
                } else {
                    assertTextEventually(
                        instrumentation,
                        "This device has no camera, so form capture is unavailable here. Scoring, training logs and everything else still work.",
                    )
                }
                assertTextEventually(instrumentation, "Film side-on")
            }

            val deadline = SystemClock.uptimeMillis() + 8_000
            var created = runBlocking {
                repository.allSessions(requireNotNull(athleteId))
                    .firstOrNull { it.id !in preexistingSessionIds && it.startedAtEpochMs >= startedAt }
            }
            while (created == null && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(50)
                created = runBlocking {
                    repository.allSessions(requireNotNull(athleteId))
                        .firstOrNull { it.id !in preexistingSessionIds && it.startedAtEpochMs >= startedAt }
                }
            }
            assertNotNull("Starting the training flow did not persist its session", created)
            assertEquals(70, created!!.distanceMeters)
            val precheckinId = created.preCheckinId
            assertNotNull("Skipped pre-session check-in must remain linked to the session", precheckinId)
            val precheckin = runBlocking { repository.wellness.checkinById(precheckinId!!) }
            assertNotNull("Skipped pre-session check-in row was not persisted", precheckin)
            assertEquals("PRE", precheckin!!.kind)
            assertTrue("The check-in skip must be recorded", precheckin.skipped)
        } finally {
            try {
                athleteId?.let { id ->
                    val createdSessions = runBlocking {
                        repository.allSessions(id).filter {
                            it.id !in preexistingSessionIds && it.startedAtEpochMs >= startedAt
                        }
                    }
                    runBlocking {
                        database.withTransaction {
                            createdSessions.forEach { session ->
                                database.openHelper.writableDatabase.execSQL(
                                    "DELETE FROM session_context WHERE sessionId = ?",
                                    arrayOf(session.id),
                                )
                                session.preCheckinId?.let { checkinId ->
                                    database.openHelper.writableDatabase.execSQL(
                                        "DELETE FROM soreness WHERE checkinId = ?",
                                        arrayOf(checkinId),
                                    )
                                    database.openHelper.writableDatabase.execSQL(
                                        "DELETE FROM checkin WHERE id = ?",
                                        arrayOf(checkinId),
                                    )
                                }
                                database.openHelper.writableDatabase.execSQL(
                                    "DELETE FROM sessions WHERE id = ?",
                                    arrayOf(session.id),
                                )
                            }
                            if (preexistingTrainingDefaults == null) {
                                database.openHelper.writableDatabase.execSQL(
                                    "DELETE FROM session_default WHERE athleteId = ?",
                                    arrayOf(id),
                                )
                            } else {
                                database.athleteFeatureDao().upsertDefaults(preexistingTrainingDefaults)
                            }
                        }
                    }
                }
                runBlocking { prefs.setOnboarded(wasOnboarded) }
            } finally {
                if (hasCameraHardware) {
                    assertEquals(
                        "The training flow must not change camera permission state",
                        cameraPermissionWasGranted,
                        appContext.checkSelfPermission(Manifest.permission.CAMERA) ==
                            PackageManager.PERMISSION_GRANTED,
                    )
                }
            }
        }
    }

    /** Runs on its own (`filming=true`), because it has to allow the camera for good. */
    @Test
    fun aFilmedEndSavesAVideoThatPlaysAlsoWhenInterrupted() {
        assumeTrue(
            "Runs on its own, because it has to allow the camera",
            InstrumentationRegistry.getArguments().getString("filming") == "true",
        )
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        android.os.ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand("pm grant ${context.packageName} ${Manifest.permission.CAMERA}")
        ).use { it.readBytes() }
        val prefs = AppPrefs(context)
        runBlocking {
            prefs.setOnboarded(true)
            prefs.setKeepRawVideo(true)
        }
        val repository = Repository(context)
        fun videos() = runBlocking {
            repository.currentAthlete()?.let { repository.allSessions(it.id) }.orEmpty()
                .flatMap { repository.captureMedia(it.id) }
        }
        fun awaitVideos(count: Int) {
            val deadline = SystemClock.uptimeMillis() + 30_000
            while (videos().size < count && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(200)
            if (videos().size != count) throw failedStep(instrumentation, "Expected $count saved videos, found ${videos().size}")
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun <T : View> find(match: (View) -> T?): T? {
                var found: T? = null
                scenario.onActivity { activity ->
                    fun walk(view: View) {
                        if (found == null) found = match(view)
                        if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
                    }
                    walk(activity.window.decorView)
                }
                return found
            }
            assertTextEventually(instrumentation, "CROCODYL  /  ARCHERY")
            clickBottomTabEventually(instrumentation, "Train")
            clickTextEventually(instrumentation, "WA Recurve 70 m · 72 arrows")
            clickTextEventually(instrumentation, "Start recording")
            assertTextEventually(instrumentation, "Quick check-in")
            clickTextEventually(instrumentation, "Skip")
            assertTextEventually(instrumentation, "Film side-on")
            SystemClock.sleep(5_000) // the camera opens
            // The pose library is built for 64-bit ARM only. CI also runs this with the app installed as
            // ARM, and there the bundled model has to start.
            val canRead = System.getProperty("os.arch").orEmpty().let { it == "aarch64" || it.startsWith("arm64") }
            if (InstrumentationRegistry.getArguments().getString("arm") == "true") {
                assertTrue("The app was meant to run as ARM, but runs as ${System.getProperty("os.arch")}", canRead)
            }
            scrollScreenUntilText(
                instrumentation,
                if (canRead) "No archer detected — frame the full body, side-on."
                else "This phone can't read your form. It can still keep the video.",
                forward = true,
            )
            scrollScreenUntilText(instrumentation, "Start recording", forward = true)
            clickTextEventually(instrumentation, "Start recording")
            assertTextEventually(instrumentation, "Stop & analyze end")
            assertNotNull("The screen must stay on while filming", find { it.takeIf { v -> v.keepScreenOn } })
            SystemClock.sleep(6_000)
            clickTextEventually(instrumentation, "Stop & analyze end")
            awaitVideos(1)
            assertTrue("The clip is empty", File(videos().single().path).length() > 0)
            assertTrue("The clip is ${videos().single().durationMs} ms", videos().single().durationMs > 2_000)

            scrollScreenUntilText(instrumentation, "Start recording", forward = true)
            clickTextEventually(instrumentation, "Start recording")
            assertTextEventually(instrumentation, "Stop & analyze end")
            SystemClock.sleep(6_000)
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            awaitVideos(2)
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            scrollScreenUntilText(
                instrumentation,
                "Recording stopped because the camera left the screen. " +
                    if (canRead) "No body was seen, so nothing was measured."
                    else "This phone can't read your form, so only the video was kept.",
                forward = true,
            )

            scrollScreenUntilText(instrumentation, "Review session →", forward = true)
            clickTextEventually(instrumentation, "Review session →")
            assertTextEventually(instrumentation, "Replay")
            val player = find { it as? android.widget.VideoView }
            assertNotNull("The review has no player", player)
            instrumentation.runOnMainSync { player!!.performClick() }
            val deadline = SystemClock.uptimeMillis() + 15_000
            var position = 0
            while (position <= 0 && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(200)
                instrumentation.runOnMainSync { position = player!!.currentPosition }
            }
            if (position <= 0) throw failedStep(instrumentation, "The saved clip did not play")
        }
        // The session has to stay within reach, however much is done after it.
        ActivityScenario.launch(MainActivity::class.java).use {
            assertTextEventually(instrumentation, "CROCODYL  /  ARCHERY")
            scrollScreenUntilText(instrumentation, "All practice  >", forward = true)
            clickTextEventually(instrumentation, "All practice  >")
            assertTextEventually(instrumentation, "Practice")
            clickTextEventually(instrumentation, "Session · 70 m")
            assertTextEventually(instrumentation, "Session review")
        }
        // The two videos play beside each other.
        ActivityScenario.launch(MainActivity::class.java).use {
            assertTextEventually(instrumentation, "CROCODYL  /  ARCHERY")
            clickBottomTabEventually(instrumentation, "Progress")
            scrollScreenUntilText(instrumentation, "Then and now", forward = true)
            clickTextEventually(instrumentation, "Then and now")
            assertTextEventually(instrumentation, "Earlier")
            assertTextEventually(instrumentation, "Later")
            assertTextEventually(instrumentation, "0.0 s")
            scrollScreenUntilText(instrumentation, "Play both", forward = true)
            clickTextEventually(instrumentation, "Play both")
            assertTextEventually(instrumentation, "Pause")
            // Played to the end, both stand past their start.
            assertTextEventually(instrumentation, "Play both", timeoutMs = 40_000)
            scrollScreenUntilText(instrumentation, "Earlier", forward = false)
            assertTextAbsent(instrumentation, "0.0 s")
        }
    }

    @Test
    fun quickScorePersistsEnteredArrowAcrossActivityRecreationAndCleansUpItsEmptyCard() {
        val appContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = xyz.mdhv.formanalyser.app.data.AppPrefs(appContext)
        val repository = ScoringRepository(appContext)
        val wasOnboarded = runBlocking { prefs.onboarded.first() }
        val startedAt = System.currentTimeMillis()
        var createdSessionId: String? = null
        var expectedSummary = ""
        var quickScoreRequested = false
        try {
            runBlocking { prefs.setOnboarded(true) }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val instrumentation = InstrumentationRegistry.getInstrumentation()
                assertTextEventually(instrumentation, "CROCODYL  /  ARCHERY")
                waitForAthlete(repository)
                // Avoid resuming or changing an athlete's pre-existing card on shared/local test devices.
                assumeTrue("Quick Score smoke requires no pre-existing active scorecard", runBlocking { repository.resumeActive() == null })

                clickTextEventually(instrumentation, "Score")
                assertTextEventually(instrumentation, "Every arrow,\naccounted for.")
                clickTextEventually(instrumentation, "Quick score")
                quickScoreRequested = true
                val created = waitForActiveScorecard(repository)
                createdSessionId = created.session.id
                val emptyCardSummary = "${created.card.total} · ${created.card.xCount} X · " +
                    "${created.card.arrowCount}/${created.card.round.maxArrows}"
                expectedSummary = emptyCardSummary
                assertTextEventually(instrumentation, emptyCardSummary)
                // Exercise the actual numeric keypad and undo controls, not only the Room boundary.
                clickTextEventually(instrumentation, "10")
                val scoredSummary = "10 · 0 X · 1/${created.card.round.maxArrows}"
                assertTextEventually(instrumentation, scoredSummary)

                // Recreate the real activity while the entered arrow is still committed. A fresh
                // ViewModel must reload the scored card from Room rather than only restoring an empty card.
                scenario.recreate()
                assertTextEventually(instrumentation, scoredSummary)

                // System Back must leave the active scoring destination without discarding the
                // committed arrow; reopening Score resumes the same card.
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                // Compose exposes the destination heading in the active Home accessibility tree
                // before its hit-test bounds settle during system-Back navigation on API-36.
                assertTextExposedEventually(instrumentation, "Find your rhythm.")
                clickTextEventually(instrumentation, "Score")
                assertTextEventually(instrumentation, scoredSummary)

                clickTextEventually(instrumentation, "Undo")
                assertTextEventually(instrumentation, emptyCardSummary)
            }

            // A new Activity gets a new ViewModel; the screen must resume the persisted card.
            ActivityScenario.launch(MainActivity::class.java).use {
                val instrumentation = InstrumentationRegistry.getInstrumentation()
                assertTextEventually(instrumentation, "CROCODYL  /  ARCHERY")
                clickTextEventually(instrumentation, "Score")
                assertTextEventually(instrumentation, expectedSummary)
            }
        } finally {
            try {
                // If an assertion failed immediately after Quick Score, still remove only the new,
                // untouched card created by this test. The start-time guard prevents touching older data.
                val cleanupId = createdSessionId ?: if (quickScoreRequested) runBlocking {
                    repository.resumeActive()
                        ?.takeIf { it.session.startedAt >= startedAt && it.card.arrowCount == 0 }
                        ?.session?.id
                } else null
                cleanupId?.let { id -> runBlocking { repository.deleteScorecard(id) } }
            } finally {
                runBlocking { prefs.setOnboarded(wasOnboarded) }
            }
        }
    }

    /** A whole pool bout through the real screen: started, scored, survived a restart, and saved. */
    @Test
    fun fencingBoutIsScoredKeptThroughARestartAndSaved() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = AppPrefs(context)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val dao = AppDatabase.get(context).sportSessionDao()
        runBlocking {
            prefs.setLiveSession(Sport.FENCING, null)
            val athletes = AppDatabase.get(context).athleteDao()
            if (athletes.firstOrNull() == null) athletes.upsert(AthleteEntity("bout-smoke", "Bout smoke", 70.0))
        }
        val athleteId = runBlocking { AppDatabase.get(context).athleteDao().firstOrNull()!!.id }
        val before = runBlocking { dao.allForAthlete(athleteId) }.map { it.id }.toSet()
        try {
            ActivityScenario.launch(FencingActivity::class.java).use { scenario ->
                clickTextEventually(instrumentation, "Bouts")
                clickTextEventually(instrumentation, "Start session")
                // The filming screen opens and closes again whether or not the camera is allowed yet.
                clickTextEventually(instrumentation, "Film footwork")
                assertTextEventually(instrumentation, "Film  /  Footwork")
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                scrollForwardUntilText(instrumentation, "Start bout")
                clickTextEventually(instrumentation, "Start bout")
                clickTextEventually(instrumentation, "Allez")
                clickTextEventually(instrumentation, "You +1")
                assertTextEventually(instrumentation, "How it was scored")

                scenario.recreate()
                assertTextEventually(instrumentation, "How it was scored")
                // The shortest part worth keeping is five seconds.
                SystemClock.sleep(5_500)
                clickTextEventually(instrumentation, "Finish")
                scrollForwardUntilText(instrumentation, "Save session")
                clickTextEventually(instrumentation, "Save session")
                assertTextEventually(instrumentation, "Saved on this phone.")
            }
            val saved = runBlocking { dao.allForAthlete(athleteId) }.single { it.id !in before }
            val bout = JSONObject(saved.detailsJson).getJSONArray("bouts").getJSONObject(0)
            assertEquals(1, bout.getInt("myScore"))
            assertTrue("One touch into a bout to 5, nobody has won", bout.isNull("winner"))
            assertNull("Effort must stay empty when it was not given", saved.perceivedEffortRpe)
        } finally {
            runBlocking {
                prefs.setLiveSession(Sport.FENCING, null)
                dao.allForAthlete(athleteId).filter { it.id !in before }.forEach { dao.retract(it.id, 1L) }
            }
        }
    }

    @Test
    fun everySportScreenLaunches() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        listOf(MuayThaiActivity::class.java, BoulderingActivity::class.java, ArcheryPracticeActivity::class.java).forEach {
            ActivityScenario.launch(it).use { assertTextEventually(instrumentation, "Start session") }
        }
        ActivityScenario.launch(CommunityDirectoryActivity::class.java).use { directory ->
            directory.onActivity { activity -> assertTrue(activity.isFinishing.not()) }
        }
    }

    @Test
    fun closingMediaPipeImageReleasesItsOwnedBitmap() {
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        val image = BitmapImageBuilder(bitmap).build()

        assertFalse("The test bitmap should be live before MPImage close", bitmap.isRecycled)
        image.close()
        assertTrue("MPImage close should recycle the BitmapImageContainer's bitmap", bitmap.isRecycled)
    }

    @Test
    fun equipmentAtelierUsesBundledOfflineStudioContract() {
        ActivityScenario.launch(EquipmentAtelierActivity::class.java).use { scenario ->
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            var webView: WebView? = null
            var url: String? = null
            var javascriptEnabled = false
            var fileAccessEnabled = true
            var contentAccessEnabled = true
            var networkLoadsBlocked = false

            for (attempt in 0 until 100) {
                scenario.onActivity { activity ->
                    webView = findWebView(activity.window.decorView)
                    url = webView?.url
                    webView?.let { view ->
                        javascriptEnabled = view.settings.javaScriptEnabled
                        fileAccessEnabled = view.settings.allowFileAccess
                        contentAccessEnabled = view.settings.allowContentAccess
                        networkLoadsBlocked = view.settings.blockNetworkLoads
                    }
                }
                if (url?.startsWith("https://crocodyl.local/atelier/") == true) break
                instrumentation.waitForIdleSync()
                SystemClock.sleep(50)
            }

            val loaded = webView
            assertNotNull("The Atelier activity did not create a WebView", loaded)
            assertTrue("The Atelier must load only its local HTTPS origin: $url", url?.startsWith("https://crocodyl.local/atelier/") == true)
            assertTrue("JavaScript is required by the local renderer", javascriptEnabled)
            assertFalse("The local renderer must not read file URLs", fileAccessEnabled)
            assertFalse("The local renderer must not read content providers", contentAccessEnabled)
            assertTrue("The local renderer must block network loads", networkLoadsBlocked)
        }
    }

    private fun findWebView(root: View): WebView? {
        if (root is WebView) return root
        if (root !is ViewGroup) return null
        for (index in 0 until root.childCount) {
            findWebView(root.getChildAt(index))?.let { return it }
        }
        return null
    }

    private fun rootInActiveWindowOrNull(instrumentation: android.app.Instrumentation): AccessibilityNodeInfo? =
        runCatching {
            // While the camera runs, a changed button text can go unannounced, and the framework then
            // keeps answering with the old one. Once a second, read the screen afresh.
            val now = SystemClock.uptimeMillis()
            if (now - lastFreshReadAt > 1_000) {
                lastFreshReadAt = now
                val automation = instrumentation.uiAutomation
                // Before Android 14 there is no call for it, but setting the service up again does it.
                if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
                else automation.serviceInfo = automation.serviceInfo
            }
            instrumentation.uiAutomation.rootInActiveWindow
        }.getOrNull()

    private var lastFreshReadAt = 0L

    /** A failed step, with a small picture of the screen at that moment left in the device log. */
    private fun failedStep(instrumentation: android.app.Instrumentation, message: String): AssertionError {
        runCatching {
            val full = instrumentation.uiAutomation.takeScreenshot()
            val small = Bitmap.createScaledBitmap(full, 240, full.height * 240 / full.width, true)
            val bytes = java.io.ByteArrayOutputStream()
            small.copy(Bitmap.Config.ARGB_8888, false).compress(Bitmap.CompressFormat.JPEG, 35, bytes)
            val id = message.take(60).replace('\n', ' ')
            Log.e("CrocodylShot", "BEGIN $id")
            Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
                .chunked(3_000).forEach { Log.e("CrocodylShot", it) }
            Log.e("CrocodylShot", "END")
        }.onFailure { Log.e("CrocodylShot", "No picture: $it") }
        return AssertionError(message)
    }

    private fun accessibilityRoots(instrumentation: android.app.Instrumentation): List<AccessibilityNodeInfo> {
        val automation = instrumentation.uiAutomation
        return runCatching {
            val info = automation.serviceInfo
            val retrieveWindows =
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            if (info.flags and retrieveWindows == 0) {
                info.flags = info.flags or retrieveWindows
                automation.serviceInfo = info
            }
            automation.windows.mapNotNull { it.root }
        }.getOrElse { listOfNotNull(rootInActiveWindowOrNull(instrumentation)) }
    }

    private fun assertTextEventually(
        instrumentation: android.app.Instrumentation,
        expected: String,
        timeoutMs: Long = 15_000,
    ) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var consecutiveVisibleSamples = 0
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync()
            val root = rootInActiveWindowOrNull(instrumentation)
            if (root?.findVisibleTextNode(expected) != null) {
                consecutiveVisibleSamples++
                if (consecutiveVisibleSamples >= 2) return
                SystemClock.sleep(75)
                continue
            }
            consecutiveVisibleSamples = 0
            SystemClock.sleep(50)
        }
        val visibleText = rootInActiveWindowOrNull(instrumentation)?.let(::collectVisibleText).orEmpty()
        throw failedStep(instrumentation, "Timed out waiting for visible UI text: $expected. Visible: $visibleText")
    }

    private fun assertTextExposedEventually(
        instrumentation: android.app.Instrumentation,
        expected: String,
        timeoutMs: Long = 8_000,
    ) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync()
            if (rootInActiveWindowOrNull(instrumentation)?.findTextNode(expected) != null) return
            SystemClock.sleep(50)
        }
        val visibleText = rootInActiveWindowOrNull(instrumentation)?.let(::collectVisibleText).orEmpty()
        throw failedStep(instrumentation, "Timed out waiting for foreground accessibility text: $expected. Visible: $visibleText")
    }

    private fun assertTextAbsent(
        instrumentation: android.app.Instrumentation,
        unexpected: String,
    ) {
        instrumentation.waitForIdleSync()
        val root = rootInActiveWindowOrNull(instrumentation)
        assertFalse("Unexpected Home chrome is visible: $unexpected", root?.let { containsText(it, unexpected) } == true)
    }

    private fun assertAnyTextEventually(
        instrumentation: android.app.Instrumentation,
        expected: List<String>,
        timeoutMs: Long = 8_000,
    ) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync()
            val root = rootInActiveWindowOrNull(instrumentation)
            if (root != null && expected.any { containsText(root, it) }) return
            SystemClock.sleep(50)
        }
        val visibleText = rootInActiveWindowOrNull(instrumentation)?.let(::collectVisibleText).orEmpty()
        throw failedStep(instrumentation, "Timed out waiting for any of $expected. Visible: $visibleText")
    }

    private fun clickBottomTabEventually(
        instrumentation: android.app.Instrumentation,
        label: String,
    ) {
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync()
            val root = rootInActiveWindowOrNull(instrumentation)
            val target = root?.findClickableText(label)
            if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            val named = root?.findVisibleTextNode(label)
            if (named != null) {
                val bounds = Rect().also(named::getBoundsInScreen)
                // A sheet can still be sliding in, and a tap would land where the button was.
                SystemClock.sleep(150)
                val settled = Rect()
                rootInActiveWindowOrNull(instrumentation)?.findVisibleTextNode(label)?.getBoundsInScreen(settled)
                if (settled != bounds) continue
                tap(instrumentation, bounds.centerX().toFloat(), bounds.centerY().toFloat())
                return
            }
            SystemClock.sleep(50)
        }
        val visibleText = rootInActiveWindowOrNull(instrumentation)?.let(::collectVisibleText).orEmpty()
        throw failedStep(instrumentation, "Could not click bottom navigation tab: $label. Visible: $visibleText")
    }

    private fun swipePrimaryNavigationRail(
        instrumentation: android.app.Instrumentation,
        from: String,
        to: String,
    ) {
        val root = rootInActiveWindowOrNull(instrumentation)
            ?: throw failedStep(instrumentation, "Primary navigation is not accessible")
        val dock = root.findVisibleTextNode("Crocodyl navigation")
            ?: throw failedStep(instrumentation, "Could not locate the Bocal arc navigation stage")
        val bounds = Rect().also(dock::getBoundsInScreen)
        val seatX = mapOf("Home" to 46.8f, "Train" to 123.6f, "Progress" to 200f, "Body" to 276.4f, "Calendar" to 353.2f)
        val startX = bounds.left + bounds.width() * seatX.getValue(from) / 400f
        val endX = bounds.left + bounds.width() * seatX.getValue(to) / 400f
        val railY = bounds.top + bounds.width() * 107.4f / 400f
        val downTime = SystemClock.uptimeMillis()
        val automation = instrumentation.uiAutomation
        fun inject(action: Int, fraction: Float) {
            val event = MotionEvent.obtain(
                downTime,
                SystemClock.uptimeMillis(),
                action,
                startX + (endX - startX) * fraction,
                railY,
                0,
            ).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            try {
                assertTrue("Could not inject primary navigation scrub", automation.injectInputEvent(event, true))
            } finally {
                event.recycle()
            }
        }
        inject(MotionEvent.ACTION_DOWN, 0f)
        repeat(12) { step ->
            inject(MotionEvent.ACTION_MOVE, (step + 1) / 12f)
            SystemClock.sleep(40)
        }
        inject(MotionEvent.ACTION_UP, 1f)
    }

    private fun scrollScreenUntilText(
        instrumentation: android.app.Instrumentation,
        expected: String,
        forward: Boolean,
    ) {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val width = context.resources.displayMetrics.widthPixels.toFloat()
        val height = context.resources.displayMetrics.heightPixels.toFloat()
        val x = width * .5f
        val automation = instrumentation.uiAutomation
        // Slow emulators (the 16 KB page-size image boots in ~2 min) and large font scales need a
        // longer budget; the assertion itself depends on the text appearing, not on swipe counts.
        val deadline = SystemClock.uptimeMillis() + 60_000
        var consecutiveVisibleSamples = 0
        // First pass: Compose accessibility scrolling (reliable in the minified build). It moves a
        // whole viewport per step, which at font scale 1.3 on the 16 KB lane stepped over a card
        // that is shorter than the step without it ever being composed. When an edge is reached
        // without finding the text, sweep back with small touch swipes (a fraction of the screen,
        // far shorter than any card) so every item is seen at least once.
        var direction = forward
        var swipeMode = false // diagnostic: true once any touch swipe was needed
        var stagnantSamples = 0
        var edgeFlips = 0
        var lastSignature: List<String>? = null
        val seenTexts = LinkedHashSet<String>()
        var lastSeenNodes = emptyList<String>()
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync()
            val root = rootInActiveWindowOrNull(instrumentation)
            root?.let { describeNodesContaining(it, expected.take(5)) }?.takeIf { it.isNotEmpty() }?.let { lastSeenNodes = it }
            val visibleNow = root?.let(::collectVisibleText).orEmpty()
            visibleNow.forEach { if (seenTexts.size < 80) seenTexts.add(it.take(40)) }
            if (root?.findVisibleTextNode(expected) != null) {
                consecutiveVisibleSamples++
                if (consecutiveVisibleSamples >= 2) return
                SystemClock.sleep(75)
                continue
            }
            consecutiveVisibleSamples = 0
            // The target is in the accessibility tree but not (fully) on screen, e.g. the list is
            // still animating past it at a large font scale: ask the framework to bring it into
            // view instead of scrolling a further viewport, which would carry it out of the
            // lazy composition again.
            val composed = root?.findTextNode(expected)
            if (composed != null &&
                composed.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
            ) {
                SystemClock.sleep(300)
                continue
            }
            // Reverse only when the screen has stopped changing under scrolling in this direction
            // (an edge was reached) - never because one scroll action was merely unavailable.
            if (visibleNow == lastSignature) stagnantSamples++ else stagnantSamples = 0
            lastSignature = visibleNow
            if (stagnantSamples >= 3 && edgeFlips < 6) {
                direction = !direction
                edgeFlips++
                stagnantSamples = 0
            }
            // Compose accessibility scrolling is reliable in the minified build; fall back to
            // small touch swipes when the screen exposes no scroll action in this direction.
            if (root?.scrollOnce(direction) == true) {
                waitForScreenToSettle(instrumentation)
                continue
            }
            swipeMode = true
            // Small, deliberate swipes avoid skipping a specific card at larger accessibility sizes.
            val startY = height * if (direction) .66f else .52f
            val endY = height * if (direction) .52f else .66f
            val downTime = SystemClock.uptimeMillis()
            fun inject(action: Int, y: Float) {
                val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0).apply {
                    source = InputDevice.SOURCE_TOUCHSCREEN
                }
                try {
                    assertTrue("Could not inject screen scroll", automation.injectInputEvent(event, true))
                } finally {
                    event.recycle()
                }
            }
            inject(MotionEvent.ACTION_DOWN, startY)
            repeat(8) { step ->
                inject(MotionEvent.ACTION_MOVE, startY + (endY - startY) * (step + 1) / 8f)
                SystemClock.sleep(35)
            }
            inject(MotionEvent.ACTION_UP, endY)
            SystemClock.sleep(250)
        }
        val visible = rootInActiveWindowOrNull(instrumentation)?.let(::collectVisibleText).orEmpty().distinct()
        val fontScale = context.resources.configuration.fontScale
        val near = rootInActiveWindowOrNull(instrumentation)?.let { describeNodesContaining(it, expected.take(5)) }.orEmpty()
        throw failedStep(
            instrumentation,
            "Could not scroll to visible UI text: $expected. fontScale=$fontScale " +
                "screen=${context.resources.displayMetrics.widthPixels}x${context.resources.displayMetrics.heightPixels} " +
                "swipeMode=$swipeMode edgeFlips=$edgeFlips nodesContaining('${expected.take(5)}')=$near " +
                "lastSeenWhileScrolling=$lastSeenNodes everSeen=$seenTexts. Visible: $visible",
        )
    }

    /**
     * Wait until the visible text stops changing (list scroll animations finished) so the next
     * sample is of a resting screen; bounded, never throws.
     */
    private fun waitForScreenToSettle(instrumentation: android.app.Instrumentation) {
        val deadline = SystemClock.uptimeMillis() + 2_000
        var previous: List<String>? = null
        while (SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(150)
            instrumentation.waitForIdleSync()
            val current = rootInActiveWindowOrNull(instrumentation)?.let(::collectVisibleText).orEmpty()
            if (current == previous) return
            previous = current
        }
    }

    /** Failure diagnostics: every node whose text/description contains [needle], visible or not. */
    private fun describeNodesContaining(node: AccessibilityNodeInfo, needle: String): List<String> {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val label = listOfNotNull(node.text?.toString(), node.contentDescription?.toString()).joinToString(" | ")
        val own =
            if (label.contains(needle, ignoreCase = true)) {
                listOf("[$label] bounds=$bounds visibleToUser=${node.isVisibleToUser} clickable=${node.isClickable}")
            } else {
                emptyList()
            }
        return own + (0 until node.childCount).flatMap { index ->
            node.getChild(index)?.let { describeNodesContaining(it, needle) }.orEmpty()
        }
    }

    private fun clickTextEventually(
        instrumentation: android.app.Instrumentation,
        label: String,
    ) {
        // Slow emulators (the 16 KB image) can finish composing a screen, or reset its list to the
        // top, after the previous step returned. Wait longer, and once the label has been absent
        // for a while sweep the nearest scrollable so a node that is merely off-screen is reached.
        val started = SystemClock.uptimeMillis()
        val deadline = started + 15_000
        var lastSweep = started
        var sweepForward = true
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync()
            val root = rootInActiveWindowOrNull(instrumentation)
            val target = root?.findClickableText(label)
            if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            val named = root?.findVisibleTextNode(label)
            if (named != null) {
                val bounds = Rect().also(named::getBoundsInScreen)
                // A sheet can still be sliding in, and a tap would land where the button was.
                SystemClock.sleep(150)
                val settled = Rect()
                rootInActiveWindowOrNull(instrumentation)?.findVisibleTextNode(label)?.getBoundsInScreen(settled)
                if (settled != bounds) continue
                tap(instrumentation, bounds.centerX().toFloat(), bounds.centerY().toFloat())
                return
            }
            val now = SystemClock.uptimeMillis()
            if (now - started > 2_500 && now - lastSweep > 600) {
                lastSweep = now
                if (root?.scrollOnce(sweepForward) != true) sweepForward = !sweepForward
            }
            SystemClock.sleep(50)
        }
        val visible = rootInActiveWindowOrNull(instrumentation)?.let(::collectVisibleText).orEmpty().distinct()
        throw failedStep(instrumentation, "Could not click visible UI text: $label. Visible: $visible")
    }

    private fun setEditableTextEventually(
        instrumentation: android.app.Instrumentation,
        value: String,
    ) {
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync()
            val editable = rootInActiveWindowOrNull(instrumentation)?.findEditableNode()
            if (editable != null) {
                val arguments = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
                }
                if (editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) return
            }
            SystemClock.sleep(50)
        }
        throw failedStep(instrumentation, "Could not enter text into the visible confirmation field")
    }

    private fun dismissCameraPermissionPromptIfShown(
        instrumentation: android.app.Instrumentation,
    ) {
        // The API-36 permission controller can take several seconds to create its window on a
        // software-rendered 16 KB emulator. Inspect all accessibility windows and allow that
        // controller time to settle instead of treating an empty active-window tree as dismissal.
        val deadline = SystemClock.uptimeMillis() + 20_000
        var denyAttempts = 0
        val startedAt = SystemClock.uptimeMillis()
        var lastDenyAttemptAt = 0L
        var backSent = false
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync()
            val roots = accessibilityRoots(instrumentation)
            val activeRoot = rootInActiveWindowOrNull(instrumentation)
            // The app shows its own denied screen for a moment before the system asks, so that screen
            // only counts once the prompt has been answered or has had time to come.
            val settled = denyAttempts > 0 || SystemClock.uptimeMillis() - startedAt > 4_000
            if (
                settled && roots.none { containsText(it, "Allow Crocodyl to take pictures and record video?") } &&
                activeRoot != null && (
                    containsText(activeRoot, "Grant camera") ||
                        containsText(activeRoot, "Camera access is blocked. Allow it in app settings to analyse form.") ||
                        containsText(activeRoot, "Camera permission is required to analyse form.") ||
                        containsText(
                            activeRoot,
                            "This device has no camera, so form capture is unavailable here. " +
                                "Scoring, training logs and everything else still work.",
                        )
                    )
            ) return

            val systemPromptVisible = roots.any {
                containsText(it, "Allow Crocodyl to take pictures and record video?")
            }
            val now = SystemClock.uptimeMillis()
            val deny = listOf("Don't allow", "Don’t allow", "DENY", "Deny")
                .firstNotNullOfOrNull { label -> roots.firstNotNullOfOrNull { it.findTextNode(label) } }
            if (
                systemPromptVisible && deny != null && denyAttempts < 2 &&
                (denyAttempts == 0 || now - lastDenyAttemptAt >= 2_000)
            ) {
                // The permission controller's text nodes are not always marked clickable. A touch
                // at the label's bounds activates the actual button; allow time for the window to
                // transition before trying again (some Android versions require a second denial).
                val bounds = Rect().also(deny::getBoundsInScreen)
                tap(instrumentation, bounds.centerX().toFloat(), bounds.centerY().toFloat())
                denyAttempts++
                lastDenyAttemptAt = now
                SystemClock.sleep(500)
                continue
            }
            if (
                systemPromptVisible && !backSent && denyAttempts >= 2 &&
                now - lastDenyAttemptAt >= 2_000
            ) {
                // If the dialog remains after two explicit denials, Back cancels it. Acceptance
                // still requires the app's own denial UI below.
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                backSent = true
                SystemClock.sleep(250)
                continue
            }
            SystemClock.sleep(50)
        }
        val visible = listOfNotNull(rootInActiveWindowOrNull(instrumentation))
            .plus(accessibilityRoots(instrumentation))
            .flatMap(::collectVisibleText)
            .distinct()
        throw failedStep(instrumentation, "Camera prompt or safe denial/no-camera UI was not visible: $visible")
    }

    private fun scrollForwardUntilText(
        instrumentation: android.app.Instrumentation,
        expected: String,
    ) {
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync()
            val root = rootInActiveWindowOrNull(instrumentation)
            if (root?.findVisibleTextNode(expected) != null) return
            if (root != null) root.scrollOnce(forward = true)
            SystemClock.sleep(100)
        }
        throw failedStep(instrumentation, "Could not scroll to visible UI text: $expected")
    }

    private fun AccessibilityNodeInfo.scrollForwardOnce(): Boolean {
        if (isScrollable && performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true
        for (index in 0 until childCount) {
            if (getChild(index)?.scrollForwardOnce() == true) return true
        }
        return false
    }

    private fun AccessibilityNodeInfo.scrollBackwardOnce(): Boolean {
        if (isScrollable && performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) return true
        for (index in 0 until childCount) {
            if (getChild(index)?.scrollBackwardOnce() == true) return true
        }
        return false
    }

    private fun AccessibilityNodeInfo.scrollOnce(forward: Boolean): Boolean =
        if (forward) scrollForwardOnce() else scrollBackwardOnce()

    private fun waitForAthlete(repository: ScoringRepository) {
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (runBlocking { repository.currentAthlete() } != null) return
            SystemClock.sleep(50)
        }
        throw AssertionError("The main shell did not initialize an athlete profile")
    }

    private fun waitForActiveScorecard(repository: ScoringRepository): ScoringRepository.Snapshot {
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < deadline) {
            runBlocking { repository.resumeActive() }?.let { return it }
            SystemClock.sleep(50)
        }
        throw AssertionError("Quick Score did not create an active scorecard")
    }

    private fun containsText(node: AccessibilityNodeInfo, expected: String): Boolean {
        if (node.text?.toString() == expected || node.contentDescription?.toString() == expected) return true
        return (0 until node.childCount).any { index -> node.getChild(index)?.let { containsText(it, expected) } == true }
    }

    private fun collectVisibleText(node: AccessibilityNodeInfo): List<String> {
        val own = listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
        return own + (0 until node.childCount).flatMap { index ->
            node.getChild(index)?.let(::collectVisibleText).orEmpty()
        }
    }

    private fun AccessibilityNodeInfo.findClickableText(expected: String): AccessibilityNodeInfo? {
        if (
            isVisiblyOnScreen() && isClickable &&
                (text?.toString() == expected || contentDescription?.toString() == expected)
        ) return this
        for (index in 0 until childCount) {
            getChild(index)?.findClickableText(expected)?.let { return it }
        }
        return null
    }

    private fun AccessibilityNodeInfo.findVisibleTextNode(expected: String): AccessibilityNodeInfo? {
        if (isVisiblyOnScreen() && (text?.toString() == expected || contentDescription?.toString() == expected)) return this
        for (index in 0 until childCount) {
            getChild(index)?.findVisibleTextNode(expected)?.let { return it }
        }
        return null
    }

    private fun AccessibilityNodeInfo.isVisiblyOnScreen(): Boolean {
        if (!isVisibleToUser) return false
        val metrics = ApplicationProvider.getApplicationContext<android.content.Context>()
            .resources.displayMetrics
        val bounds = Rect()
        getBoundsInScreen(bounds)
        return bounds.intersect(0, 0, metrics.widthPixels, metrics.heightPixels)
    }

    private fun AccessibilityNodeInfo.findTextNode(expected: String): AccessibilityNodeInfo? {
        if (text?.toString() == expected || contentDescription?.toString() == expected) return this
        for (index in 0 until childCount) {
            getChild(index)?.findTextNode(expected)?.let { return it }
        }
        return null
    }

    private fun AccessibilityNodeInfo.findEditableNode(): AccessibilityNodeInfo? {
        if (isEditable && isVisiblyOnScreen()) return this
        for (index in 0 until childCount) {
            getChild(index)?.findEditableNode()?.let { return it }
        }
        return null
    }

    private fun tap(instrumentation: android.app.Instrumentation, x: Float, y: Float) {
        val downTime = SystemClock.uptimeMillis()
        fun inject(action: Int) {
            // Android 8 drops a touch that doesn't say it came from a touchscreen.
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
                .apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            try {
                assertTrue("Could not inject a tap", instrumentation.uiAutomation.injectInputEvent(event, true))
            } finally {
                event.recycle()
            }
        }
        inject(MotionEvent.ACTION_DOWN)
        SystemClock.sleep(80)
        inject(MotionEvent.ACTION_UP)
    }

    private fun AccessibilityNodeInfo.findContentDescriptionPrefix(expected: String): AccessibilityNodeInfo? {
        if (contentDescription?.toString()?.startsWith(expected) == true) return this
        for (index in 0 until childCount) {
            getChild(index)?.findContentDescriptionPrefix(expected)?.let { return it }
        }
        return null
    }
}
