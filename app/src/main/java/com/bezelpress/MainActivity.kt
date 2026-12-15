package com.bezelpress

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bezelpress.overlay.BezelBulgeOverlayView
import com.bezelpress.ui.theme.BezelPressTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val (prefs, worldReadableOk) = BezelConfig.getWritablePrefs(this)
        val initialConfig = BezelConfig.loadFromPrefs(prefs)
        val moduleActive = ModuleStatus.isActivated()

        setContent {
            BezelPressTheme {
                BezelPressScreen(
                    initialConfig = initialConfig,
                    isModuleActivated = moduleActive,
                    isWorldReadable = worldReadableOk,
                    onSaveAndSync = { updated ->
                        BezelConfig.saveToPrefs(prefs, updated)
                        sendReloadBroadcast(updated)
                    }
                )
            }
        }
    }

    private fun sendReloadBroadcast(config: BezelConfig) {
        val intent = Intent(BezelConfig.ACTION_RELOAD_CONFIG).apply {
            setPackage(BezelConfig.SYSTEMUI_PACKAGE)
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            config.writeToIntent(this)
        }
        sendBroadcast(intent)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BezelPressScreen(
    initialConfig: BezelConfig,
    isModuleActivated: Boolean,
    isWorldReadable: Boolean,
    onSaveAndSync: (BezelConfig) -> Unit
) {
    var config by remember { mutableStateOf(initialConfig) }
    var previewOverlayView by remember { mutableStateOf<BezelBulgeOverlayView?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "BezelPress",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Elastic Hardware Button Bezel Bulge",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            val defaults = BezelConfig()
                            config = defaults
                            onSaveAndSync(defaults)
                            scope.launch {
                                snackbarHostState.showSnackbar("Reset to iQOO Neo9 defaults & synced")
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = "Reset defaults"
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Surface(
                tonalElevation = 3.dp,
                shadowElevation = 8.dp
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Button(
                        onClick = {
                            onSaveAndSync(config)
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    if (isModuleActivated) {
                                        "Synced live to SystemUI"
                                    } else {
                                        "Saved locally — activate module in LSPosed & reboot"
                                    }
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = null
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Apply & Sync Now",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ModuleStatusBanner(
                isActivated = isModuleActivated,
                isWorldReadable = isWorldReadable
            )

            InteractivePhonePreviewCard(
                config = config,
                onOverlayCreated = { previewOverlayView = it },
                onTestKeyEvent = { keyCode, action ->
                    previewOverlayView?.onHardwareKeyEvent(keyCode, action)
                }
            )

            // Master enable & Edge Selection
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Enable Bezel Bulge",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Render elastic edge deformation on hardware key presses",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.enabled,
                            onCheckedChange = { config = config.copy(enabled = it) }
                        )
                    }

                    HorizontalDivider()

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Hardware Button Edge",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            val edges = listOf(
                                ScreenEdge.RIGHT to "Right Edge",
                                ScreenEdge.LEFT to "Left Edge"
                            )
                            edges.forEachIndexed { index, (edge, label) ->
                                SegmentedButton(
                                    selected = config.edge == edge,
                                    onClick = { config = config.copy(edge = edge) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = edges.size
                                    )
                                ) {
                                    Text(label)
                                }
                            }
                        }
                    }
                }
            }

            // Button Vertical Position Calibration
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SectionHeader(
                        icon = Icons.Rounded.Tune,
                        title = "Button Y-Position Calibration",
                        subtitle = "Align each bulge precisely with your physical buttons"
                    )

                    CalibrationSlider(
                        label = "Volume Up",
                        valueText = "${(config.volUpYPercent * 100f).roundToInt()}%",
                        value = config.volUpYPercent,
                        valueRange = 0.05f..0.95f,
                        onValueChange = { config = config.copy(volUpYPercent = it) }
                    )

                    CalibrationSlider(
                        label = "Volume Down",
                        valueText = "${(config.volDownYPercent * 100f).roundToInt()}%",
                        value = config.volDownYPercent,
                        valueRange = 0.05f..0.95f,
                        onValueChange = { config = config.copy(volDownYPercent = it) }
                    )

                    CalibrationSlider(
                        label = "Power Button",
                        valueText = "${(config.powerYPercent * 100f).roundToInt()}%",
                        value = config.powerYPercent,
                        valueRange = 0.05f..0.95f,
                        onValueChange = { config = config.copy(powerYPercent = it) }
                    )
                }
            }

            // Shape, Physics & Tactile Feedback
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SectionHeader(
                        icon = Icons.Rounded.Vibration,
                        title = "Shape, Spring Physics & Feedback",
                        subtitle = "Customize indentation depth, spread, speed, and haptics"
                    )

                    CalibrationSlider(
                        label = "Bulge Depth (Width)",
                        valueText = "${config.bulgeDepthDp.roundToInt()} dp",
                        value = config.bulgeDepthDp,
                        valueRange = 4f..28f,
                        onValueChange = { config = config.copy(bulgeDepthDp = it) }
                    )

                    CalibrationSlider(
                        label = "Bulge Spread (Height)",
                        valueText = "${config.bulgeSpreadDp.roundToInt()} dp",
                        value = config.bulgeSpreadDp,
                        valueRange = 40f..160f,
                        onValueChange = { config = config.copy(bulgeSpreadDp = it) }
                    )

                    CalibrationSlider(
                        label = "Spring Speed",
                        valueText = String.format("%.2fx", config.springSpeed),
                        value = config.springSpeed,
                        valueRange = 0.5f..2.0f,
                        onValueChange = { config = config.copy(springSpeed = it) }
                    )

                    HorizontalDivider()

                    ToggleRow(
                        title = "Subtle Edge Rim Highlight",
                        subtitle = "1dp soft inner sheen along the curved bezel indentation",
                        checked = config.showRimHighlight,
                        onCheckedChange = { config = config.copy(showRimHighlight = it) }
                    )

                    ToggleRow(
                        title = "Micro-Haptic Tick",
                        subtitle = "Subtle clock-tick vibration on hardware button press",
                        checked = config.hapticTick,
                        onCheckedChange = { config = config.copy(hapticTick = it) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun ModuleStatusBanner(
    isActivated: Boolean,
    isWorldReadable: Boolean
) {
    val containerColor = if (isActivated) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = if (isActivated) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = if (isActivated) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                contentDescription = null,
                modifier = Modifier.size(28.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isActivated) {
                        "LSPosed Module Active"
                    } else {
                        "LSPosed Module Inactive"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = when {
                        isActivated && isWorldReadable ->
                            "System Framework & SystemUI ready. Live sync via XSharedPreferences."
                        isActivated ->
                            "Module active, but XSharedPreferences is unavailable. Check LSPosed version (>=93)."
                        else ->
                            "Enable BezelPress in LSPosed Manager for System Framework & System UI, then reboot."
                    },
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun InteractivePhonePreviewCard(
    config: BezelConfig,
    onOverlayCreated: (BezelBulgeOverlayView) -> Unit,
    onTestKeyEvent: (Int, Int) -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Live Edge Preview",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Press or hold a test button to feel the spring physics",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Miniature Phone Frame with real BezelBulgeOverlayView embedded
            Box(
                modifier = Modifier
                    .height(270.dp)
                    .aspectRatio(0.49f),
                contentAlignment = Alignment.Center
            ) {
                // External physical hardware button capsules rendered on the phone frame
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val isRight = config.edge == ScreenEdge.RIGHT
                    val pillWidth = 4.dp.toPx()
                    val pillX = if (isRight) size.width - pillWidth else 0f
                    val frameInsetTop = 8.dp.toPx()
                    val usableHeight = size.height - frameInsetTop * 2f

                    fun drawHardwarePill(yPercent: Float, pillHeightDp: Float, color: Color) {
                        val pillH = pillHeightDp.dp.toPx()
                        val cy = frameInsetTop + usableHeight * yPercent
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(pillX, cy - pillH / 2f),
                            size = Size(pillWidth, pillH),
                            cornerRadius = CornerRadius(pillWidth / 2f, pillWidth / 2f)
                        )
                    }

                    drawHardwarePill(config.volUpYPercent, 22f, Color(0xFF94A3B8))
                    drawHardwarePill(config.volDownYPercent, 22f, Color(0xFF94A3B8))
                    drawHardwarePill(config.powerYPercent, 18f, Color(0xFF38BDF8))
                }

                // Phone Bezel & Bright Screen Interior so the AMOLED black bulge contrasts clearly
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 3.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color.Black)
                        .border(2.dp, Color(0xFF334155), RoundedCornerShape(24.dp))
                        .padding(5.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    Color(0xFF38BDF8),
                                    Color(0xFF6366F1),
                                    Color(0xFFEC4899)
                                )
                            )
                        )
                ) {
                    // Punch-hole camera indicator
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 7.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(Color.Black)
                    )

                    // Real BezelBulgeOverlayView executing exact SystemUI Bezier & SpringAnimation code
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            BezelBulgeOverlayView(ctx, isPreviewMode = true).apply {
                                setPreviewParams(scaleFactor = 0.36f, showRestingGuides = true)
                                updateConfig(config)
                                onOverlayCreated(this)
                            }
                        },
                        update = { view ->
                            view.setPreviewParams(scaleFactor = 0.36f, showRestingGuides = true)
                            view.updateConfig(config)
                        }
                    )
                }
            }

            // Interactive Press-and-Hold Test Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HoldTestButton(
                    modifier = Modifier.weight(1f),
                    label = "Test Vol+",
                    icon = Icons.Rounded.VolumeUp,
                    onPressChanged = { pressed ->
                        onTestKeyEvent(
                            KeyEvent.KEYCODE_VOLUME_UP,
                            if (pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
                        )
                    }
                )
                HoldTestButton(
                    modifier = Modifier.weight(1f),
                    label = "Test Vol-",
                    icon = Icons.Rounded.VolumeDown,
                    onPressChanged = { pressed ->
                        onTestKeyEvent(
                            KeyEvent.KEYCODE_VOLUME_DOWN,
                            if (pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
                        )
                    }
                )
                HoldTestButton(
                    modifier = Modifier.weight(1f),
                    label = "Test Power",
                    icon = Icons.Rounded.PowerSettingsNew,
                    onPressChanged = { pressed ->
                        onTestKeyEvent(
                            KeyEvent.KEYCODE_POWER,
                            if (pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun HoldTestButton(
    modifier: Modifier = Modifier,
    label: String,
    icon: ImageVector,
    onPressChanged: (Boolean) -> Unit
) {
    var isPressed by remember { mutableStateOf(false) }

    val bgColor = if (isPressed) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val fgColor = if (isPressed) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }

    Surface(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        isPressed = true
                        onPressChanged(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            isPressed = false
                            onPressChanged(false)
                        }
                    }
                )
            },
        color = bgColor,
        contentColor = fgColor,
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SectionHeader(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CalibrationSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
