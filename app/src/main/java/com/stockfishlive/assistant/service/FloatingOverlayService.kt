package com.stockfishlive.assistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.stockfishlive.assistant.MainActivity
import com.stockfishlive.assistant.R
import com.stockfishlive.assistant.StockfishAssistantApp
import com.stockfishlive.assistant.model.AssistantUiState
import com.stockfishlive.assistant.model.DiagnosticLevel
import com.stockfishlive.assistant.model.EngineStatus
import com.stockfishlive.assistant.model.RecognitionStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

object OverlayCoordinateBounds {
    fun clamp(
        x: Int,
        y: Int,
        screenWidth: Int,
        screenHeight: Int,
        viewWidth: Int,
        viewHeight: Int
    ): Pair<Int, Int> {
        val safeW = viewWidth.takeIf { it > 0 } ?: 240
        val safeH = viewHeight.takeIf { it > 0 } ?: 120
        val maxX = (screenWidth - safeW).coerceAtLeast(0)
        val maxY = (screenHeight - safeH).coerceAtLeast(0)
        return x.coerceIn(0, maxX) to y.coerceIn(0, maxY)
    }
}

/**
 * Compact, draggable, collapsible, resizable, closable floating recommendation overlay.
 * Strictly read-only: FLAG_NOT_FOCUSABLE keeps touches passing to the underlying chess app,
 * and no touch injection or automation exists anywhere in the service.
 */
class FloatingOverlayService : Service() {

    private val coordinator by lazy {
        (application as StockfishAssistantApp).coordinator
    }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var windowManager: WindowManager
    private var overlayView: ComposeView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var settingsCollectorJob: Job? = null

    @Volatile
    private var isDragging: Boolean = false

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_HIDE) {
            removeOverlay()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        // Satisfy Android 8+ startForegroundService() contract before any early stopSelf().
        promoteToForeground()

        if (!Settings.canDrawOverlays(this)) {
            coordinator.appendDiagnostic(
                DiagnosticLevel.ERROR,
                "Overlay",
                "SYSTEM_ALERT_WINDOW permission not granted."
            )
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        showOverlayIfNeeded()
        return START_NOT_STICKY
    }

    private fun promoteToForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun showOverlayIfNeeded() {
        if (overlayView != null) return

        val owner = OverlayLifecycleOwner().also {
            it.performRestore()
            it.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            it.handleLifecycleEvent(Lifecycle.Event.ON_START)
            it.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        lifecycleOwner = owner

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 140
        }
        layoutParams = params

        settingsCollectorJob?.cancel()
        settingsCollectorJob = serviceScope.launch {
            coordinator.settingsRepository.settingsFlow.collectLatest { settings ->
                if (isDragging) return@collectLatest
                this@FloatingOverlayService.layoutParams?.let { lp ->
                    val (clampedX, clampedY) = clampOverlayCoords(settings.overlayX, settings.overlayY, overlayView)
                    if (overlayView?.isAttachedToWindow == true) {
                        // Sync initial / reset coordinates when updated from Settings
                        if (lp.x != clampedX || lp.y != clampedY) {
                            lp.x = clampedX
                            lp.y = clampedY
                            try {
                                windowManager.updateViewLayout(overlayView, lp)
                            } catch (_: Throwable) {
                            }
                        }
                    } else {
                        lp.x = clampedX
                        lp.y = clampedY
                    }
                }
            }
        }

        val composeView = ComposeView(this).apply {
            val targetView = this
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                val state by coordinator.uiState.collectAsStateWithLifecycle()
                FloatingAssistantCard(
                    state = state,
                    onDragStart = { isDragging = true },
                    onDragDelta = { dx, dy ->
                        val lp = this@FloatingOverlayService.layoutParams
                            ?: return@FloatingAssistantCard
                        val (cx, cy) = clampOverlayCoords(
                            lp.x + dx.roundToInt(),
                            lp.y + dy.roundToInt(),
                            targetView
                        )
                        lp.x = cx
                        lp.y = cy
                        try {
                            windowManager.updateViewLayout(targetView, lp)
                        } catch (_: Throwable) {
                        }
                    },
                    onDragEnd = {
                        isDragging = false
                        val lp = this@FloatingOverlayService.layoutParams
                            ?: return@FloatingAssistantCard
                        val (cx, cy) = clampOverlayCoords(lp.x, lp.y, targetView)
                        lp.x = cx
                        lp.y = cy
                        serviceScope.launch {
                            coordinator.settingsRepository.updateOverlayPosition(cx, cy)
                        }
                    },
                    onToggleCollapse = { coordinator.toggleOverlayCollapsed() },
                    onToggleSize = { coordinator.toggleOverlayCompactSize() },
                    onClose = {
                        hide(applicationContext)
                    }
                )
            }
        }

        overlayView = composeView
        windowManager.addView(composeView, params)
        coordinator.onOverlayVisibilityChanged(true)
    }

    private fun removeOverlay() {
        settingsCollectorJob?.cancel()
        settingsCollectorJob = null
        isDragging = false
        val view = overlayView ?: return
        try {
            windowManager.removeViewImmediate(view)
        } catch (_: Throwable) {
        }
        overlayView = null
        layoutParams = null
        lifecycleOwner?.apply {
            handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            clearStore()
        }
        lifecycleOwner = null
        coordinator.onOverlayVisibilityChanged(false)
    }

    private fun clampOverlayCoords(x: Int, y: Int, view: View?): Pair<Int, Int> {
        val screenW: Int
        val screenH: Int
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            screenW = bounds.width()
            screenH = bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getMetrics(metrics)
            screenW = metrics.widthPixels
            screenH = metrics.heightPixels
        }
        return OverlayCoordinateBounds.clamp(
            x = x,
            y = y,
            screenWidth = screenW,
            screenHeight = screenH,
            viewWidth = view?.width ?: 0,
            viewHeight = view?.height ?: 0
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_overlay_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_overlay_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this,
            2,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_chess_notification)
            .setContentTitle("Stockfish Floating Window")
            .setContentText("Showing live local move recommendations.")
            .setContentIntent(pending)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        removeOverlay()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private class OverlayLifecycleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateController = SavedStateRegistryController.create(this)
        private val store = ViewModelStore()

        override val lifecycle: Lifecycle get() = lifecycleRegistry
        override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
        override val viewModelStore: ViewModelStore get() = store

        fun performRestore() {
            savedStateController.performRestore(null)
        }

        fun handleLifecycleEvent(event: Lifecycle.Event) {
            lifecycleRegistry.handleLifecycleEvent(event)
        }

        fun clearStore() {
            store.clear()
        }
    }

    companion object {
        const val ACTION_SHOW = "com.stockfishlive.assistant.action.SHOW_OVERLAY"
        const val ACTION_HIDE = "com.stockfishlive.assistant.action.HIDE_OVERLAY"
        private const val CHANNEL_ID = "stockfish_overlay_channel"
        private const val NOTIFICATION_ID = 1002

        fun show(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                action = ACTION_SHOW
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun hide(context: Context) {
            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                action = ACTION_HIDE
            }
            context.startService(intent)
        }
    }
}

