package xyz.mdhv.formanalyser.app.domain

import kotlinx.serialization.json.intOrNull
import android.app.Application
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Base64
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteStatement
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import xyz.mdhv.formanalyser.app.BuildConfig
import xyz.mdhv.formanalyser.app.data.AppDatabase
import xyz.mdhv.formanalyser.app.exchange.AndroidKeyProvider
import xyz.mdhv.formanalyser.app.exchange.ExchangeTrustStore
import xyz.mdhv.formanalyser.app.vault.Vault
import xyz.mdhv.formanalyser.exchange.ConsentDecision
import xyz.mdhv.formanalyser.exchange.ConsentFilter
import xyz.mdhv.formanalyser.exchange.CrocEnvelope
import xyz.mdhv.formanalyser.exchange.CrocbakManifest
import xyz.mdhv.formanalyser.exchange.ExportTier
import xyz.mdhv.formanalyser.exchange.ExchangeTrust
import xyz.mdhv.formanalyser.exchange.ExchangeTrustState
import xyz.mdhv.formanalyser.exchange.ImportColumnGuard
import xyz.mdhv.formanalyser.exchange.PubkeyIdentity
import xyz.mdhv.formanalyser.wellness.PrivacyClass
import xyz.mdhv.formanalyser.wellness.PrivacyRegistry
import xyz.mdhv.formanalyser.wellness.RetractionRegistry

/**
 * Phase 5 export ceremony (over `core-exchange`). Drives the tier/grant selection, computes the
 * live [ConsentDecision] preview, and — on confirm — assembles a signed `.croc` zip to a
 * caller-supplied SAF [Uri].
 *
 * Privacy enforcement is delegated entirely to [ConsentFilter]/[PrivacyRegistry]: this VM only ever
 * reads rows from tables the decision cleared, so PRIVATE tables are never even queried, and
 * MEDICAL tables are read only when the athlete granted them. The manifest's `createdAtMs` is
 * stamped here (`System.currentTimeMillis()`) and passed IN to the pure core, per the core's
 * determinism contract.
 */
