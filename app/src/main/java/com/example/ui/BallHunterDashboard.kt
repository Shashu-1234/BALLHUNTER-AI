package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview as CameraPreview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.data.BallRecoverySession
import com.example.ui.theme.*
import com.example.viewmodel.BallHunterViewModel
import com.example.viewmodel.HotspotCandidate
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BallHunterDashboard(viewModel: BallHunterViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // --- State Listeners ---
    val ballType by viewModel.selectedBallType.collectAsState()
    val ballColor by viewModel.selectedBallColor.collectAsState()
    val terrainType by viewModel.selectedTerrain.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val scanProgress by viewModel.scanProgress.collectAsState()
    val capturedFrames by viewModel.capturedFrames.collectAsState()
    val heatmapWeights by viewModel.heatmapWeights.collectAsState()
    val hotspots by viewModel.hotspots.collectAsState()
    val depthProfileGrid by viewModel.depthProfileGrid.collectAsState()
    val segmentationMask by viewModel.segmentationMask.collectAsState()
    val geminiResult by viewModel.geminiResult.collectAsState()
    val isAnalyzingAI by viewModel.isAnalyzingAI.collectAsState()
    val sessions by viewModel.recoverySessions.collectAsState()

    // --- Tab Navigation Options ---
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("Active Scan", "Ground Twin", "AI Analyst", "Spec Sheet", "History")

    // --- Permission Handling for Camera ---
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasCameraPermission = isGranted
    }

    // --- Camera Capture Setup ---
    val cameraExecutor: ExecutorService = remember { Executors.newSingleThreadExecutor() }
    var imageCapture: ImageCapture? by remember { mutableStateOf(null) }

    // --- UI Local Toggles ---
    var showHeatmapOverlay by remember { mutableStateOf(true) }
    var showYoloBoundingBox by remember { mutableStateOf(true) }
    var activeAngleIndex by remember { mutableStateOf(0) }
    val captureAngles = listOf(0, 45, 90)

    // Log feedback message
    var currentLogMessage by remember { mutableStateOf("Ready to scan recovery zone.") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        Text(
                            text = "BALLHUNTER AI™",
                            fontWeight = FontWeight.Black,
                            fontFamily = FontFamily.SansSerif,
                            letterSpacing = 2.sp,
                            color = CyberVolt,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "v2.4.0 ENGINE: YOLO-SAM v9",
                            fontSize = 8.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = SubtitleGray,
                            letterSpacing = 1.sp
                        )
                    }
                },
                actions = {
                    Row(
                        modifier = Modifier
                            .padding(end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "44.2389, -71.5583",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = VisualText
                            )
                            Text(
                                text = "GPS LOCKED (±0.4M)",
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                color = SubtitleGray,
                                letterSpacing = 0.5.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(NeonMuted),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(CyberVolt)
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MatteBlack,
                    titleContentColor = Color.White
                )
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = MatteBlack,
                tonalElevation = 8.dp,
                windowInsets = WindowInsets.navigationBars
            ) {
                tabs.forEachIndexed { index, label ->
                    val selected = selectedTab == index
                    NavigationBarItem(
                        selected = selected,
                        onClick = { selectedTab = index },
                        icon = {
                            Icon(
                                imageVector = when (index) {
                                    0 -> if (selected) Icons.Filled.Grid4x4 else Icons.Outlined.Grid4x4
                                    1 -> if (selected) Icons.Filled.Layers else Icons.Outlined.Layers
                                    2 -> if (selected) Icons.Filled.Psychology else Icons.Outlined.Psychology
                                    3 -> if (selected) Icons.Filled.Description else Icons.Outlined.Description
                                    else -> if (selected) Icons.Filled.History else Icons.Outlined.History
                                },
                                contentDescription = label
                            )
                        },
                        label = {
                            Text(
                                text = label,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MatteBlack,
                            selectedTextColor = CyberVolt,
                            indicatorColor = CyberVolt,
                            unselectedIconColor = SubtitleGray,
                            unselectedTextColor = SubtitleGray
                        )
                    )
                }
            }
        },
        containerColor = DeepObsidian
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // --- TOP PARAMETER CONTROLLER (Always accessible except on docs) ---
            if (selectedTab != 3) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    colors = CardDefaults.cardColors(containerColor = SoftCharcoal),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, NeonMuted)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "TARGET FLIGHT PROFILE",
                                color = SubtitleGray,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp
                            )
                            Text(
                                text = "Parameters dictate probabilistic maps",
                                color = CyberVolt,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Normal
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            // Ball Type Selector
                            Box(modifier = Modifier.weight(1f)) {
                                var expandedType by remember { mutableStateOf(false) }
                                Button(
                                    onClick = { expandedType = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = DeepObsidian),
                                    border = BorderStroke(1.dp, NeonMuted),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth().testTag("ball_type_dropdown")
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(ballType, color = VisualText, fontSize = 11.sp, maxLines = 1)
                                        Icon(Icons.Default.ArrowDropDown, null, tint = CyberVolt, modifier = Modifier.size(12.dp))
                                    }
                                }
                                DropdownMenu(
                                    expanded = expandedType,
                                    onDismissRequest = { expandedType = false },
                                    modifier = Modifier.background(SoftCharcoal)
                                ) {
                                    viewModel.ballTypes.forEach { type ->
                                        DropdownMenuItem(
                                            text = { Text(type, color = VisualText, fontSize = 12.sp) },
                                            onClick = {
                                                viewModel.selectBallType(type)
                                                expandedType = false
                                                currentLogMessage = "Ball signature calibrated: $type."
                                            }
                                        )
                                    }
                                }
                            }

                            // Ball Color Selector
                            Box(modifier = Modifier.weight(1f)) {
                                var expandedColor by remember { mutableStateOf(false) }
                                Button(
                                    onClick = { expandedColor = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = DeepObsidian),
                                    border = BorderStroke(1.dp, NeonMuted),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth().testTag("ball_color_dropdown")
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(ballColor, color = VisualText, fontSize = 11.sp, maxLines = 1)
                                        Icon(Icons.Default.ArrowDropDown, null, tint = CyberVolt, modifier = Modifier.size(12.dp))
                                    }
                                }
                                DropdownMenu(
                                    expanded = expandedColor,
                                    onDismissRequest = { expandedColor = false },
                                    modifier = Modifier.background(SoftCharcoal)
                                ) {
                                    viewModel.ballColors.forEach { color ->
                                        DropdownMenuItem(
                                            text = { Text(color, color = VisualText, fontSize = 12.sp) },
                                            onClick = {
                                                viewModel.selectBallColor(color)
                                                expandedColor = false
                                                currentLogMessage = "Scanning chrominance filters for $color."
                                            }
                                        )
                                    }
                                }
                            }

                            // Terrain Density Selector
                            Box(modifier = Modifier.weight(1f)) {
                                var expandedTerrain by remember { mutableStateOf(false) }
                                Button(
                                    onClick = { expandedTerrain = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = DeepObsidian),
                                    border = BorderStroke(1.dp, NeonMuted),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth().testTag("terrain_dropdown")
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(terrainType, color = VisualText, fontSize = 11.sp, maxLines = 1)
                                        Icon(Icons.Default.ArrowDropDown, null, tint = CyberVolt, modifier = Modifier.size(12.dp))
                                    }
                                }
                                DropdownMenu(
                                    expanded = expandedTerrain,
                                    onDismissRequest = { expandedTerrain = false },
                                    modifier = Modifier.background(SoftCharcoal)
                                ) {
                                    viewModel.terrains.forEach { terrain ->
                                        DropdownMenuItem(
                                            text = { Text(terrain, color = VisualText, fontSize = 12.sp) },
                                            onClick = {
                                                viewModel.selectTerrain(terrain)
                                                expandedTerrain = false
                                                currentLogMessage = "Reconfiguring SVM classification: $terrain."
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // --- MAIN VIEWPORT CORRESPONDING TO SELECTED TAB ---
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(220))
                },
                modifier = Modifier.weight(1f)
            ) { targetTab ->
                when (targetTab) {
                    0 -> ActiveScanView(
                        viewModel = viewModel,
                        hasCameraPermission = hasCameraPermission,
                        requestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        imageCapture = imageCapture,
                        setImageCapture = { imageCapture = it },
                        showHeatmapOverlay = showHeatmapOverlay,
                        setShowHeatmapOverlay = { showHeatmapOverlay = it },
                        showYoloBoundingBox = showYoloBoundingBox,
                        setShowYoloBoundingBox = { showYoloBoundingBox = it },
                        activeAngleIndex = activeAngleIndex,
                        setActiveAngleIndex = { activeAngleIndex = it },
                        captureAngles = captureAngles,
                        currentLogMessage = currentLogMessage,
                        setLogMessage = { currentLogMessage = it },
                        cameraExecutor = cameraExecutor,
                        heatmapWeights = heatmapWeights,
                        hotspots = hotspots,
                        isScanning = isScanning,
                        scanProgress = scanProgress,
                        capturedFrames = capturedFrames
                    )
                    1 -> GroundTwinView(
                        viewModel = viewModel,
                        segmentationMask = segmentationMask,
                        depthProfileGrid = depthProfileGrid,
                        hotspots = hotspots
                    )
                    2 -> GeminiAnalystView(
                        viewModel = viewModel,
                        capturedFrames = capturedFrames,
                        geminiResult = geminiResult,
                        isAnalyzingAI = isAnalyzingAI
                    )
                    3 -> TechnicalSpecSheetView()
                    4 -> HistoricalLogsView(
                        viewModel = viewModel,
                        sessions = sessions
                    )
                }
            }
        }
    }
}

