package xyz.mdhv.formanalyser.app.ai

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.aiDataStore by preferencesDataStore(name = "crocodyl_ai_prefs")

/**
 * Settings for the optional model that runs on the phone. The offline rule coach needs none of
 * these. Both privacy inputs ([medicalGrantDefault], [keepPrivate]) default to the private choice.
 *
 * The model file itself lives on the filesystem; [onDeviceModelPath] records where.
 */
class AiSettings(private val context: Context) {

    private object Keys {
        val MEDICAL_GRANT_DEFAULT = booleanPreferencesKey("medical_grant_default")
        val KEEP_PRIVATE = booleanPreferencesKey("keep_private")
        val ON_DEVICE_MODEL_PATH = stringPreferencesKey("on_device_model_path")
    }

    val medicalGrantDefault: Flow<Boolean> = context.aiDataStore.data.map {
        it[Keys.MEDICAL_GRANT_DEFAULT] ?: false
    }
    val keepPrivate: Flow<Boolean> = context.aiDataStore.data.map {
        it[Keys.KEEP_PRIVATE] ?: true
    }
    val onDeviceModelPath: Flow<String?> = context.aiDataStore.data.map {
        it[Keys.ON_DEVICE_MODEL_PATH]
    }

    suspend fun setMedicalGrantDefault(v: Boolean) = context.aiDataStore.edit { it[Keys.MEDICAL_GRANT_DEFAULT] = v }
    suspend fun setKeepPrivate(v: Boolean) = context.aiDataStore.edit { it[Keys.KEEP_PRIVATE] = v }

    suspend fun setOnDeviceModelPath(v: String?) = context.aiDataStore.edit {
        if (v == null) it.remove(Keys.ON_DEVICE_MODEL_PATH) else it[Keys.ON_DEVICE_MODEL_PATH] = v
    }

    /** Reset the model choice and privacy defaults during the full user-confirmed local-data wipe. */
    suspend fun clearAll() = context.aiDataStore.edit { it.clear() }
}
