package com.stockfishlive.assistant

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.stockfishlive.assistant.service.FloatingOverlayService
import com.stockfishlive.assistant.service.ScreenCaptureService
import com.stockfishlive.assistant.ui.MainScreen
import com.stockfishlive.assistant.ui.MainViewModel
import com.stockfishlive.assistant.ui.SettingsScreen
import com.stockfishlive.assistant.ui.theme.StockfishAssistantTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        requestScreenCapturePermission()
    }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            viewModel.setCapturePermissionGranted(true)
            ScreenCaptureService.start(this, result.resultCode, data)
            if (Settings.canDrawOverlays(this)) {
                FloatingOverlayService.show(this)
            }
        } else {
            viewModel.setCapturePermissionGranted(false)
        }
    }

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshPermissions()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            StockfishAssistantTheme {
                val navController = rememberNavController()
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val settings by viewModel.settings.collectAsStateWithLifecycle()

                NavHost(
                    navController = navController,
                    startDestination = "main"
                ) {
                    composable("main") {
                        MainScreen(
                            state = uiState,
                            onStartRecognition = { beginRecognitionFlow() },
                            onStopRecognition = {
                                ScreenCaptureService.stop(this@MainActivity)
                            },
                            onRequestOverlayPermission = { openOverlayPermissionSettings() },
                            onToggleOverlay = {
                                if (uiState.isOverlayVisible) {
                                    FloatingOverlayService.hide(this@MainActivity)
                                } else {
                                    FloatingOverlayService.show(this@MainActivity)
                                }
                            },
                            onToggleSideToMove = { viewModel.toggleSideToMove() },
                            onAnalyzeNow = { viewModel.triggerManualAnalysis() },
                            onRecheckEngine = { viewModel.recheckEngine() },
                            onClearDiagnostics = { viewModel.clearDiagnostics() },
                            onOpenSettings = { navController.navigate("settings") }
                        )
                    }

                    composable("settings") {
                        SettingsScreen(
                            settings = settings,
                            onBack = { navController.popBackStack() },
                            onUpdateOverlayPosition = viewModel::updateOverlayPosition,
                            onUpdateDepth = viewModel::updateAnalysisDepth,
                            onUpdateThreads = viewModel::updateEngineThreads,
                            onUpdateHashMb = viewModel::updateHashSizeMb,
                            onUpdateConfidenceThreshold = viewModel::updateConfidenceThreshold,
                            onUpdateAutoAnalyze = viewModel::updateAutoAnalyze,
                            onUpdateCaptureIntervalMs = viewModel::updateCaptureIntervalMs
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissions()
    }

    private fun beginRecognitionFlow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        requestScreenCapturePermission()
    }

    private fun requestScreenCapturePermission() {
        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
    }

    private fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        overlayPermissionLauncher.launch(intent)
    }
}