// ==========================================
// VIEW 0: ACTIVE RADAR SCANNING WORKSPACE
// ==========================================
@Composable
fun ActiveScanView(
    viewModel: BallHunterViewModel,
    hasCameraPermission: Boolean,
    requestPermission: () -> Unit,
    imageCapture: ImageCapture?,
    setImageCapture: (ImageCapture) -> Unit,
    showHeatmapOverlay: Boolean,
    setShowHeatmapOverlay: (Boolean) -> Unit,
    showYoloBoundingBox: Boolean,
    setShowYoloBoundingBox: (Boolean) -> Unit,
    activeAngleIndex: Int,
    setActiveAngleIndex: (Int) -> Unit,
    captureAngles: List<Int>,
    currentLogMessage: String,
    setLogMessage: (String) -> Unit,
    cameraExecutor: ExecutorService,
    heatmapWeights: Array<FloatArray>,
    hotspots: List<HotspotCandidate>,
    isScanning: Boolean,
    scanProgress: Float,
    capturedFrames: List<com.example.viewmodel.FusionAngleFrame>
) {
    val coroutineScope = rememberCoroutineScope()
    var cameraModeEnabled by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp)
            .verticalScroll(rememberScrollState())
    ) {
        // --- EDGE VIEWPORT WIDGET ---
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MatteBlack)
                .border(2.dp, if (isScanning) CyberVolt else NeonMuted, RoundedCornerShape(16.dp))
        ) {
            if (cameraModeEnabled && hasCameraPermission) {
                // --- CAMERA INTERFACE ---
                CameraXView(
                    setImageCapture = setImageCapture,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                // --- HIGH-FIDELITY SIMULATOR CANVAS ---
                GroundSimulatorCanvas(isScanning = isScanning, hotspots = hotspots)
            }

            // --- PROBABILISTIC OVERLAYS LAYER ---
            if (showHeatmapOverlay) {
                HeatmapOverlayGrid(weights = heatmapWeights)
            }

            // --- COORDINATE BOUNDING BOX & SAM SEGMENT LINES ---
            if (showYoloBoundingBox) {
                BoundingBoxLabelOverlay(viewModel = viewModel, hotspots = hotspots)
            }

            // --- SCANNING BLIP LINE ANIMATOR ---
            if (isScanning) {
                ScanningRadarBar(progress = scanProgress)
            }

            // --- INFERENCE HUD DATA OVERLAY ---
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 12.dp, top = 48.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Inference Latency Box
                Column(
                    modifier = Modifier
                        .background(Color(0x99000000), RoundedCornerShape(4.dp))
                        .drawBehind {
                            // Left border line
                            val barWidth = 2.dp.toPx()
                            drawLine(
                                color = ActiveLaser,
                                start = androidx.compose.ui.geometry.Offset(0f, 0f),
                                end = androidx.compose.ui.geometry.Offset(0f, size.height),
                                strokeWidth = barWidth
                            )
                        }
                        .padding(start = 8.dp, end = 10.dp, top = 4.dp, bottom = 4.dp)
                ) {
                    Text("INFERENCE LATENCY", fontSize = 7.sp, color = SubtitleGray, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                    Text("12.4ms", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = ActiveLaser, fontWeight = FontWeight.Bold)
                }

                // Occlusion Factor Box
                Column(
                    modifier = Modifier
                        .background(Color(0x99000000), RoundedCornerShape(4.dp))
                        .drawBehind {
                            // Left border line
                            val barWidth = 2.dp.toPx()
                            drawLine(
                                color = RadarScannerPurple,
                                start = androidx.compose.ui.geometry.Offset(0f, 0f),
                                end = androidx.compose.ui.geometry.Offset(0f, size.height),
                                strokeWidth = barWidth
                            )
                        }
                        .padding(start = 8.dp, end = 10.dp, top = 4.dp, bottom = 4.dp)
                ) {
                    Text("OCCLUSION FACTOR", fontSize = 7.sp, color = SubtitleGray, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                    Text("42% (ESTIMATED)", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = RadarScannerPurple, fontWeight = FontWeight.Bold)
                }
            }

            // --- TECHNICAL VIEW HUD PANEL (Top info bar) ---
            HUDStatusBar(
                cameraMode = cameraModeEnabled,
                toggleCameraMode = {
                    if (!hasCameraPermission) {
                        requestPermission()
                    }
                    cameraModeEnabled = !cameraModeEnabled
                },
                hasPermission = hasCameraPermission
            )

            // Dynamic AR distance pointer
            ARCompassOverlay(hotspots = hotspots)
        }

        Spacer(modifier = Modifier.height(12.dp))

        // --- CALIBRATION INTERACTIVE ROW ---
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterToggleButton(
                    text = "Heatmap",
                    active = showHeatmapOverlay,
                    onClick = { setShowHeatmapOverlay(!showHeatmapOverlay) }
                )
                FilterToggleButton(
                    text = "Predictions",
                    active = showYoloBoundingBox,
                    onClick = { setShowYoloBoundingBox(!showYoloBoundingBox) }
                )
            }

            Text(
                text = "Target Lock: ${hotspots.firstOrNull { it.id == 1 }?.coordinateLabel ?: "N/A"}",
                fontSize = 11.sp,
                color = CyberVolt,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // --- WORKSPACE CONSOLE & OPERATIONAL LOG ---
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = SoftCharcoal),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, NeonMuted)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                // Operational Terminal Header
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(CyberVolt, CircleShape)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "EDGE COMPUTING TERMINAL",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.sp,
                            color = SubtitleGray
                        )
                    }
                    Text(
                        text = "Hz: 30f / s",
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        color = ActiveLaser
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Console output log
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(DeepObsidian, RoundedCornerShape(6.dp))
                        .border(1.dp, NeonMuted, RoundedCornerShape(6.dp))
                        .padding(8.dp)
                ) {
                    Text(
                        text = "> $currentLogMessage",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = CyberVolt,
                        lineHeight = 15.sp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Primary Scan Actions Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Start Scan Button
                    Button(
                        onClick = {
                            setLogMessage("Beginning physical ground sweep. Modeling environment height coefficient...")
                            viewModel.startTerrainScan {
                                val topCandidate = hotspots.maxByOrNull { it.confidence }
                                setLogMessage(
                                    "Scan Complete. Top predicted candidate localized at: [${topCandidate?.coordinateLabel ?: "Grid Center"}] with an index factor of ${topCandidate?.confidence ?: 75}%. Real-time SLAM mesh finalized!"
                                )
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CyberVolt),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1.2f)
                            .height(44.dp)
                            .testTag("scan_button"),
                        enabled = !isScanning
                    ) {
                        Icon(Icons.Filled.Camera, null, tint = MatteBlack, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isScanning) "SCANNING..." else "SWEEP GROUND",
                            color = MatteBlack,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 12.sp,
                            letterSpacing = 0.5.sp
                        )
                    }

                    // Save recovery session button
                    Button(
                        onClick = {
                            viewModel.logRecoverySession("RECOVERED")
                            setLogMessage("Success! Lost sports ball recovery recorded into local Room database.")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = DeepObsidian),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, CyberVolt),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("log_success_button")
                    ) {
                        Icon(Icons.Filled.Check, null, tint = CyberVolt, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("SAVED LOG", color = CyberVolt, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // --- ANGLE IMAGE FUSION DESK ---
        Text(
            text = "MULTI-ANGLE GEOMETRIC FUSION (REDUCES SHADOW ENTROPY)",
            fontWeight = FontWeight.Black,
            fontSize = 9.sp,
            letterSpacing = 1.2.sp,
            color = SubtitleGray,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = SoftCharcoal),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, NeonMuted)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = "Snap photos of the cluttered grass from different perspectives (0°, 45°, 90°). " +
                            "Angle fusion compiles the overlapping geometries to eliminate blindspot occlusions.",
                    fontSize = 11.sp,
                    color = VisualText,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                // Select and Capture Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("TARGET ANGLE FILTER", color = SubtitleGray, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            captureAngles.forEachIndexed { i, d ->
                                FilterChip(
                                    selected = activeAngleIndex == i,
                                    onClick = { setActiveAngleIndex(i) },
                                    label = { Text("$d°", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = CyberVolt,
                                        selectedLabelColor = MatteBlack,
                                        labelColor = VisualText
                                    )
                                )
                            }
                        }
                    }

                    // Snap angle button
                    Button(
                        onClick = {
                            if (cameraModeEnabled && hasCameraPermission && imageCapture != null) {
                                setLogMessage("Capturing real frame at ${captureAngles[activeAngleIndex]}°...")
                                // Trigger actual camera snapshot capturing
                                imageCapture.takePicture(
                                    cameraExecutor,
                                    object : ImageCapture.OnImageCapturedCallback() {
                                        override fun onCaptureSuccess(image: ImageProxy) {
                                            val capturedBitmap = imageToBitmap(image)
                                            viewModel.addCapturedFrame(capturedBitmap, captureAngles[activeAngleIndex])
                                            image.close()
                                            coroutineScope.launch {
                                                setLogMessage("Fused perspective added for ${captureAngles[activeAngleIndex]}°. Visual confidence boosted!")
                                            }
                                        }
                                    }
                                )
                            } else {
                                // Simulation fallback
                                setLogMessage("Simulated high-res perspective snapped at ${captureAngles[activeAngleIndex]}°!")
                                viewModel.addCapturedFrame(null, captureAngles[activeAngleIndex])
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ActiveLaser),
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Filled.LinkedCamera, null, tint = MatteBlack, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("CAPTURE ANGLE", color = MatteBlack, fontSize = 11.sp, fontWeight = FontWeight.Black)
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Log of Captured Angle Thumbnails
                HorizontalLogSlider(capturedFrames = capturedFrames, viewModel = viewModel)
            }
        }
    }
}