@Composable
private fun FloatingAssistantCard(
    state: AssistantUiState,
    onDragStart: () -> Unit,
    onDragDelta: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onToggleCollapse: () -> Unit,
    onToggleSize: () -> Unit,
    onClose: () -> Unit
) {
    val cardWidth = if (state.isOverlayCompact) 216.dp else 264.dp
    val statusColor = when (state.recognitionStatus) {
        RecognitionStatus.READY -> Color(0xFF10B981)
        RecognitionStatus.ANALYZING,
        RecognitionStatus.RECOGNIZING_BOARD -> Color(0xFFF59E0B)
        RecognitionStatus.PAUSED,
        RecognitionStatus.LOW_CONFIDENCE -> Color(0xFF94A3B8)
        RecognitionStatus.ERROR -> Color(0xFFEF4444)
        RecognitionStatus.IDLE -> Color(0xFF64748B)
    }

    val rec = state.recommendation

    Column(
        modifier = Modifier
            .width(cardWidth)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xF00D1117))
            .border(1.dp, Color(0xFF30363D), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        // Draggable header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { onDragStart() },
                        onDragEnd = { onDragEnd() },
                        onDragCancel = { onDragEnd() }
                    ) { change, dragAmount ->
                        change.consume()
                        onDragDelta(dragAmount.x, dragAmount.y)
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.DragIndicator,
                    contentDescription = "Drag overlay",
                    tint = Color(0xFF6E7681),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(statusColor)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = state.recognitionStatus.displayLabel,
                    color = Color(0xFFE6EDF3),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!state.isOverlayCollapsed) {
                    IconButton(
                        onClick = onToggleSize,
                        modifier = Modifier.size(22.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInFull,
                            contentDescription = "Resize",
                            tint = Color(0xFF8B949E),
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onToggleCollapse,
                    modifier = Modifier.size(22.dp)
                ) {
                    Icon(
                        imageVector = if (state.isOverlayCollapsed) {
                            Icons.Default.ExpandMore
                        } else {
                            Icons.Default.ExpandLess
                        },
                        contentDescription = "Collapse or expand",
                        tint = Color(0xFF8B949E),
                        modifier = Modifier.size(15.dp)
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(22.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close overlay",
                        tint = Color(0xFF8B949E),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        if (state.isOverlayCollapsed) {
            if (rec != null &&
                state.recognitionStatus != RecognitionStatus.PAUSED &&
                state.recognitionStatus != RecognitionStatus.LOW_CONFIDENCE &&
                state.recognitionStatus != RecognitionStatus.ERROR
            ) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${rec.sanNotation} (${rec.arrowDisplay})",
                        color = Color(0xFFF8FAFC),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = rec.evaluationText,
                        color = if (rec.evaluationText.startsWith("-")) Color(0xFFF87171) else Color(0xFF10B981),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            } else {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (state.engineStatus == EngineStatus.BINARY_MISSING) {
                        "Engine unavailable"
                    } else {
                        state.statusDetail
                    },
                    color = Color(0xFF94A3B8),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0xFF21262D))
            )
            Spacer(Modifier.height(6.dp))

            val showPausedStatus = state.recognitionStatus == RecognitionStatus.PAUSED ||
                state.recognitionStatus == RecognitionStatus.LOW_CONFIDENCE ||
                state.recognitionStatus == RecognitionStatus.ERROR
            val confidenceText = "${(state.recognitionConfidence * 100).toInt()}%"
            val engineColor = when (state.engineStatus) {
                EngineStatus.READY, EngineStatus.ANALYZING -> Color(0xFF10B981)
                EngineStatus.STARTING -> Color(0xFFF59E0B)
                EngineStatus.BINARY_MISSING, EngineStatus.ERROR -> Color(0xFFF87171)
                EngineStatus.UNINITIALIZED -> Color(0xFF94A3B8)
            }

            when {
                state.engineStatus == EngineStatus.BINARY_MISSING -> {
                    Text(
                        text = "Engine unavailable",
                        color = Color(0xFFF59E0B),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "ARM64 Stockfish executable is missing from APK.",
                        color = Color(0xFF8B949E),
                        fontSize = 10.sp
                    )
                }
                showPausedStatus || rec == null -> {
                    Text(
                        text = state.statusDetail,
                        color = if (state.recognitionStatus == RecognitionStatus.ERROR) {
                            Color(0xFFF87171)
                        } else {
                            Color(0xFF94A3B8)
                        },
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    OverlayMetricRow(
                        label = "Confidence",
                        value = confidenceText,
                        valueColor = if (state.recognitionConfidence >= 0.70f) Color(0xFF10B981) else Color(0xFFCBD5E1),
                        mono = true
                    )
                    OverlayMetricRow(
                        label = "Engine",
                        value = state.engineStatus.displayLabel,
                        valueColor = engineColor
                    )
                }
                else -> {
                    OverlayMetricRow("Piece", rec.pieceName, valueColor = Color(0xFFF8FAFC))
                    OverlayMetricRow("Move", rec.arrowDisplay, valueColor = Color(0xFF38BDF8), mono = true)
                    OverlayMetricRow("Notation", rec.sanNotation, valueColor = Color(0xFFF8FAFC), mono = true)
                    OverlayMetricRow(
                        label = "Evaluation",
                        value = rec.evaluationText,
                        valueColor = if (rec.evaluationText.startsWith("-")) Color(0xFFF87171) else Color(0xFF10B981),
                        mono = true
                    )
                    OverlayMetricRow("Depth", rec.depth.toString(), valueColor = Color(0xFFCBD5E1), mono = true)
                    OverlayMetricRow(
                        label = "Confidence",
                        value = confidenceText,
                        valueColor = if (state.recognitionConfidence >= 0.70f) Color(0xFF10B981) else Color(0xFFF59E0B),
                        mono = true
                    )
                    OverlayMetricRow(
                        label = "Engine",
                        value = state.engineStatus.displayLabel,
                        valueColor = engineColor
                    )
                }
            }
        }
    }
}

@Composable
private fun OverlayMetricRow(
    label: String,
    value: String,
    valueColor: Color,
    mono: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = Color(0xFF8B949E),
            fontSize = 11.sp
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
