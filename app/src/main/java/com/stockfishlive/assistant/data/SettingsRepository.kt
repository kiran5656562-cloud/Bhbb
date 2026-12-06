package com.stockfishlive.assistant.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.stockfishlive.assistant.model.AssistantSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.assistantDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "stockfish_assistant_settings"
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val OVERLAY_X = intPreferencesKey("overlay_x")
        val OVERLAY_Y = intPreferencesKey("overlay_y")
        val ANALYSIS_DEPTH = intPreferencesKey("analysis_depth")
        val ENGINE_THREADS = intPreferencesKey("engine_threads")
        val HASH_SIZE_MB = intPreferencesKey("hash_size_mb")
        val CONFIDENCE_THRESHOLD = floatPreferencesKey("confidence_threshold")
        val AUTO_ANALYZE = booleanPreferencesKey("auto_analyze")
        val CAPTURE_INTERVAL_MS = longPreferencesKey("capture_interval_ms")
    }

    val settingsFlow: Flow<AssistantSettings> = context.assistantDataStore.data.map { prefs ->
        AssistantSettings(
            overlayX = prefs[Keys.OVERLAY_X] ?: 24,
            overlayY = prefs[Keys.OVERLAY_Y] ?: 140,
            analysisDepth = (prefs[Keys.ANALYSIS_DEPTH] ?: 18).coerceIn(8, 26),
            engineThreads = (prefs[Keys.ENGINE_THREADS] ?: 2).coerceIn(1, 8),
            hashSizeMb = (prefs[Keys.HASH_SIZE_MB] ?: 64).coerceIn(16, 512),
            confidenceThreshold = (prefs[Keys.CONFIDENCE_THRESHOLD] ?: 0.70f).coerceIn(0.40f, 0.95f),
            autoAnalyze = prefs[Keys.AUTO_ANALYZE] ?: true,
            captureIntervalMs = (prefs[Keys.CAPTURE_INTERVAL_MS] ?: 500L).coerceIn(250L, 2000L)
        )
    }

    suspend fun updateOverlayPosition(x: Int, y: Int) {
        context.assistantDataStore.edit { prefs ->
            prefs[Keys.OVERLAY_X] = x
            prefs[Keys.OVERLAY_Y] = y
        }
    }

    suspend fun updateAnalysisDepth(depth: Int) {
        context.assistantDataStore.edit { prefs ->
            prefs[Keys.ANALYSIS_DEPTH] = depth.coerceIn(8, 26)
        }
    }

    suspend fun updateEngineThreads(threads: Int) {
        context.assistantDataStore.edit { prefs ->
            prefs[Keys.ENGINE_THREADS] = threads.coerceIn(1, 8)
        }
    }

    suspend fun updateHashSizeMb(hashMb: Int) {
        context.assistantDataStore.edit { prefs ->
            prefs[Keys.HASH_SIZE_MB] = hashMb.coerceIn(16, 512)
        }
    }

    suspend fun updateConfidenceThreshold(threshold: Float) {
        context.assistantDataStore.edit { prefs ->
            prefs[Keys.CONFIDENCE_THRESHOLD] = threshold.coerceIn(0.40f, 0.95f)
        }
    }

    suspend fun updateAutoAnalyze(enabled: Boolean) {
        context.assistantDataStore.edit { prefs ->
            prefs[Keys.AUTO_ANALYZE] = enabled
        }
    }

    suspend fun updateCaptureIntervalMs(intervalMs: Long) {
        context.assistantDataStore.edit { prefs ->
            prefs[Keys.CAPTURE_INTERVAL_MS] = intervalMs.coerceIn(250L, 2000L)
        }
    }
}