// ==========================================
// VIEW 1: DIGITAL GROUND TWIN LAYER EXPLORER
// ==========================================
@Composable
fun GroundTwinView(
    viewModel: BallHunterViewModel,
    segmentationMask: Array<IntArray>,
    depthProfileGrid: Array<FloatArray>,
    hotspots: List<HotspotCandidate>
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            text = "DIGITAL GROUND TWIN (SAM DECOMPOSITION)",
            fontWeight = FontWeight.Black,
            fontSize = 9.sp,
            letterSpacing = 1.2.sp,
            color = SubtitleGray,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
        )

        // SAM segmentation mask grid rendering
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = SoftCharcoal),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, NeonMuted)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "SEGMENT BOUNDARY DECOMPOSITION",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = VisualText
                    )
                    Text("Model: Segment Anything v2", fontSize = 9.sp, color = SubtitleGray)
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Custom segmented grid layout
                LazyVerticalGrid(
                    columns = GridCells.Fixed(10),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .background(DeepObsidian, RoundedCornerShape(8.dp))
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    userScrollEnabled = false
                ) {
                    items(100) { index ->
                        val r = index / 10
                        val c = index % 10
                        val maskCode = segmentationMask[r][c]
                        val cellColor = when (maskCode) {
                            0 -> Color(0xFF0F310F) // Grass
                            1 -> Color(0xFF5D4037) // Leaves
                            2 -> Color(0xFF607D8B) // Stone
                            3 -> CyberVolt      // Predicted Ball Spot!
                            else -> Color(0xFF030303) // Shadow zone
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(1.dp))
                                .background(cellColor)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Legends of segmentation
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LegendItem(color = Color(0xFF0F310F), label = "Grass")
                    LegendItem(color = Color(0xFF5D4037), label = "Leaves")
                    LegendItem(color = Color(0xFF607D8B), label = "Stone")
                    LegendItem(color = Color(0xFF030303), label = "Shadow")
                    LegendItem(color = CyberVolt, label = "Ball Spot")
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = "SOIL & VEGETATION DEPTH PROFILES",
            fontWeight = FontWeight.Black,
            fontSize = 9.sp,
            letterSpacing = 1.2.sp,
            color = SubtitleGray,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
        )

        // Depth profile grid visualization
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = SoftCharcoal),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, NeonMuted)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = "Estimates vegetation height offset in cm. Higher densities trigger lower visible contrast, " +
                            "requiring localized vertical search strategies.",
                    fontSize = 11.sp,
                    color = VisualText,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                // Renders depth tiles
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (i in 0 until 5) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            for (j in 0 until 5) {
                                val depthVal = depthProfileGrid[i][j]
                                // Shade matches intensity of depth
                                val tileBg = lerpDepthColor(depthVal)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(tileBg),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${depthVal.toInt()}cm",
                                        color = if (depthVal > 15f) Color.White else MatteBlack,
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Candidate List
        Text(
            text = "PREDICTED LOCAL HOTSPOTS (" + hotspots.size + " LOCKS)",
            fontWeight = FontWeight.Black,
            fontSize = 9.sp,
            letterSpacing = 1.2.sp,
            color = SubtitleGray,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
        )

        hotspots.forEach { candidate ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = SoftCharcoal),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, if (candidate.id == 1) CyberVolt else NeonMuted)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(if (candidate.id == 1) CyberVolt else DeepObsidian),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = candidate.coordinateLabel,
                                fontWeight = FontWeight.Black,
                                color = if (candidate.id == 1) MatteBlack else ActiveLaser,
                                fontSize = 14.sp
                            )
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column {
                            Text(
                                text = candidate.layerType,
                                fontWeight = FontWeight.Bold,
                                color = VisualText,
                                fontSize = 12.sp
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Depth: ${(candidate.depthOffsetMeters * 100).toInt()}cm", fontSize = 10.sp, color = SubtitleGray)
                                Text("Contrast: ${(candidate.visualContrastScore * 100).toInt()}%", fontSize = 10.sp, color = SubtitleGray)
                            }
                        }
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "${candidate.confidence}%",
                            fontWeight = FontWeight.Black,
                            fontSize = 16.sp,
                            color = if (candidate.confidence > 75) CyberVolt else ActiveLaser
                        )
                        Text(
                            text = if (candidate.id == 1) "LOCK" else "NOISE",
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (candidate.id == 1) CyberVolt else SubtitleGray,
                            letterSpacing = 1.sp
                        )
                    }
                }
            }
        }
    }
}

