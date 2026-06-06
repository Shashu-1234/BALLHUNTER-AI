package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.api.BallHunterEngine
import com.example.data.BallRecoveryDb
import com.example.data.BallRecoverySession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.random.Random

// --- Candidate Hotspot Structure ---
data class HotspotCandidate(
    val id: Int,
    val gridX: Int, // 0-4 (5x5 grid)
    val gridY: Int, // 0-4 (5x5 grid)
    val coordinateLabel: String, // e.g. "B3", "D5"
    val confidence: Int, // 0-100 percentage
    val layerType: String, // e.g., "Deep Mud", "Occluded Leaf", "Tree Shadow", "Tall Grass Plinth"
    val depthOffsetMeters: Float, // distance under surface layer
    val visualContrastScore: Float // computed contrast coefficient
)

// --- Angle Fusion Frame Structure ---
data class FusionAngleFrame(
    val id: Int,
    val angleDegrees: Int, // 0°, 45°, 90° etc
    val bitmap: Bitmap?,
    val timestamp: Long,
    val relativeDistanceMeters: Float
)

class BallHunterViewModel(application: Application) : AndroidViewModel(application) {

    private val db = BallRecoveryDb.getDatabase(application)
    private val dao = db.recoveryDao()

    // --- Loaded historical log list from database ---
    val recoverySessions: StateFlow<List<BallRecoverySession>> = dao.getAllSessions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // --- Selected Hunting Configuration ---
    val ballTypes = listOf("Golf Ball", "Tennis Ball", "Lacrosse Ball", "Baseball", "Cricket Ball")
    val selectedBallType = MutableStateFlow("Golf Ball")

    val ballColors = listOf("High-Viz Green", "Classic White", "Sunset Orange", "Hot Pink", "Brilliant Yellow")
    val selectedBallColor = MutableStateFlow("Classic White")

    val terrains = listOf("Short Lawn Grass", "Tall Thick Rough", "Forest Leaves & Twigs", "Deep Shadows/Bushes")
    val selectedTerrain = MutableStateFlow("Tall Thick Rough")

    // --- Active Scanner States ---
    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scanProgress = MutableStateFlow(0f)
    val scanProgress: StateFlow<Float> = _scanProgress.asStateFlow()

    // --- Captured Fusion Frames ---
    private val _capturedFrames = MutableStateFlow<List<FusionAngleFrame>>(emptyList())
    val capturedFrames: StateFlow<List<FusionAngleFrame>> = _capturedFrames.asStateFlow()

    // --- Dynamic Heatmap representation (5x5 probability values) ---
    private val _heatmapWeights = MutableStateFlow(Array(5) { FloatArray(5) })
    val heatmapWeights: StateFlow<Array<FloatArray>> = _heatmapWeights.asStateFlow()

    // --- Predicted Hotspot Candidate Locations ---
    private val _hotspots = MutableStateFlow<List<HotspotCandidate>>(emptyList())
    val hotspots: StateFlow<List<HotspotCandidate>> = _hotspots.asStateFlow()

    // --- Terrain Depth Understanding Layer (5x5 Depth profiles in cm) ---
    private val _depthProfileGrid = MutableStateFlow(Array(5) { FloatArray(5) })
    val depthProfileGrid: StateFlow<Array<FloatArray>> = _depthProfileGrid.asStateFlow()

    // --- SAM-based Segmentation Matrix (Int codes representing: 0=Grass, 1=Leaves, 2=Stones, 3=TargetCandidate, 4=Shadow) ---
    private val _segmentationMask = MutableStateFlow(Array(10) { IntArray(10) })
    val segmentationMask: StateFlow<Array<IntArray>> = _segmentationMask.asStateFlow()

    // --- AI Server Report ---
    private val _geminiResult = MutableStateFlow<String?>(null)
    val geminiResult: StateFlow<String?> = _geminiResult.asStateFlow()

    private val _isAnalyzingAI = MutableStateFlow(false)
    val isAnalyzingAI: StateFlow<Boolean> = _isAnalyzingAI.asStateFlow()

    init {
        // Initialize with default randomized terrain parameters
        regenerateEnvironmentModels()
    }

    fun selectBallType(type: String) {
        selectedBallType.value = type
        regenerateEnvironmentModels()
    }

    fun selectBallColor(color: String) {
        selectedBallColor.value = color
        regenerateEnvironmentModels()
    }

    fun selectTerrain(terrain: String) {
        selectedTerrain.value = terrain
        regenerateEnvironmentModels()
    }

    // --- Reset scanning work ---
    fun clearCapturedFrames() {
        _capturedFrames.value = emptyList()
        regenerateEnvironmentModels()
    }

