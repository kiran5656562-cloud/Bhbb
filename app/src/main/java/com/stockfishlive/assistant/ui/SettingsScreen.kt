package com.stockfishlive.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.stockfishlive.assistant.model.AssistantSettings
import com.stockfishlive.assistant.ui.theme.BgObsidian
import com.stockfishlive.assistant.ui.theme.BorderSubtle
import com.stockfishlive.assistant.ui.theme.SurfaceCard
import com.stockfishlive.assistant.ui.theme.TextPrimary
import com.stockfishlive.assistant.ui.theme.TextSecondary
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AssistantSettings,
    onBack: () -> Unit,
    onUpdateOverlayPosition: (Int, Int) -> Unit,
    onUpdateDepth: (Int) -> Unit,
    onUpdateThreads: (Int) -> Unit,
    onUpdateHashMb: (Int) -> Unit,
    onUpdateConfidenceThreshold: (Float) -> Unit,
    onUpdateAutoAnalyze: (Boolean) -> Unit,
    onUpdateCaptureIntervalMs: (Long) -> Unit
) {
    Scaffold(
        containerColor = BgObsidian,
        topBar = {
            TopAppBar(
                title = { Text("Assistant Settings", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = TextPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = BgObsidian,
                    titleContentColor = TextPrimary
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Engine Configuration
            SettingsGroup(title = "Stockfish Engine") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Automatic analysis", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Run Stockfish automatically when a stable board change is detected.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = settings.autoAnalyze,
                        onCheckedChange = onUpdateAutoAnalyze
                    )
                }

                SettingSlider(
                    label = "Analysis depth",
                    valueText = "${settings.analysisDepth}",
                    value = settings.analysisDepth.toFloat(),
                    range = 8f..26f,
                    steps = 17,
                    onValueChange = { onUpdateDepth(it.roundToInt()) }
                )

                SettingSlider(
                    label = "Engine thread count",
                    valueText = "${settings.engineThreads} threads",
                    value = settings.engineThreads.toFloat(),
                    range = 1f..8f,
                    steps = 6,
                    onValueChange = { onUpdateThreads(it.roundToInt()) }
                )

                Text("Hash memory", style = MaterialTheme.typography.bodyMedium)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(16, 32, 64, 128, 256).forEach { mb ->
                        FilterChip(
                            selected = settings.hashSizeMb == mb,
                            onClick = { onUpdateHashMb(mb) },
                            label = { Text("${mb}MB") }
                        )
                    }
                }
            }

            // Recognition Tuning
            SettingsGroup(title = "Screen Recognition") {
                SettingSlider(
                    label = "Recognition confidence threshold",
                    valueText = "${(settings.confidenceThreshold * 100).roundToInt()}%",
                    value = settings.confidenceThreshold,
                    range = 0.40f..0.95f,
                    steps = 10,
                    onValueChange = onUpdateConfidenceThreshold
                )

                SettingSlider(
                    label = "Capture polling interval",
                    valueText = "${settings.captureIntervalMs} ms",
                    value = settings.captureIntervalMs.toFloat(),
                    range = 250f..1500f,
                    steps = 4,
                    onValueChange = { onUpdateCaptureIntervalMs(((it / 250f).roundToInt() * 250L)) }
                )
            }

            // Floating Window Position
            SettingsGroup(title = "Floating Window Position") {
                SettingSlider(
                    label = "Horizontal offset (X)",
                    valueText = "${settings.overlayX} px",
                    value = settings.overlayX.toFloat(),
                    range = 0f..900f,
                    steps = 0,
                    onValueChange = { onUpdateOverlayPosition(it.roundToInt(), settings.overlayY) }
                )
                SettingSlider(
                    label = "Vertical offset (Y)",
                    valueText = "${settings.overlayY} px",
                    value = settings.overlayY.toFloat(),
                    range = 0f..1800f,
                    steps = 0,
                    onValueChange = { onUpdateOverlayPosition(settings.overlayX, it.roundToInt()) }
                )
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = { onUpdateOverlayPosition(24, 140) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Reset Floating Window Position")
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceCard)
            .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun SettingSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps
        )
    }
}