// Helper to interpolate depth colors
fun lerpDepthColor(depth: Float): Color {
    val norm = (depth / 25f).coerceIn(0f, 1f)
    // Interp from Soft Lawn green to Dark Jungle green
    val r = (0 + (norm * 140)).toInt()
    val g = (170 - (norm * 150)).toInt()
    val b = (85 - (norm * 70)).toInt()
    return Color(r, g, b)
}

@Composable
fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(color)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(label, color = VisualText, fontSize = 9.sp)
    }
}

// ==========================================
// VIEW 2: INTERACTIVE AI FIELD ANALYST (GEMINI)
// ==========================================
@Composable
fun GeminiAnalystView(
    viewModel: BallHunterViewModel,
    capturedFrames: List<com.example.viewmodel.FusionAngleFrame>,
    geminiResult: String?,
    isAnalyzingAI: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            text = "GEMINI COGNITIVE FIELD CLASSIFICATION",
            fontWeight = FontWeight.Black,
            fontSize = 9.sp,
            letterSpacing = 1.2.sp,
            color = SubtitleGray,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = SoftCharcoal),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, NeonMuted)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = "Submit live environmental snapshots to the Gemini LLM for deep computer-vision analysis " +
                            "on leaf patterns, grass clutter densities, physical light gradients, and specialized recovery recommendations.",
                    fontSize = 11.sp,
                    color = VisualText,
                    lineHeight = 15.sp
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Dynamic selector of snapped frame to analyze
                Text("SELECT SNAPPED PERSPECTIVE FOR AI ANALYSIS", color = SubtitleGray, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                
                Spacer(modifier = Modifier.height(6.dp))

                if (capturedFrames.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .border(1.dp, NeonMuted, RoundedCornerShape(8.dp))
                            .background(DeepObsidian),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No snapshots captured yet. Go to Scan to snap some photos!",
                            fontSize = 11.sp,
                            color = SubtitleGray
                        )
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        capturedFrames.forEach { frame ->
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .border(1.dp, ActiveLaser, RoundedCornerShape(6.dp))
                                    .background(DeepObsidian)
                                    .padding(8.dp)
                            ) {
                                Column {
                                    Text("SNAP #${frame.id}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = ActiveLaser)
                                    Text("Angle: ${frame.angleDegrees}°", fontSize = 9.sp, color = SubtitleGray)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // API Action Trigger
                Button(
                    onClick = {
                        val activeFrameBitmap = capturedFrames.firstOrNull()?.bitmap
                        viewModel.analyzeFieldWithAI(activeFrameBitmap)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CyberVolt),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .testTag("analyze_ai_button"),
                    enabled = !isAnalyzingAI
                ) {
                    if (isAnalyzingAI) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = MatteBlack, strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("AI DECONSTRUCTING SCENE...", color = MatteBlack, fontSize = 12.sp, fontWeight = FontWeight.Black)
                    } else {
                        Icon(Icons.Filled.Psychology, null, tint = MatteBlack, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("RUN GEMINI ANALYSIS", color = MatteBlack, fontSize = 12.sp, fontWeight = FontWeight.Black)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // AI Response Dashboard Box
                Text("GEMINI EXAMINING FIELD RECOVERY LOG REPORT", color = SubtitleGray, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                
                Spacer(modifier = Modifier.height(6.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp)
                        .background(DeepObsidian, RoundedCornerShape(8.dp))
                        .border(1.dp, NeonMuted, RoundedCornerShape(8.dp))
                        .padding(12.dp)
                ) {
                    if (geminiResult != null) {
                        Text(
                            text = geminiResult!!,
                            color = VisualText,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    } else if (isAnalyzingAI) {
                        Column(
                            modifier = Modifier.fillMaxWidth().align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "Segmenting vegetation profiles...",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = ActiveLaser
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "Running probabilistic occlusion weights...",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = SubtitleGray
                            )
                        }
                    } else {
                        Text(
                            text = "> Waiting for pipeline trigger. Ensure Gemini API key is configured.",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = SubtitleGray,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                }
            }
        }
    }
}

// Inline dependencies spacer helper
private fun inlineDependencies() = Modifier

// ==========================================
// VIEW 3: SYSTEM SPECIFICATIONS & ARCHITECTURE DOCS
// ==========================================
@Composable
fun TechnicalSpecSheetView() {
    val specItems = listOf(
        SpecSection(
            "1. MOBILE ARCHITECTURE ENGINES",
            "Full architectural configuration of BALLHUNTER AI™ including: " +
                    "• Multi-layer state processing implemented using Jetpack Compose dynamic rendering.\n" +
                    "• Edge-optimized CameraX integration leveraging concurrent camera frame handlers.\n" +
                    "• Local Database integration utilizing Room Persistence architectures to log user recoveries offline.\n" +
                    "• Custom Thread Pools: Multi-threaded image processing pipelines to run local segmentation logic."
        ),
        SpecSection(
            "2. BACKEND ARCHITECTURE & CLOUD ENGINE",
            "Hybrid backend layout tailored for fast outer sports recoveries: " +
                    "• High-availability FastAPI server nodes deployed on GCP cloud infrastructure.\n" +
                    "• Scalable Cloud SQL schemas to log historical visual sweeps.\n" +
                    "• Redis caching cluster layers designed to store localized search region probability densities.\n" +
                    "• WebSockets connections to feed live frame sequences into remote central deep learning clusters."
        ),
        SpecSection(
            "3. COMPUTER VISION AI PIPELINE",
            "The multi-stage inference sequence when recovering sports objects:\n" +
                    "• Pre-processing: Edge-aligned color contrast correction and adaptive illumination matrices.\n" +
                    "• YOLO Segmenter: Deep bounding-box predictors targeting visible / partially unmasked spheres.\n" +
                    "• SAM v2 Encoder: Segment Anything Model to outline overlapping foliage, rocks, and mud shadows.\n" +
                    "• Geometry Fusion: Merges pixel classifications across multiple look angles to resolve shadows."
        ),
        SpecSection(
            "4. DATA COLLECTION STRATEGY",
            "Building our high-precision sports retrieval dataset:\n" +
                    "• Multimodal collection: Image captures across golf courses, parks, and leaf trails.\n" +
                    "• Variating variables: Captures of balls (golf, cricket, soccer) with different depths and colors.\n" +
                    "• Occlusion labeling: Label annotations classifying visible ratios (10%, 40%, 80% shadow masks)."
        ),
        SpecSection(
            "5. MONETIZATION STRATEGIES",
            "Value capture and commercialization frameworks:\n" +
                    "• B2C Subscriptions: Pro tier with detailed terrain heatmaps and Gemini cloud analysis.\n" +
                    "• B2B Licenses: Course operators lease specialized twin solutions to map course speedups.\n" +
                    "• Integrated marketplace: Buy recovery equipment, tools, and high-viz sports ball bundles."
        )
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            text = "BALLHUNTER AI INDUSTRIAL SPEC CONSOLE",
            fontWeight = FontWeight.Black,
            fontSize = 9.sp,
            letterSpacing = 1.2.sp,
            color = SubtitleGray,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
        )

        specItems.forEach { section ->
            var expanded by remember { mutableStateOf(false) }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clickable { expanded = !expanded },
                colors = CardDefaults.cardColors(containerColor = SoftCharcoal),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, if (expanded) CyberVolt else NeonMuted)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = section.title,
                            fontWeight = FontWeight.Black,
                            color = if (expanded) CyberVolt else VisualText,
                            fontSize = 11.sp,
                            letterSpacing = 0.5.sp
                        )
                        Icon(
                            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = if (expanded) CyberVolt else SubtitleGray,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    if (expanded) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Divider(color = NeonMuted, thickness = 1.dp)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = section.detail,
                            fontSize = 11.sp,
                            color = VisualText,
                            lineHeight = 16.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}

data class SpecSection(val title: String, val detail: String)

// ==========================================
// VIEW 4: HISTORICAL LOGS (ROOM PERSISTENCE)
// ==========================================
@Composable
fun HistoricalLogsView(
    viewModel: BallHunterViewModel,
    sessions: List<BallRecoverySession>
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp)
    ) {
        // --- SUMMARY STATS BOARD ---
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            colors = CardDefaults.cardColors(containerColor = SoftCharcoal),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, NeonMuted)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("TOTAL SWEEPS", color = SubtitleGray, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Text("${sessions.size}", color = CyberVolt, fontSize = 20.sp, fontWeight = FontWeight.Black)
                }
                VerticalDivider(color = NeonMuted, modifier = Modifier.height(30.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("AVG CONFIDENCE", color = SubtitleGray, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    val avgConf = if (sessions.isNotEmpty()) sessions.map { it.confidenceScore }.average().toInt() else 0
                    Text("$avgConf%", color = ActiveLaser, fontSize = 20.sp, fontWeight = FontWeight.Black)
                }
                VerticalDivider(color = NeonMuted, modifier = Modifier.height(30.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("FUSION RATIO", color = SubtitleGray, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    val avgAngles = if (sessions.isNotEmpty()) sessions.map { it.fusionAnglesCount }.average() else 0.0
                    Text(String.format("%.1f", avgAngles), color = VisualText, fontSize = 20.sp, fontWeight = FontWeight.Black)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SAVED TARGET RECOVERIES (" + sessions.size + ")",
                fontWeight = FontWeight.Black,
                fontSize = 9.sp,
                letterSpacing = 1.2.sp,
                color = SubtitleGray
            )

            if (sessions.isNotEmpty()) {
                TextButton(
                    onClick = { viewModel.clearAllSessions() },
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("CLEAR ALL", color = ThermalHotspot, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (sessions.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.HistoryToggleOff, null, tint = SubtitleGray, modifier = Modifier.size(48.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("No recovery sweeps recorded offline yet.", color = SubtitleGray, fontSize = 12.sp)
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(sessions) { session ->
                    val dateStr = remember(session.timestamp) {
                        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                        sdf.format(Date(session.timestamp))
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = SoftCharcoal),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, NeonMuted)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = "${session.ballColor} ${session.ballType}",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        color = VisualText
                                    )
                                    Text(
                                        text = "Terrain: ${session.terrainType} • $dateStr",
                                        fontSize = 10.sp,
                                        color = SubtitleGray
                                    )
                                }

                                Text(
                                    text = "${session.confidenceScore}%",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 15.sp,
                                    color = CyberVolt
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = session.notes,
                                    fontSize = 10.sp,
                                    color = VisualText,
                                    modifier = Modifier.weight(1.2f)
                                )

                                IconButton(
                                    onClick = { viewModel.deleteSession(session) },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Delete entry",
                                        tint = ThermalHotspot,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ==========================================
// SUB-COMPOSABLES & HUD ASSETS
// ==========================================

@Composable
fun FilterToggleButton(text: String, active: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (active) CyberVolt else DeepObsidian
        ),
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, if (active) CyberVolt else NeonMuted),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        modifier = Modifier.height(28.dp)
    ) {
        Text(
            text = text,
            color = if (active) MatteBlack else SubtitleGray,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun HUDStatusBar(
    cameraMode: Boolean,
    toggleCameraMode: () -> Unit,
    hasPermission: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(MatteBlack, Color.Transparent)))
            .padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(Color.Red, CircleShape)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "LIVE SPECTRAL LINK",
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }

        // Camera mode toggle switcher
        Button(
            onClick = toggleCameraMode,
            colors = ButtonDefaults.buttonColors(containerColor = SoftCharcoal),
            shape = RoundedCornerShape(4.dp),
            border = BorderStroke(1.dp, CyberVolt),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            modifier = Modifier.height(26.dp)
        ) {
            Icon(
                imageVector = if (cameraMode) Icons.Default.Videocam else Icons.Default.VideocamOff,
                contentDescription = null,
                tint = CyberVolt,
                modifier = Modifier.size(12.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = if (cameraMode && hasPermission) "CAMERA LIVE" else "USE MOCK VIEW",
                color = CyberVolt,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun BoundingBoxLabelOverlay(viewModel: BallHunterViewModel, hotspots: List<HotspotCandidate>) {
    val primaryCandidate = hotspots.firstOrNull { it.id == 1 } ?: return
    val ballType by viewModel.selectedBallType.collectAsState()
    val ballColor by viewModel.selectedBallColor.collectAsState()

    // Transform grid mapping to canvas percentage coords
    val scaleX = (primaryCandidate.gridX * 60).dp
    val scaleY = (primaryCandidate.gridY * 60).dp

    Box(
        modifier = Modifier
            .offset(x = scaleX + 16.dp, y = scaleY + 54.dp)
            .size(100.dp)
            .drawBehind {
                val lineColor = CyberVolt
                val strokeWidth = 3.dp.toPx()
                val lineLen = 14.dp.toPx()

                // Top-Left corner bracket
                drawLine(lineColor, start = androidx.compose.ui.geometry.Offset(-2.dp.toPx(), -2.dp.toPx()), end = androidx.compose.ui.geometry.Offset(-2.dp.toPx() + lineLen, -2.dp.toPx()), strokeWidth)
                drawLine(lineColor, start = androidx.compose.ui.geometry.Offset(-2.dp.toPx(), -2.dp.toPx()), end = androidx.compose.ui.geometry.Offset(-2.dp.toPx(), -2.dp.toPx() + lineLen), strokeWidth)

                // Bottom-Right corner bracket
                drawLine(lineColor, start = androidx.compose.ui.geometry.Offset(size.width + 2.dp.toPx(), size.height + 2.dp.toPx()), end = androidx.compose.ui.geometry.Offset(size.width + 2.dp.toPx() - lineLen, size.height + 2.dp.toPx()), strokeWidth)
                drawLine(lineColor, start = androidx.compose.ui.geometry.Offset(size.width + 2.dp.toPx(), size.height + 2.dp.toPx()), end = androidx.compose.ui.geometry.Offset(size.width + 2.dp.toPx(), size.height + 2.dp.toPx() - lineLen), strokeWidth)
            }
            .border(2.dp, CyberVolt, RoundedCornerShape(8.dp))
            .background(Color(0x1B10B981), RoundedCornerShape(8.dp))
    ) {
        // Top solid label
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(x = 0.dp, y = (-18).dp)
                .background(CyberVolt, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                text = "CONF: ${primaryCandidate.confidence}.4%",
                color = Color.Black,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }

        // Bottom label details
        Text(
            text = "TARGET: ${ballType.uppercase()} (${ballColor.uppercase()})",
            color = CyberVolt,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset(x = 4.dp, y = 18.dp)
        )
    }
}

@Composable
fun BoxScope.ARCompassOverlay(hotspots: List<HotspotCandidate>) {
    val primaryCandidate = hotspots.firstOrNull { it.id == 1 } ?: return
    Box(
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(12.dp)
            .background(Color(0x88050605), RoundedCornerShape(8.dp))
            .border(1.dp, ActiveLaser, RoundedCornerShape(8.dp))
            .padding(6.dp)
    ) {
        Column(horizontalAlignment = Alignment.End) {
            Text("AR NAV POINTER", fontSize = 7.sp, color = SubtitleGray, fontWeight = FontWeight.Bold)
            Text("GRID PIN: ${primaryCandidate.coordinateLabel}", fontSize = 9.sp, color = ActiveLaser, fontWeight = FontWeight.Black)
            Text("DIST: ${primaryCandidate.depthOffsetMeters + 0.5f}m", fontSize = 8.sp, color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun HeatmapOverlayGrid(weights: Array<FloatArray>) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 45.dp, bottom = 45.dp, start = 12.dp, end = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        for (i in 0 until 5) {
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                for (j in 0 until 5) {
                    val w = weights[i][j].coerceIn(0f, 1f)
                    val alphaColor = Color(
                        red = 1f,
                        green = (1f - w),
                        blue = 0f,
                        alpha = w * 0.45f
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1.3f)
                            .padding(1.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(alphaColor)
                    )
                }
            }
        }
    }
}

@Composable
fun GroundSimulatorCanvas(isScanning: Boolean, hotspots: List<HotspotCandidate>) {
    val infiniteTransition = rememberInfiniteTransition()
    val scanAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(4000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        // Background terrain pattern representation
        drawRect(color = Color(0xFF0F220F))

        // Grid lines drawing
        val gridStepX = w / 5
        val gridStepY = h / 5
        for (i in 1 until 5) {
            drawLine(
                color = Color(0x33CCFF00),
                start = androidx.compose.ui.geometry.Offset(i * gridStepX, 0f),
                end = androidx.compose.ui.geometry.Offset(i * gridStepX, h),
                strokeWidth = 1f
            )
            drawLine(
                color = Color(0x33CCFF00),
                start = androidx.compose.ui.geometry.Offset(0f, i * gridStepY),
                end = androidx.compose.ui.geometry.Offset(w, i * gridStepY),
                strokeWidth = 1f
            )
        }

        // Radar Sweep Circle Arc Guidelines
        drawCircle(
            color = Color(0x4400E5FF),
            center = androidx.compose.ui.geometry.Offset(w / 2, h / 2),
            radius = w / 3,
            style = Stroke(width = 2f)
        )

        // Draw animated scanning sweeps
        if (isScanning) {
            val radAngle = Math.toRadians(scanAngle.toDouble())
            val lineEndX = (w / 2) + (w / 3) * cos(radAngle).toFloat()
            val lineEndY = (h / 2) + (w / 3) * sin(radAngle).toFloat()
            drawLine(
                color = Color(0xFFCCFF00),
                start = androidx.compose.ui.geometry.Offset(w / 2, h / 2),
                end = androidx.compose.ui.geometry.Offset(lineEndX, lineEndY),
                strokeWidth = 4f
            )
        }

        // Draw structural landmarks of foliage
        drawCircle(
            color = Color(0x661A3C1A),
            center = androidx.compose.ui.geometry.Offset(w * 0.2f, h * 0.3f),
            radius = 35f
        )
        drawCircle(
            color = Color(0x661A3C1A),
            center = androidx.compose.ui.geometry.Offset(w * 0.8f, h * 0.7f),
            radius = 50f
        )
    }
}

@Composable
fun ScanningRadarBar(progress: Float) {
    val factor = progress.coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.04f)
            .offset(y = 300.dp * factor)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.Transparent,
                        CyberVolt,
                        Color.Transparent
                    )
                )
            )
    )
}

@Composable
fun CameraXView(
    setImageCapture: (ImageCapture) -> Unit,
    modifier: Modifier = Modifier
) {
    val localCtx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current

    val viewFinder = remember { PreviewView(localCtx) }

    LaunchedEffect(Unit) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(localCtx)
        cameraProviderFuture.addListener({
            val provider = cameraProviderFuture.get()
            val cameraPreview = CameraPreview.Builder().build().also {
                it.surfaceProvider = viewFinder.surfaceProvider
            }

            val cap = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()
            setImageCapture(cap)

            val selector = CameraSelector.DEFAULT_BACK_CAMERA

            try {
                provider.unbindAll()
                provider.bindToLifecycle(lifecycle, selector, cameraPreview, cap)
            } catch (e: Exception) {
                // error handling
            }
        }, ContextCompat.getMainExecutor(localCtx))
    }

    AndroidView(
        factory = { viewFinder },
        modifier = modifier
    )
}

@Composable
fun HorizontalLogSlider(
    capturedFrames: List<com.example.viewmodel.FusionAngleFrame>,
    viewModel: BallHunterViewModel
) {
    if (capturedFrames.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(80.dp)
                .background(DeepObsidian, RoundedCornerShape(8.dp))
                .border(1.dp, NeonMuted, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.LinkedCamera, null, tint = SubtitleGray, modifier = Modifier.size(24.dp))
                Spacer(modifier = Modifier.height(4.dp))
                Text("Capture points to initiate fusion model...", fontSize = 10.sp, color = SubtitleGray)
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            capturedFrames.forEach { frame ->
                Box(
                    modifier = Modifier
                        .size(100.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(DeepObsidian)
                        .border(1.dp, ActiveLaser, RoundedCornerShape(8.dp))
                ) {
                    if (frame.bitmap != null) {
                        Image(
                            bitmap = frame.bitmap.asImageBitmap(),
                            contentDescription = "Angle image",
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        // Procedural representation pattern of grass grid
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .drawBehind {
                                    drawRect(color = Color(0xFF0D1C0D))
                                    drawLine(
                                        color = CyberVolt,
                                        start = androidx.compose.ui.geometry.Offset(0f, size.height),
                                        end = androidx.compose.ui.geometry.Offset(size.width, 0f),
                                        strokeWidth = 2f
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "PERSPECTIVE",
                                color = CyberVolt,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color(0xCC050605))
                            .padding(2.dp)
                    ) {
                        Text(
                            text = "${frame.angleDegrees}° Snap #${frame.id}",
                            color = Color.White,
                            fontSize = 8.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Button to reset fusion sequences
            Box(
                modifier = Modifier
                    .size(100.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(SoftCharcoal)
                    .border(1.dp, ThermalHotspot, RoundedCornerShape(8.dp))
                    .clickable { viewModel.clearCapturedFrames() },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.Refresh, null, tint = ThermalHotspot)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("RESET FUSION", color = ThermalHotspot, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// Convert Camera Image to local system Bitmap
fun imageToBitmap(image: ImageProxy): Bitmap {
    val buffer = image.planes[0].buffer
    val bytes = ByteArray(buffer.capacity())
    buffer.get(bytes)
    val original = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    
    // Rotate to match device positioning
    val matrix = Matrix()
    matrix.postRotate(image.imageInfo.rotationDegrees.toFloat())
    return Bitmap.createBitmap(original, 0, 0, original.width, original.height, matrix, true)
}