class ExportViewModel @JvmOverloads constructor(
    app: Application,
    private val database: AppDatabase = AppDatabase.get(app),
    private val keyProvider: AndroidKeyProvider = AndroidKeyProvider(),
    private val vault: Vault = Vault(app),
) : AndroidViewModel(app) {
    private val trustStore = ExchangeTrustStore(app)
    private val json = Json {
        prettyPrint = false
        encodeDefaults = true
    }

    /** Result of the last export attempt (null before any attempt). */
    data class ExportOutcome(val ok: Boolean, val message: String)

    data class ImportPreview(
        val appVersion: String,
        val createdAtMs: Long,
        val sourceFingerprint: String,
        val tableCount: Int,
        val rowCount: Long,
        val athleteNames: List<String>,
        val signed: Boolean,
        val trustState: ExchangeTrustState,
        val newRows: Long,
        val identicalRows: Long,
        val conflictRows: Long,
        /**
         * The archive holds one profile and it is not this phone's: a backup from an earlier phone, or
         * somebody else's file. Every screen shows this phone's profile only, so the history appears
         * just when the athlete says that it is theirs and [importInspected] moves it over.
         */
        val otherProfile: Boolean = false,
    )

    private data class RowInspection(val newRows: Long, val identicalRows: Long, val conflictRows: Long)

    private data class ArchiveBundle(
        val manifest: CrocbakManifest,
        val tables: Map<String, JsonArray>,
        val signedFingerprint: String? = null,
        /** The archive on disk, kept only while it holds document files still to be taken in. */
        val file: File? = null,
        /** Documents whose own file is in the archive, already checked against its row. */
        val documentFiles: Set<String> = emptySet(),
    )

    private val _tier = MutableStateFlow(ExportTier.SHAREABLE_ONLY)
    val tier: StateFlow<ExportTier> = _tier

    private val _medicalGrants = MutableStateFlow<Set<String>>(emptySet())
    val medicalGrants: StateFlow<Set<String>> = _medicalGrants

    private val _decision = MutableStateFlow(recompute(ExportTier.SHAREABLE_ONLY, emptySet()))
    val decision: StateFlow<ConsentDecision> = _decision

    private val _fingerprint = MutableStateFlow<String?>(null)
    val fingerprint: StateFlow<String?> = _fingerprint

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _outcome = MutableStateFlow<ExportOutcome?>(null)
    val outcome: StateFlow<ExportOutcome?> = _outcome

    private val _importPreview = MutableStateFlow<ImportPreview?>(null)
    val importPreview: StateFlow<ImportPreview?> = _importPreview

    private val _importOutcome = MutableStateFlow<ExportOutcome?>(null)
    val importOutcome: StateFlow<ExportOutcome?> = _importOutcome

    private var inspectedArchive: ArchiveBundle? = null

    /** What the athlete may add to an export beyond their training, a group at a time. */
    enum class HealthGroup(val tables: Set<String>) {
        CHECKINS(setOf("checkin", "soreness", "water_log")),
        BODY(setOf("injury", "pain_log", "physio_plan", "physio_exercise", "physio_session")),
        MEDICATION(setOf("medication_entry")),
        DOCUMENTS(setOf("document")),
        DETAILS(setOf("athlete_detail")),
    }

    fun load() {
        if (_fingerprint.value != null) return
        viewModelScope.launch {
            _fingerprint.value =
                withContext(Dispatchers.IO) {
                    runCatching { keyProvider.identity().fingerprint }.getOrNull()
                }
        }
    }

    fun setTier(t: ExportTier) {
        _tier.value = t
        // Grants are meaningless outside FULL; drop them so the preview can't imply medical export.
        if (t != ExportTier.FULL) _medicalGrants.value = emptySet()
        refreshPreview()
    }

    fun setGrant(group: HealthGroup, on: Boolean) {
        _medicalGrants.value = if (on) _medicalGrants.value + group.tables else _medicalGrants.value - group.tables
        refreshPreview()
    }

    private fun refreshPreview() {
        _decision.value = recompute(_tier.value, _medicalGrants.value)
    }

    private fun recompute(tier: ExportTier, grants: Set<String>): ConsentDecision =
        // Feed EVERY registered table (including PRIVATE) so the preview surfaces what will and
        // won't leave the device, each withheld item tagged with the reason.
        ConsentFilter.filter(ALL_TABLES, tier, grants)

    /**
     * Assemble the signed `.croc` archive into [uri] (a `CreateDocument` result). Runs off the main
     * thread; publishes the result to [outcome].
     */
    fun export(uri: Uri) {
        if (_busy.value) return
        _busy.value = true
        _outcome.value = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { writeArchive(uri, signed = true) } }
            _busy.value = false
            _outcome.value =
                result.fold(
                    onSuccess = { ExportOutcome(true, it) },
                    onFailure = {
                        ExportOutcome(
                            false,
                            "Export failed: ${it.message ?: it.javaClass.simpleName}",
                        )
                    },
                )
        }
    }

    /**
     * Build the archive into the app's own cache and hand back a content [Uri] for the sharesheet.
     *
     * Sharing does not widen what leaves the device by a single row: the archive is assembled from
     * exactly the same [ConsentDecision] the preview above is showing, so the tier and the medical
     * grants govern a shared file identically to a saved one. What changes is only the destination
     * — SAF writes it somewhere the athlete picked on this device, this hands it to an app they
     * pick.
     *
     * Previous share exports are deleted first. A .croc can carry medical rows, and leaving old
     * copies in a world-readable-to-the-recipient cache is exactly the quiet accumulation the
     * privacy model exists to prevent.
     */
    fun exportForSharing(onReady: (Uri) -> Unit) {
        if (_busy.value) return
        _busy.value = true
        _outcome.value = null
        viewModelScope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val app = getApplication<Application>()
                        val dir = File(app.cacheDir, SHARE_DIR).apply { mkdirs() }
                        dir.listFiles()?.forEach { it.delete() }
                        val file = File(dir, SUGGESTED_FILENAME)
                        val message = ShareExportPublisher.publish(file) { writeArchive(it, signed = true) }
                        val uri =
                            FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                        uri to message
                    }
                }
            _busy.value = false
            result.fold(
                onSuccess = { (uri, message) ->
                    _outcome.value = ExportOutcome(true, message)
                    onReady(uri)
                },
                onFailure = {
                    _outcome.value =
                        ExportOutcome(
                            false,
                            "Export failed: ${it.message ?: it.javaClass.simpleName}",
                        )
                },
            )
        }
    }

    /** Read and validate an archive without modifying the database. */
    fun inspectImport(uri: Uri) {
        if (_busy.value) return
        _busy.value = true
        _importOutcome.value = null
        _importPreview.value = null
        dropInspected()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val archive = readArchive(uri)
                    // Everything the preview needs, so it is there the moment busy ends.
                    Triple(archive, inspectRows(archive), database.athleteDao().firstOrNull()?.id)
                }
            }
            _busy.value = false
            result.fold(
                onSuccess = { (archive, rows, local) ->
                    inspectedArchive = archive
                    val manifest = archive.manifest
                    val athletes = archive.athletes()
                    val trustState = trustState(archive, athletes.map { it.first })
                    val owners = archive.owners()
                    _importPreview.value =
                        ImportPreview(
                            appVersion = manifest.appVersion,
                            createdAtMs = manifest.createdAtMs,
                            sourceFingerprint = manifest.athletePubkeyFingerprint,
                            tableCount = archive.tables.size,
                            rowCount = archive.tables.values.sumOf { it.size.toLong() },
                            athleteNames = athletes.map { it.second },
                            signed = archive.signedFingerprint != null,
                            trustState = trustState,
                            newRows = rows.newRows,
                            identicalRows = rows.identicalRows,
                            conflictRows = rows.conflictRows,
                            otherProfile = local != null && owners.size == 1 && local !in owners,
                        )
                },
                onFailure = {
                    _importOutcome.value =
                        ExportOutcome(false, "Archive rejected: ${it.message ?: it.javaClass.simpleName}")
                },
            )
        }
    }

    /**
     * Merge the inspected archive. Existing rows win; the import never erases local history. With
     * [asMine], rows of the archive's one profile join this phone's profile instead.
     */
    fun importInspected(asMine: Boolean = false) {
        val archive = inspectedArchive ?: return
        val preview = _importPreview.value ?: return
        if (preview.trustState == ExchangeTrustState.KEY_CHANGED) return
        if (_busy.value) return
        _busy.value = true
        _importOutcome.value = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val adopter = if (asMine && preview.otherProfile) database.athleteDao().firstOrNull()?.id else null
                    val message = mergeArchive(archive, adopter)
                    archive.signedFingerprint?.let { fingerprint ->
                        trustStore.pin(archive.athletes().map { it.first }, fingerprint)
                    }
                    message
                }
            }
            _busy.value = false
            result.fold(
                onSuccess = { message ->
                    _importOutcome.value = ExportOutcome(true, message)
                    _importPreview.value = null
                    dropInspected()
                },
                onFailure = {
                    _importOutcome.value =
                        ExportOutcome(false, "Import failed; no rows were changed: ${it.message ?: it.javaClass.simpleName}")
                },
            )
        }
    }

    /** The copy in the cache can hold readable documents, so it goes as soon as it is done with. */
    private fun dropInspected() {
        inspectedArchive?.file?.delete()
        inspectedArchive = null
    }

    override fun onCleared() = dropInspected()

    fun cancelImport() {
        dropInspected()
        _importPreview.value = null
    }

    /** First tap in the deliberate key-replacement ceremony; data remains quarantined. */
    fun armKeyReplacement() {
        val preview = _importPreview.value ?: return
        if (preview.trustState == ExchangeTrustState.KEY_CHANGED) {
            _importPreview.value = preview.copy(trustState = ExchangeTrustState.REPLACEMENT_ARMED)
        }
    }

    private fun writeArchive(uri: Uri, signed: Boolean): String {
        val app = getApplication<Application>()
        val stagingFile = SafExportPublisher.newStagingFile(app.cacheDir)
        return SafExportPublisher.publish(
            stagingFile = stagingFile,
            openDestination = { app.contentResolver.openOutputStream(uri) },
            removeIncompleteDestination = {
                DocumentsContract.deleteDocument(app.contentResolver, uri)
            },
            writeArchive = { writeArchive(it, signed = signed) },
        )
    }

    /**
     * The one archive writer. Both destinations — a SAF document the athlete picked and the cache
     * file the sharesheet hands on — go through it, so a shared archive and a saved one are
     * byte-for-byte the same ceremony and cannot drift apart in what they include.
     */
    private fun writeArchive(out: OutputStream, signed: Boolean): String {
        val decision = _decision.value
        val tier = _tier.value
        val included = decision.included.sorted()

        // Serialize each cleared table to a JSON array of rows (generic cursor dump).
        val payloads = LinkedHashMap<String, ByteArray>()
        val rowCounts = LinkedHashMap<String, Long>()
        for (logical in included) {
            // Defence in depth on top of ConsentFilter: never dump PRIVATE, never dump the unknown.
            if (PrivacyRegistry.classOf(logical) == PrivacyClass.PRIVATE) continue
            val sqlName = SQL_NAME[logical] ?: logical
            val (bytes, count) = dumpTable(sqlName)
            payloads[logical] = bytes
            rowCounts[logical] = count
        }

        // Checksum over the payload bytes in deterministic (sorted) order.
        val digest = MessageDigest.getInstance("SHA-256")
        for (logical in payloads.keys) digest.update(payloads.getValue(logical))
        val checksum = "sha256:" + digest.digest().joinToString("") { "%02x".format(it) }

        val fingerprint =
            _fingerprint.value
                ?: keyProvider.identity().fingerprint.also { _fingerprint.value = it }

        val manifest =
            CrocbakManifest.fromDecision(
                appVersion = APP_VERSION,
                createdAtMs = System.currentTimeMillis(),
                athletePubkeyFingerprint = fingerprint,
                tier = tier,
                decision = decision,
                contentChecksum = checksum,
                rowCounts = rowCounts,
            )

        val signedManifest = if (signed) {
            manifest.copy(
                signatureAlgorithm = AndroidKeyProvider.ENVELOPE_SIGNATURE_ALGORITHM,
                publicKeyBase64 = Base64.encodeToString(keyProvider.identity().keyBytes, Base64.NO_WRAP),
                signatureBase64 = Base64.encodeToString(
                    keyProvider.signEnvelope(checksum, manifest.includedTables, manifest.tierName),
                    Base64.NO_WRAP,
                ),
            )
        } else {
            manifest
        }

        var lost = 0
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(signedManifest.serialize().toByteArray())
            zip.closeEntry()
            for ((logical, bytes) in payloads) {
                zip.putNextEntry(ZipEntry("tables/$logical.json"))
                zip.write(bytes)
                zip.closeEntry()
            }
            payloads["document"]?.let { lost = writeDocumentFiles(zip, it) }
        }

        val rows = rowCounts.values.sum()
        val missing = when (lost) {
            0 -> ""
            1 -> " One document could not be read, so only its title and date are in the file."
            else -> " $lost documents could not be read, so only their titles and dates are in the file."
        }
        // Reading a file back holds it in memory, so there is a size it refuses.
        val tooBig = rows > MAX_ARCHIVE_ROWS || rowCounts.values.any { it > MAX_TABLE_ROWS } ||
            payloads.values.any { it.size > MAX_ENTRY_BYTES } || payloads.values.sumOf { it.size.toLong() } > MAX_ARCHIVE_BYTES
        val warning = if (tooBig) " This history is too large to be imported again, so keep this phone's copy." else ""
        return "Exported ${payloads.size} table(s), $rows row(s) to a ${if (signed) ".croc" else ".crocbak"} archive.$missing$warning"
    }

    /**
     * Each document's own file, readable, beside its row. The row holds the file's SHA-256 and the
     * signature covers the row, so a swapped file is caught on the way in. Returns how many are lost.
     */
    private fun writeDocumentFiles(zip: ZipOutputStream, documentTable: ByteArray): Int {
        var lost = 0
        for (row in json.parseToJsonElement(documentTable.decodeToString()).jsonArray) {
            val id = row.jsonObject.text("id") ?: continue
            val plain = row.jsonObject.text("encPath")?.let { runCatching { vault.decryptToView(it, id, "export") }.getOrNull() }
            if (plain == null) {
                lost++
                continue
            }
            try {
                zip.putNextEntry(ZipEntry("$FILE_PREFIX$id"))
                plain.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            } finally {
                plain.delete()
            }
        }
        return lost
    }

    private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

    /**
     * Generic `SELECT *` dump of a fixed, code-owned table name to a JSON array (bytes + row
     * count).
     */
    private fun dumpTable(sqlName: String): Pair<ByteArray, Long> {
        val db = database.openHelper.readableDatabase
        val rows = ArrayList<JsonElement>()
        // A retracted row, and the children that belonged to it, must not ride out in an archive the
        // athlete believes they cleaned up. The athlete deleted it here; handing it to a coach anyway
        // would make the delete a lie. See [tableDumpQuery].
        db.query(tableDumpQuery(sqlName)).use { c ->
            val cols = c.columnCount
            while (c.moveToNext()) {
                val obj = LinkedHashMap<String, JsonElement>(cols)
                for (i in 0 until cols) {
                    val name = c.getColumnName(i)
                    obj[name] =
                        when (c.getType(i)) {
                            android.database.Cursor.FIELD_TYPE_NULL -> JsonNull
                            android.database.Cursor.FIELD_TYPE_INTEGER ->
                                JsonPrimitive(c.getLong(i))
                            android.database.Cursor.FIELD_TYPE_FLOAT ->
                                JsonPrimitive(c.getDouble(i))
                            android.database.Cursor.FIELD_TYPE_STRING ->
                                JsonPrimitive(c.getString(i))
                            android.database.Cursor.FIELD_TYPE_BLOB ->
                                JsonPrimitive(Base64.encodeToString(c.getBlob(i), Base64.NO_WRAP))
                            else -> JsonNull
                        }
                }
                rows.add(JsonObject(obj))
            }
        }
        val text = json.encodeToString(JsonElement.serializer(), JsonArray(rows))
        return text.toByteArray() to rows.size.toLong()
    }

    private fun readArchive(uri: Uri): ArchiveBundle {
        val input =
            getApplication<Application>().contentResolver.openInputStream(uri)
                ?: error("cannot open archive")
        val file = SafExportPublisher.newStagingFile(getApplication<Application>().cacheDir)
        try {
            input.use { source -> file.outputStream().use { source.copyBounded(it, MAX_FILE_BYTES) } }
            val archive = readArchive(file)
            if (archive.documentFiles.isEmpty()) file.delete()
            return archive.copy(file = file.takeIf { archive.documentFiles.isNotEmpty() })
        } catch (t: Throwable) {
            file.delete()
            throw t
        }
    }

    private fun readArchive(file: File): ArchiveBundle {
        val first = file.inputStream().buffered().use { source ->
            generateSequence { source.read().takeIf { it >= 0 } }.map { it.toChar() }.take(1024).firstOrNull { !it.isWhitespace() }
        }
        if (first == '{') {
            val envelope = CrocEnvelope.deserialize(file.inputStream().use { it.readBounded(MAX_ARCHIVE_BYTES) }.decodeToString())
            require(envelope.payloadType == CrocEnvelope.BACKUP_PAYLOAD) { "unsupported .croc payload" }
            require(envelope.verify()) { "the .croc signature is invalid" }
            val archive = readArchive(java.io.ByteArrayInputStream(envelope.payload()))
            require(archive.manifest.athletePubkeyFingerprint == envelope.senderFingerprint) {
                "signed sender does not match the archive identity"
            }
            return archive.copy(signedFingerprint = envelope.senderFingerprint)
        }
        return readArchive(file.inputStream())
    }

    private fun readArchive(input: InputStream): ArchiveBundle {
        val entries = LinkedHashMap<String, ByteArray>()
        var tableBytes = 0L
        val fileHashes = LinkedHashMap<String, String>()
        input.buffered().use { source ->
            ZipInputStream(source).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    require(!entry.isDirectory) { "unexpected directory: $name" }
                    if (FILE_ENTRY.matches(name)) {
                        val id = name.removePrefix(FILE_PREFIX)
                        require(id !in fileHashes && fileHashes.size < MAX_TABLE_ROWS) { "duplicate archive entry: $name" }
                        fileHashes[id] = zip.sha256Bounded(Vault.MAX_BYTES)
                        zip.closeEntry()
                        continue
                    }
                    require(name == "manifest.json" || TABLE_ENTRY.matches(name)) {
                        "unexpected archive entry: $name"
                    }
                    require(name !in entries) { "duplicate archive entry: $name" }
                    entries[name] = zip.readBounded(MAX_ENTRY_BYTES)
                    tableBytes += entries.getValue(name).size
                    require(tableBytes <= MAX_ARCHIVE_BYTES * 4L) { "the archive is too large" }
                    zip.closeEntry()
                }
            }
        }
        val manifestBytes = entries["manifest.json"] ?: error("manifest.json is missing")
        val manifest = CrocbakManifest.deserialize(manifestBytes.decodeToString())
        require(manifest.schemaVersion in 1..CrocbakManifest.CURRENT_SCHEMA_VERSION) {
            "unsupported schema ${manifest.schemaVersion}"
        }
        require(manifest.includedTables.distinct().size == manifest.includedTables.size) {
            "manifest contains duplicate tables"
        }
        require(manifest.includedTables.all { it in ALL_TABLES }) { "archive contains an unknown table" }
        require(manifest.includedTables.none { PrivacyRegistry.classOf(it) == PrivacyClass.PRIVATE }) {
            "archive contains a table that never leaves a device"
        }

        val payloads = LinkedHashMap<String, ByteArray>()
        val tables = LinkedHashMap<String, JsonArray>()
        for (logical in manifest.includedTables.sorted()) {
            val bytes = entries["tables/$logical.json"] ?: error("table payload missing: $logical")
            val rows = json.parseToJsonElement(bytes.decodeToString()).jsonArray
            val expected = manifest.rowCounts?.get(logical)
            require(expected == null || expected == rows.size.toLong()) { "row count mismatch: $logical" }
            payloads[logical] = bytes
            tables[logical] = rows
        }
        require(entries.keys.all { it == "manifest.json" || it.removePrefix("tables/").removeSuffix(".json") in manifest.includedTables }) {
            "archive contains an undeclared table"
        }
        val digest = MessageDigest.getInstance("SHA-256")
        payloads.values.forEach(digest::update)
        val checksum = "sha256:" + digest.digest().joinToString("") { "%02x".format(it) }
        require(MessageDigest.isEqual(checksum.toByteArray(), manifest.contentChecksum.toByteArray())) {
            "checksum does not match; the archive may be damaged or altered"
        }
        val declared = tables["document"].orEmpty().mapNotNull { it as? JsonObject }.associate { it.text("id") to it.text("sha256") }
        require(fileHashes.all { (id, hash) -> declared[id].equals(hash, ignoreCase = true) }) {
            "a document file does not match its record"
        }
        return ArchiveBundle(manifest, tables, verifiedSignerFingerprint(manifest), documentFiles = fileHashes.keys)
    }

    /**
     * Verify the person-to-person signature a `.croc` manifest carries (see [writeArchive]) and
     * return the signer's fingerprint, or null for a legacy unsigned `.crocbak`. A manifest that
     * carries only part of a signature, or a key that does not match its declared identity, is
     * rejected outright rather than downgraded to "unsigned".
     */
    private fun verifiedSignerFingerprint(manifest: CrocbakManifest): String? {
        val signature = manifest.signatureBase64
        val publicKey = manifest.publicKeyBase64
        val algorithm = manifest.signatureAlgorithm
        if (signature == null && publicKey == null && algorithm == null) return null
        require(
            signature != null && publicKey != null &&
                algorithm == AndroidKeyProvider.ENVELOPE_SIGNATURE_ALGORITHM
        ) {
            "unsupported or incomplete .croc signature"
        }
        val keyBytes = Base64.decode(publicKey, Base64.NO_WRAP)
        val fingerprint = PubkeyIdentity.of(keyBytes).fingerprint
        require(fingerprint == manifest.athletePubkeyFingerprint) {
            "signed sender does not match the archive identity"
        }
        val verifier = Signature.getInstance(AndroidKeyProvider.SIGNATURE_ALGORITHM)
        verifier.initVerify(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(keyBytes)))
        verifier.update(
            AndroidKeyProvider.envelopePayload(
                manifest.contentChecksum,
                manifest.includedTables,
                manifest.tierName,
            ).toByteArray(Charsets.UTF_8)
        )
        require(verifier.verify(Base64.decode(signature, Base64.NO_WRAP))) {
            "the .croc signature is invalid"
        }
        return fingerprint
    }

    private fun ArchiveBundle.athletes(): List<Pair<String, String>> =
        tables["athlete"].orEmpty().mapNotNull { row ->
            val obj = row.jsonObject
            val id = (obj["id"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val name = (obj["displayName"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: "Athlete"
            id to name
        }

    /** Everyone whose rows the archive holds. */
    private fun ArchiveBundle.owners(): Set<String> =
        athletes().map { it.first }.toSet() +
            tables.filterKeys { it != "athlete" }.values.flatten().mapNotNull { row ->
                ((row as? JsonObject)?.get("athleteId") as? JsonPrimitive)?.takeIf { it.isString }?.content
            }

    /**
     * A row as it goes into this phone's profile [adopter]. The archive's profile itself stays out,
     * because this phone has one, and an imported bow never replaces the one in use.
     */
    private fun adopt(logical: String, row: JsonObject, adopter: String?, hasActiveRig: Boolean): JsonObject? {
        if (adopter == null) return row
        if (logical == "athlete") return null
        val changed = LinkedHashMap(row)
        if ("athleteId" in row) changed["athleteId"] = JsonPrimitive(adopter)
        if (logical == "rig" && hasActiveRig && "active" in row) changed["active"] = JsonPrimitive(0)
        return JsonObject(changed)
    }

    /** What this phone's profile doesn't say yet comes from the archive's. The draw length feeds the bow weight. */
    private fun fillBlanks(db: SupportSQLiteDatabase, row: JsonObject, adopter: String) {
        val drawLength = (row["drawLengthMm"] as? JsonPrimitive)?.intOrNull?.takeIf { it in 500..900 }
        val club = (row["club"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.take(40)
        db.execSQL(
            "UPDATE athletes SET drawLengthMm = COALESCE(drawLengthMm, ?), club = COALESCE(club, ?) WHERE id = ?",
            arrayOf<Any?>(drawLength, club, adopter),
        )
    }

    /**
     * Before [adopt] existed, importing another profile's backup left its rows here under that profile,
     * where no screen shows them. The same backup taken in now moves them over.
     */
    private fun takeOver(db: SupportSQLiteDatabase, sqlName: String, row: JsonObject, own: JsonObject): Boolean {
        fun text(from: JsonObject, name: String) = (from[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val id = text(row, "id") ?: return false
        val from = text(row, "athleteId") ?: return false
        val to = text(own, "athleteId")?.takeIf { it != from } ?: return false
        val values = ContentValues().apply {
            put("athleteId", to)
            if (own["active"] != row["active"]) put("active", 0)
        }
        return db.update(sqlName, SQLiteDatabase.CONFLICT_IGNORE, values, "id = ? AND athleteId = ?", arrayOf<Any>(id, from)) > 0
    }

    private fun trustState(archive: ArchiveBundle, athleteIds: List<String>): ExchangeTrustState =
        ExchangeTrust.evaluate(
            archive.signedFingerprint,
            athleteIds.mapNotNull(trustStore::fingerprintFor),
        )

    private fun mergeArchive(archive: ArchiveBundle, adopter: String? = null): String {
        // Files first: a row must never point at one that didn't make it.
        val restored = restoreDocumentFiles(archive)
        try {
            return mergeRows(archive, adopter, restored)
        } catch (t: Throwable) {
            restored.values.forEach { vault.delete(it) }
            throw t
        }
    }

    /** Encrypts the archive's new documents into this phone's vault. Document id to its new path. */
    private fun restoreDocumentFiles(archive: ArchiveBundle): Map<String, String> {
        val file = archive.file ?: return emptyMap()
        val known = HashSet<String>()
        database.openHelper.readableDatabase.query("SELECT id FROM document").use { while (it.moveToNext()) known += it.getString(0) }
        val restored = LinkedHashMap<String, String>()
        try {
            ZipInputStream(file.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val id = entry.name.removePrefix(FILE_PREFIX)
                    if (!FILE_ENTRY.matches(entry.name) || id in known || id !in archive.documentFiles) continue
                    vault.discardOrphan(id)
                    restored[id] = vault.encrypt(UnclosedStream(zip), id).encPath
                }
            }
        } catch (t: Throwable) {
            restored.values.forEach { vault.delete(it) }
            throw t
        }
        return restored
    }

    /** One entry of a zip, read by something that closes what it reads. */
    private class UnclosedStream(source: InputStream) : java.io.FilterInputStream(source) {
        override fun close() = Unit
    }

    private fun mergeRows(archive: ArchiveBundle, adopter: String?, documentPaths: Map<String, String>): String {
        val room = database
        var inserted = 0L
        var kept = 0L
        var skippedRetracted = 0L
        room.runInTransaction {
            val db = room.openHelper.writableDatabase
            // The same check inspect ran, repeated as a precondition of the write: the inspected archive
            // is cached between the two calls, and nothing that reaches an INSERT may rest on that
            // cache. Any failure throws here, before the first row, and the transaction rolls back.
            val schemas = validateArchiveAgainstSchema(db, archive)
            val hasActiveRig =
                adopter != null &&
                    db.query("SELECT 1 FROM rig WHERE athleteId = ? AND active = 1 LIMIT 1", arrayOf<Any>(adopter)).use { it.moveToFirst() }
            val ordered =
                archive.tables.keys.sortedWith(compareBy({ IMPORT_ORDER.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it }))
            for (logical in ordered) {
                val sqlName = SQL_NAME[logical] ?: logical
                val columns = schemas.getValue(logical)
                val tracksRetraction = sqlName in RetractionRegistry.parents
                // One prepared statement per distinct column list (rows of one table nearly always
                // share it). Every identifier is back-tick quoted and every value is a bound `?`:
                // nothing from the archive is ever concatenated into SQL.
                val statements = HashMap<List<String>, SupportSQLiteStatement>()
                try {
                    for (element in archive.tables.getValue(logical)) {
                        val row = element.jsonObject
                        // A tombstone is not history worth importing, and importing one could plant
                        // a ghost the athlete's own device never retracted. Mirror the export filter.
                        if (tracksRetraction && row["deletedAt"].let { it != null && it !is JsonNull }) {
                            skippedRetracted++
                            continue
                        }
                        if (logical == "athlete" && adopter != null) fillBlanks(db, row, adopter)
                        val adopted = adopt(logical, row, adopter, hasActiveRig) ?: continue
                        val own =
                            if (logical != "document") adopted
                            // The path is this phone's own, never the other one's. Empty: no file came along.
                            else JsonObject(adopted + ("encPath" to JsonPrimitive(documentPaths[row.text("id")].orEmpty())))
                        val names = own.keys.toList()
                        val statement =
                            statements.getOrPut(names) { db.compileStatement(insertStatement(sqlName, names)) }
                        statement.clearBindings()
                        names.forEachIndexed { index, name ->
                            val value = typedValue(logical, columns.getValue(name), own.getValue(name))
                            when (value) {
                                null -> statement.bindNull(index + 1)
                                is String -> statement.bindString(index + 1, value)
                                is Long -> statement.bindLong(index + 1, value)
                                is Double -> statement.bindDouble(index + 1, value)
                                else -> error("unsupported value in $logical.$name")
                            }
                        }
                        val added = statement.executeInsert() != -1L || (adopter != null && takeOver(db, sqlName, row, own))
                        if (added) inserted++ else kept++
                    }
                } finally {
                    statements.values.forEach { runCatching { it.close() } }
                }
            }
        }
        val skipped = if (skippedRetracted > 0) " Skipped $skippedRetracted retracted row(s)." else ""
        return "Imported $inserted new row(s); kept $kept existing row(s). Nothing was overwritten.$skipped"
    }

    /** One column of a real table, as `PRAGMA table_info` reports it. */
    private data class ColumnInfo(
        val name: String,
        /** Declared type, upper-cased: Room only ever declares TEXT, INTEGER or REAL. */
        val type: String,
        val notNull: Boolean,
        val hasDefault: Boolean,
        val primaryKey: Boolean,
    ) {
        /** A row must supply this column: the database would otherwise reject (or, under IGNORE, drop) it. */
        val required: Boolean get() = primaryKey || (notNull && !hasDefault)
    }

    private fun tableColumns(db: SupportSQLiteDatabase, sqlName: String): Map<String, ColumnInfo> {
        val columns = LinkedHashMap<String, ColumnInfo>()
        db.query("PRAGMA table_info(`${sqlName.replace("`", "``")}`)").use { c ->
            val name = c.getColumnIndexOrThrow("name")
            val type = c.getColumnIndexOrThrow("type")
            val notNull = c.getColumnIndexOrThrow("notnull")
            val default = c.getColumnIndexOrThrow("dflt_value")
            val pk = c.getColumnIndexOrThrow("pk")
            while (c.moveToNext()) {
                columns[c.getString(name)] =
                    ColumnInfo(
                        name = c.getString(name),
                        type = c.getString(type).orEmpty().trim().uppercase(),
                        notNull = c.getInt(notNull) != 0,
                        hasDefault = !c.isNull(default),
                        primaryKey = c.getInt(pk) > 0,
                    )
            }
        }
        return columns
    }

    /**
     * Refuse the whole archive unless every row of every table fits the real schema. Runs at inspect
     * (so a hostile archive never reaches a preview) and again at merge (so nothing written rests on
     * a cached inspection). Reads only; writes nothing.
     *
     *  - row counts are capped per table and per archive, bounding a zip-bomb-shaped archive;
     *  - every JSON key must be an exact, real column of the destination table
     *    ([ImportColumnGuard]): column names are identifiers, never free text;
     *  - every value must match its column's declared type, and a required column must be present
     *    and non-null, so a constraint failure cannot be swallowed by `INSERT OR IGNORE` and counted
     *    as an existing row.
     *
     * Returns each table's real columns, keyed by logical table name.
     */
    private fun validateArchiveAgainstSchema(
        db: SupportSQLiteDatabase,
        archive: ArchiveBundle,
    ): Map<String, Map<String, ColumnInfo>> {
        var archiveRows = 0L
        archive.tables.forEach { (logical, rows) ->
            require(rows.size <= MAX_TABLE_ROWS) { "$logical has too many rows" }
            archiveRows += rows.size
        }
        require(archiveRows <= MAX_ARCHIVE_ROWS) { "the archive has too many rows" }

        val schemas = LinkedHashMap<String, Map<String, ColumnInfo>>()
        for ((logical, rows) in archive.tables) {
            val columns = tableColumns(db, SQL_NAME[logical] ?: logical)
            require(columns.isNotEmpty()) { "unknown table: $logical" }
            schemas[logical] = columns

            val objects =
                rows.map { element ->
                    element as? JsonObject ?: throw IllegalArgumentException("a row of $logical is not an object")
                }
            val verdict =
                ImportColumnGuard.validateTable(logical, columns.keys, objects.map { it.keys.toList() })
            if (verdict is ImportColumnGuard.Result.Rejected) {
                throw IllegalArgumentException("${verdict.table}: ${verdict.reason}")
            }

            for (row in objects) {
                for ((name, value) in row) {
                    // Whether a name is a real column is ImportColumnGuard's verdict, returned above;
                    // this loop only types the values of the names it let through.
                    val column = columns[name] ?: continue
                    typedValue(logical, column, value)
                }
                for (column in columns.values) {
                    require(!column.required || row.containsKey(column.name)) {
                        "a row of $logical lacks the required column ${column.name}"
                    }
                }
            }
        }
        return schemas
    }

    /**
     * The value to bind for [value] in [column]: a String, Long or Double, or null. Typed by the
     * column's DECLARED type, not guessed from the JSON, so a string cannot be smuggled into an
     * INTEGER key or a number into a TEXT one. Anything the column cannot hold rejects the archive.
     */
    private fun typedValue(table: String, column: ColumnInfo, value: JsonElement): Any? {
        if (value is JsonNull) {
            require(!column.notNull && !column.primaryKey) { "$table.${column.name} must not be null" }
            return null
        }
        val primitive = value as? JsonPrimitive ?: throw IllegalArgumentException("nested value in $table.${column.name}")
        return when (column.type) {
            "TEXT" -> {
                require(primitive.isString) { "$table.${column.name} must be text" }
                // The app reads these as days, and a day it can't read would stop it from opening.
                if (column.name in DAY_COLUMNS) {
                    require(runCatching { java.time.LocalDate.parse(primitive.content) }.isSuccess) { "$table.${column.name} must be a day" }
                }
                primitive.content
            }
            "INTEGER" ->
                (if (primitive.isString) null else primitive.longOrNull)
                    ?: throw IllegalArgumentException("$table.${column.name} must be an integer")
            "REAL" ->
                (if (primitive.isString) null else primitive.doubleOrNull)
                    ?: throw IllegalArgumentException("$table.${column.name} must be a number")
            else -> throw IllegalArgumentException("$table.${column.name} has an unsupported type")
        }
    }

    /** `INSERT OR IGNORE INTO `t` (`c1`,`c2`) VALUES (?,?)`. Identifiers quoted, values positional. */
    private fun insertStatement(sqlName: String, columns: List<String>): String =
        "INSERT OR IGNORE INTO ${quoted(sqlName)} (${columns.joinToString(",") { quoted(it) }}) " +
            "VALUES (${columns.joinToString(",") { "?" }})"

    private fun quoted(identifier: String): String = "`" + identifier.replace("`", "``") + "`"

    /** Compare every imported primary key before mutation so duplicates and conflicts are visible. */
    private fun inspectRows(archive: ArchiveBundle): RowInspection {
        val db = database.openHelper.readableDatabase
        // Before a single row is compared or previewed: a hostile or malformed archive ends here.
        validateArchiveAgainstSchema(db, archive)
        var fresh = 0L
        var identical = 0L
        var conflicts = 0L
        archive.tables.forEach { (logical, rows) ->
            val table = SQL_NAME[logical] ?: logical
            val primaryKeys = mutableListOf<Pair<Int, String>>()
            db.query("PRAGMA table_info(`${table.replace("`", "``")}`)").use { schema ->
                while (schema.moveToNext()) {
                    val order = schema.getInt(5)
                    if (order > 0) primaryKeys += order to schema.getString(1)
                }
            }
            val keys = primaryKeys.sortedBy { it.first }.map { it.second }
            require(keys.isNotEmpty()) { "table has no primary key: $logical" }
            val tracksRetraction = table in RetractionRegistry.parents
            rows.forEach { element ->
                val imported = element.jsonObject
                // Tombstones are skipped by the merge, so they are not "new" rows either.
                if (tracksRetraction && imported["deletedAt"].let { it != null && it !is JsonNull }) return@forEach
                val args = keys.map { key -> imported[key].asSqlArg(logical, key) }.toTypedArray()
                val where = keys.joinToString(" AND ") { "`${it.replace("`", "``")}` = ?" }
                db.query("SELECT * FROM `${table.replace("`", "``")}` WHERE $where LIMIT 1", args).use { cursor ->
                    if (!cursor.moveToFirst()) fresh++
                    else if (cursor.asJsonObject(imported.keys) == imported) identical++
                    else conflicts++
                }
            }
        }
        return RowInspection(fresh, identical, conflicts)
    }

    private fun JsonElement?.asSqlArg(table: String, column: String): Any {
        val value = this as? JsonPrimitive ?: error("missing primary key: $table.$column")
        return when {
            value.isString -> value.content
            value.longOrNull != null -> value.longOrNull!!
            value.doubleOrNull != null -> value.doubleOrNull!!
            else -> error("invalid primary key: $table.$column")
        }
    }

    private fun android.database.Cursor.asJsonObject(columns: Set<String>): JsonObject {
        val obj = LinkedHashMap<String, JsonElement>(columns.size)
        for (i in 0 until columnCount) {
            val name = getColumnName(i)
            if (name !in columns) continue
            obj[name] =
                when (getType(i)) {
                    android.database.Cursor.FIELD_TYPE_NULL -> JsonNull
                    android.database.Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(getLong(i))
                    android.database.Cursor.FIELD_TYPE_FLOAT -> JsonPrimitive(getDouble(i))
                    android.database.Cursor.FIELD_TYPE_STRING -> JsonPrimitive(getString(i))
                    android.database.Cursor.FIELD_TYPE_BLOB -> JsonPrimitive(Base64.encodeToString(getBlob(i), Base64.NO_WRAP))
                    else -> JsonNull
                }
        }
        return JsonObject(obj)
    }

    private fun InputStream.copyBounded(out: OutputStream, limit: Long) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            total += read
            require(total <= limit) { "the file is too large" }
            out.write(buffer, 0, read)
        }
    }

    private fun InputStream.sha256Bounded(limit: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            total += read
            require(total <= limit) { "archive entry is too large" }
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun InputStream.readBounded(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            total += read
            require(total <= limit) { "archive entry is too large" }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    companion object {
        /**
         * App version stamped into every exported manifest, read from the build rather than copied.
         * This was a hand-maintained constant that had drifted two releases stale — it still said
         * "0.4.4" while the app shipped 0.6.0 — and every archive exported in between carries that
         * wrong version. A generated value cannot drift.
         */
        val APP_VERSION: String
            get() = BuildConfig.VERSION_NAME

        /** Suggested SAF filename for the CreateDocument picker. */
        const val SUGGESTED_FILENAME: String = "crocodyl-export.croc"

        /**
         * MIME for Crocodyl's portable archive. Keep this vendor type rather than
         * `application/zip`: Android's DocumentsUI otherwise appends `.zip` to the requested
         * `.croc` filename, hiding the artifact type from users and import tooling.
         */
        const val MIME_CROC: String = "application/vnd.crocodyl.croc"

        /** MIME used when picking a plain zip-form archive to import. */
        const val MIME_ZIP: String = "application/zip"

        /** Cache subdirectory the FileProvider exposes; nothing else in the cache is shareable. */
        const val SHARE_DIR: String = "share"

        /** Every registered logical table — the requested set fed to the consent filter. */
        val ALL_TABLES: Set<String> = PrivacyRegistry.byTable.keys

        /**
         * Logical table name (PrivacyRegistry / spec §8) -> actual Room `tableName`. Only the three
         * incumbent plural tables differ; everything else is identity. Code-owned (never user
         * input), so it is safe to interpolate into the dump query.
         */
        private val SQL_NAME: Map<String, String> =
            mapOf("athlete" to "athletes", "session" to "sessions", "shot" to "shots")

        /**
         * Build the fixed-name cursor query, excluding what the athlete retracted and everything that
         * belonged to it.
         *
         * A parent table (one with a `deletedAt` column, see [RetractionRegistry.parents]) drops its
         * own retracted rows. A child that cannot exist without its parent (a NOT NULL reference, see
         * [RetractionRegistry.ownedRefs]) additionally drops every row whose parent is *known* to be
         * retracted: the shots of a deleted session, the arrows of a deleted scorecard, the soreness
         * regions of a deleted check-in. Retracting a parent leaves its children in place, so without
         * this the delete would be a lie to whoever received the export.
         *
         * `NOT EXISTS` rather than `NOT IN`: it is NULL-safe, and a child whose parent row is simply
         * absent (an orphan, which an import without foreign keys can legitimately create) is still
         * exported, as before. Nullable references are links, not ownership, and are not filtered.
         */
        internal fun tableDumpQuery(sqlName: String): String {
            require(sqlName.matches(Regex("[a-z_]+"))) { "Unexpected export table name" }
            // PRIVATE (raw video paths); the consent filter already never reaches it. Refuse here too.
            require(sqlName != "capture_media") { "capture_media is never exported" }
            val predicates = ArrayList<String>()
            if (sqlName in RetractionRegistry.parents) predicates += "deletedAt IS NULL"
            // A pause that came from a life event would give the event away.
            if (sqlName == "hiatus") predicates += "lifeEventId IS NULL"
            // A deleted bow is marked in its own details; see Tuning.retired.
            if (sqlName == "rig") predicates += "(tuningJson IS NULL OR tuningJson NOT LIKE '%\"retiredAtMs\":%')"
            // An ended training plan is no longer shown anywhere, so it doesn't travel either.
            if (sqlName == "goal" || sqlName == "training_plan") predicates += "state != 'ARCHIVED'"
            for (ref in RetractionRegistry.ownedRefs(sqlName)) {
                predicates +=
                    "NOT EXISTS (SELECT 1 FROM `${ref.parent}` p WHERE p.id = `$sqlName`.`${ref.column}` AND p.deletedAt IS NOT NULL)"
            }
            val where = if (predicates.isEmpty()) "" else " WHERE " + predicates.joinToString(" AND ")
            return "SELECT * FROM `$sqlName`$where"
        }

        private val TABLE_ENTRY = Regex("tables/[a-z0-9_]+\\.json")
        private const val FILE_PREFIX = "files/"
        private val FILE_ENTRY = Regex("files/[A-Za-z0-9_-]{1,128}")
        private const val MAX_FILE_BYTES = 1024L * 1024 * 1024
        private const val MAX_ENTRY_BYTES = 32 * 1024 * 1024
        private const val MAX_ARCHIVE_BYTES = 64 * 1024 * 1024

        /** Row ceilings that bound a zip-bomb-shaped archive (the byte limits above do not). */
        internal const val MAX_TABLE_ROWS = 200_000
        internal const val MAX_ARCHIVE_ROWS = 1_000_000

        private val DAY_COLUMNS = setOf("date", "startDate", "endDate", "beganDate", "onset", "resolvedDate")

        /** Parents before children so foreign-key enforcement remains active throughout import. */
        private val IMPORT_ORDER =
            listOf(
                "athlete", "rig", "session", "score_session", "checkin", "injury", "pain_log", "sport_session",
                "physio_plan", "training_plan", "shot", "score_arrow", "score_opponent_end",
                "soreness", "physio_exercise", "physio_session", "document",
                "score_candidate", "observer_score_event", "session_context",
            )
    }
}