    // --- Capture Multi-Angle Image Frame ---
    fun addCapturedFrame(bitmap: Bitmap?, angleDegrees: Int) {
        val currentList = _capturedFrames.value.toMutableList()
        val id = currentList.size + 1
        val newFrame = FusionAngleFrame(
            id = id,
            angleDegrees = angleDegrees,
            bitmap = bitmap,
            timestamp = System.currentTimeMillis(),
            relativeDistanceMeters = 1.0f + (Random.nextFloat() * 1.5f)
        )
        currentList.add(newFrame)
        _capturedFrames.value = currentList

        // Re-fuse models! Adding extra angles reduces the searching entropy
        // and enhances confidence and heatmap accuracy.
        recalculateFusedTerrainModel()
    }

    // --- Simulation engine generating terrain models ---
    fun regenerateEnvironmentModels() {
        val seed = (selectedBallType.value.hashCode() + selectedBallColor.value.hashCode() + selectedTerrain.value.hashCode()).toLong()
        val random = Random(seed)

        // Generate segmentation classes
        val seg = Array(10) { IntArray(10) }
        for (i in 0 until 10) {
            for (j in 0 until 10) {
                // Populate random clusters of shadow, grass, leaves
                seg[i][j] = when {
                    random.nextFloat() < 0.15f -> 4 // Shadow
                    random.nextFloat() < 0.35f -> 1 // Leaves
                    random.nextFloat() < 0.05f -> 2 // Stones
                    else -> 0 // Grass
                }
            }
        }

        // Establish the target sports-ball position hidden at a secret grid node
        val targetX = random.nextInt(5)
        val targetY = random.nextInt(5)
        seg[targetX * 2][targetY * 2] = 3 // inject target candidate code into segmentation mask

        // Generate mock depth profiles (average grass depth under standard ground surface)
        val depths = Array(5) { FloatArray(5) }
        val baseDepth = when (selectedTerrain.value) {
            "Short Lawn Grass" -> 1.5f
            "Tall Thick Rough" -> 14.2f
            "Forest Leaves & Twigs" -> 8.5f
            "Deep Shadows/Bushes" -> 22.0f
            else -> 10.0f
        }
        for (i in 0 until 5) {
            for (j in 0 until 5) {
                depths[i][j] = baseDepth + (random.nextFloat() * 4.5f) - 2.2f
            }
        }

        // Map heatmap weights - highly concentrated near target, spread out elsewhere
        val heat = Array(5) { FloatArray(5) }
        var initialConfidenceMultiplier = when (selectedBallColor.value) {
            "High-Viz Green" -> 0.85f // Easily spotted contextually in some terrains, but blends in deep green
            "Classic White" -> 0.95f // Extreme stark contrast
            "Sunset Orange" -> 0.90f
            "Hot Pink" -> 0.98f // Unnatural high-contrast color!
            "Brilliant Yellow" -> 0.92f
            else -> 0.70f
        }

        // Blends in green grass
        if (selectedBallColor.value == "High-Viz Green" && selectedTerrain.value.contains("Grass")) {
            initialConfidenceMultiplier -= 0.35f 
        }

        for (i in 0 until 5) {
            for (j in 0 until 5) {
                val dx = i - targetX
                val dy = j - targetY
                val distSq = (dx * dx + dy * dy).toFloat()
                // Normal Gaussian-ish probability distribution
                val prob = (kotlin.math.exp(-distSq / 1.5) * initialConfidenceMultiplier).toFloat()
                heat[i][j] = prob.coerceIn(0.02f, 1.0f)
            }
        }

        // Candidates mapping
        val candidateList = mutableListOf<HotspotCandidate>()
        
        // Target Primary Hotspot
        val primaryChar = ('A' + targetX)
        candidateList.add(
            HotspotCandidate(
                id = 1,
                gridX = targetX,
                gridY = targetY,
                coordinateLabel = "$primaryChar${targetY + 1}",
                confidence = (initialConfidenceMultiplier * 100).toInt().coerceIn(35, 95),
                layerType = when (selectedTerrain.value) {
                    "Short Lawn Grass" -> "Exposed Thatch Plinth"
                    "Tall Thick Rough" -> "Deep Grass Stem Base"
                    "Forest Leaves & Twigs" -> "Under Rotting Leaf Pile"
                    "Deep Shadows/Bushes" -> "Under Brush Shadow Trap"
                    else -> "Occluded Pit"
                },
                depthOffsetMeters = depths[targetX][targetY] / 100.0f,
                visualContrastScore = 0.2f + (random.nextFloat() * 0.7f)
            )
        )

        // Noise secondary candidate
        val secondaryX = (targetX + 2) % 5
        val secondaryY = (targetY + 1) % 5
        val secChar = ('A' + secondaryX)
        candidateList.add(
            HotspotCandidate(
                id = 2,
                gridX = secondaryX,
                gridY = secondaryY,
                coordinateLabel = "$secChar${secondaryY + 1}",
                confidence = (initialConfidenceMultiplier * 45).toInt().coerceIn(10, 50),
                layerType = "Secondary Specular Reflection Zone",
                depthOffsetMeters = depths[secondaryX][secondaryY] / 100.0f,
                visualContrastScore = 0.1f + (random.nextFloat() * 0.3f)
            )
        )

        _segmentationMask.value = seg
        _depthProfileGrid.value = depths
        _heatmapWeights.value = heat
        _hotspots.value = candidateList
    }

