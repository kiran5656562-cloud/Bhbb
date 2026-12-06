package com.stockfishlive.assistant.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.stockfishlive.assistant.StockfishAssistantApp
import com.stockfishlive.assistant.model.AssistantSettings
import com.stockfishlive.assistant.model.AssistantUiState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val coordinator = (application as StockfishAssistantApp).coordinator
    private val settingsRepo = coordinator.settingsRepository

    val uiState: StateFlow<AssistantUiState> = coordinator.uiState

    val settings: StateFlow<AssistantSettings> = settingsRepo.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = AssistantSettings()
    )

    fun refreshPermissions() = coordinator.refreshPermissionStatus()

    fun recheckEngine() = coordinator.checkEngineAvailability()

    fun setCapturePermissionGranted(granted: Boolean) =
        coordinator.setCapturePermissionGranted(granted)

    fun toggleSideToMove() = coordinator.toggleSideToMove()

    fun triggerManualAnalysis() = coordinator.triggerManualAnalysis()

    fun clearDiagnostics() = coordinator.clearDiagnostics()

    fun updateOverlayPosition(x: Int, y: Int) {
        viewModelScope.launch { settingsRepo.updateOverlayPosition(x, y) }
    }

    fun updateAnalysisDepth(depth: Int) {
        viewModelScope.launch { settingsRepo.updateAnalysisDepth(depth) }
    }

    fun updateEngineThreads(threads: Int) {
        viewModelScope.launch { settingsRepo.updateEngineThreads(threads) }
    }

    fun updateHashSizeMb(hashMb: Int) {
        viewModelScope.launch { settingsRepo.updateHashSizeMb(hashMb) }
    }

    fun updateConfidenceThreshold(threshold: Float) {
        viewModelScope.launch { settingsRepo.updateConfidenceThreshold(threshold) }
    }

    fun updateAutoAnalyze(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.updateAutoAnalyze(enabled) }
    }

    fun updateCaptureIntervalMs(intervalMs: Long) {
        viewModelScope.launch { settingsRepo.updateCaptureIntervalMs(intervalMs) }
    }
}