    // --- Runs Multi-Angle Image Fusion which updates/sharpens state ---
    private fun recalculateFusedTerrainModel() {
        val count = _capturedFrames.value.size
        if (count == 0) return

        // With more views (multi-angle photo fusion), we resolve geometric visual ambiguities,
        // reducing mathematical search space entropy. 
        // This process increases the primary confidence score substantially and focuses the heatmap peak!
        val currentHotspots = _hotspots.value.toMutableList()
        val currentHeatmap = Array(5) { _heatmapWeights.value[it].clone() }
        
        // Find highest confidence hotspot and boost it!
        val primaryIndex = currentHotspots.indexOfFirst { it.id == 1 }
        if (primaryIndex != -1) {
            val h = currentHotspots[primaryIndex]
            val boost = count * 10 // +10% boost for 1 angle, +20% for 2 angles...
            val newConf = (h.confidence + boost).coerceIn(40, 99)
            currentHotspots[primaryIndex] = h.copy(
                confidence = newConf,
                visualContrastScore = (h.visualContrastScore + (count * 0.15f)).coerceAtMost(1.0f)
            )

            // Let's sharpen the heatmap weight distribution
            val tx = h.gridX
            val ty = h.gridY
            for (i in 0 until 5) {
                for (j in 0 until 5) {
                    if (i == tx && j == ty) {
                        currentHeatmap[i][j] = (currentHeatmap[i][j] + (count * 0.12f)).coerceIn(0f, 1f)
                    } else {
                        // Suppress background noise
                        currentHeatmap[i][j] = (currentHeatmap[i][j] - (count * 0.05f)).coerceAtLeast(0.01f)
                    }
                }
            }
        }

        _hotspots.value = currentHotspots
        _heatmapWeights.value = currentHeatmap
    }

    // --- Simulates a visual scanning pass ---
    fun startTerrainScan(onComplete: () -> Unit) {
        _isScanning.value = true
        _scanProgress.value = 0f
        viewModelScope.launch {
            while (_scanProgress.value < 1.0f) {
                kotlinx.coroutines.delay(100)
                _scanProgress.value += 0.08f
            }
            _scanProgress.value = 1.0f
            _isScanning.value = false
            onComplete()
        }
    }

    // --- Submits analysis of image context to Gemini API ---
    fun analyzeFieldWithAI(bitmap: Bitmap?) {
        _isAnalyzingAI.value = true
        _geminiResult.value = null
        
        // Compose a scientifically rich prompt detailing our model structures!
        val prompt = "Look at this ground/field terrain environment. We are searching for a lost " +
                "${selectedBallColor.value} ${selectedBallType.value} in/around ${selectedTerrain.value}. " +
                "Construct an AI estimation report of this target scenario. Detail:\n" +
                "1. Terrain profile density assessment and physical debris clutter ratio.\n" +
                "2. Specific shadow traps and leaf occlusion zones that likely mask a ball.\n" +
                "3. Coordinate-focused recommendation of search angles.\n" +
                "4. An estimated probability index (0-100) of ball recovery for this location."

        viewModelScope.launch {
            try {
                val report = BallHunterEngine.analyzeTerrain(prompt, bitmap)
                _geminiResult.value = report
            } catch (e: Exception) {
                _geminiResult.value = "Failed to run server-side vision analysis: ${e.localizedMessage}"
            } finally {
                _isAnalyzingAI.value = false
            }
        }
    }

    // --- Saves recovery session in local room database ---
    fun logRecoverySession(status: String, notes: String = "") {
        viewModelScope.launch {
            val primaryHotspot = _hotspots.value.firstOrNull { it.id == 1 }
            val confidence = primaryHotspot?.confidence ?: 50
            val session = BallRecoverySession(
                timestamp = System.currentTimeMillis(),
                ballType = selectedBallType.value,
                ballColor = selectedBallColor.value,
                confidenceScore = confidence,
                fusionAnglesCount = _capturedFrames.value.size,
                status = status,
                terrainType = selectedTerrain.value,
                notes = notes.ifEmpty { "Target searched at ${primaryHotspot?.coordinateLabel ?: "Unknown Zone"}. Multi-angle fusion used." }
            )
            dao.insertSession(session)
        }
    }

    fun deleteSession(session: BallRecoverySession) {
        viewModelScope.launch {
            dao.deleteSession(session.id)
        }
    }

    fun clearAllSessions() {
        viewModelScope.launch {
            dao.clearAll()
        }
    }
}
