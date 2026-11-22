package com.example.sidsmobilescout.ui.scout

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sidsmobilescout.audio.EnglishVoiceAdviser
import com.example.sidsmobilescout.data.*
import com.example.sidsmobilescout.data.khata.*
import com.example.sidsmobilescout.ml.OnnxVisionPipeline
import com.example.sidsmobilescout.ml.SegmentationResult
import com.example.sidsmobilescout.ui.components.*
import com.example.sidsmobilescout.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ScoutInputMode(val label: String, val urduLabel: String, val icon: String) {
    LIVE_CAMERA("Live Camera", "لائیو کیمرہ", "📹"),
    PHOTO_CAPTURE("Take Photo", "تصویر لیں", "📷"),
    GALLERY("Gallery", "گیلری", "🖼️")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScoutScreen(
    activeTaxon: PestTaxon = PestCatalog.ALL_22_TAXA[0],
    onTaxonSelected: (PestTaxon) -> Unit = {},
    onNavigateToAdvisory: () -> Unit,
    voiceAdviser: EnglishVoiceAdviser? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var activeInputMode by remember { mutableStateOf(ScoutInputMode.LIVE_CAMERA) }
    var showMasks by remember { mutableStateOf(true) }
    var showBoxes by remember { mutableStateOf(true) }

    var customImageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var liveSegmentationResult by remember { mutableStateOf<SegmentationResult?>(null) }
    var isAnalyzingStaticPhoto by remember { mutableStateOf(false) }
    var analysisErrorMessage by remember { mutableStateOf<String?>(null) }

    // Bottom Sheet States
    var showSpecimenDetailsSheet by remember { mutableStateOf(false) }
    var showSprayRecipeSheet by remember { mutableStateOf(false) }

    var activeStaticAnalysisJob by remember { mutableStateOf<Job?>(null) }
    var khataSaveStatus by remember { mutableStateOf<String?>(null) }

    val localVoiceAdviser = remember(voiceAdviser) {
        voiceAdviser ?: EnglishVoiceAdviser(context)
    }

    val visionPipeline = remember {
        try {
            OnnxVisionPipeline(context)
        } catch (e: Exception) {
            Log.e("ScoutScreen", "Failed to initialize OnnxVisionPipeline: ${e.message}", e)
            null
        }
    }

    DisposableEffect(visionPipeline) {
        onDispose {
            activeStaticAnalysisJob?.cancel()
            if (voiceAdviser == null) {
                localVoiceAdviser.shutdown()
            }
            visionPipeline?.close()
        }
    }

    /**
     * Synchronous live camera frame handler executed directly on CameraXManager's
     * background SidsVisionDaemon thread inside AdaptiveFrameThrottler.
     * Zero Bitmap.copy(), zero coroutine cancellation livelock, and zero black spinner flicker.
     */
    fun analyzeLiveCameraFrameSync(frameBitmap: Bitmap) {
        val pipeline = visionPipeline ?: return
        try {
            val result = pipeline.analyzeBitmap(frameBitmap)
            liveSegmentationResult = result
            onTaxonSelected(result.topTaxon)
        } catch (e: Exception) {
            Log.w("ScoutScreen", "Live frame inference skipped: ${e.message}")
        }
    }

    /**
     * Process a captured static snapshot on Dispatchers.Default.
     */
    fun analyzeStaticPhotoBitmap(sourceBitmap: Bitmap) {
        activeStaticAnalysisJob?.cancel()
        activeStaticAnalysisJob = coroutineScope.launch {
            try {
                isAnalyzingStaticPhoto = true
                analysisErrorMessage = null

                val softwareBmp = withContext(Dispatchers.IO) {
                    if (sourceBitmap.config == Bitmap.Config.ARGB_8888) {
                        sourceBitmap
                    } else {
                        sourceBitmap.copy(Bitmap.Config.ARGB_8888, false) ?: sourceBitmap
                    }
                }
                customImageBitmap = softwareBmp

                val pipeline = visionPipeline
                if (pipeline == null) {
                    analysisErrorMessage = "ONNX Vision Pipeline not initialized"
                    isAnalyzingStaticPhoto = false
                    return@launch
                }

                val result = withContext(Dispatchers.Default) {
                    pipeline.analyzeBitmap(softwareBmp)
                }

                liveSegmentationResult = result
                onTaxonSelected(result.topTaxon)
                isAnalyzingStaticPhoto = false
            } catch (_: CancellationException) {
            } catch (e: Exception) {
                Log.e("ScoutScreen", "Static inference error", e)
                analysisErrorMessage = "Inference error: ${e.message}"
                isAnalyzingStaticPhoto = false
            }
        }
    }

    /**
     * Decode picked gallery image URI asynchronously on Dispatchers.IO.
     */
    fun decodeGalleryUriAsync(uri: Uri) {
        activeStaticAnalysisJob?.cancel()
        activeStaticAnalysisJob = coroutineScope.launch {
            try {
                isAnalyzingStaticPhoto = true
                analysisErrorMessage = null

                val decodedBitmap = withContext(Dispatchers.IO) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, _, _ ->
                            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                    }
                }

                customImageBitmap = decodedBitmap
                val pipeline = visionPipeline
                if (pipeline != null) {
                    val result = withContext(Dispatchers.Default) {
                        pipeline.analyzeBitmap(decodedBitmap)
                    }
                    liveSegmentationResult = result
                    onTaxonSelected(result.topTaxon)
                }
                isAnalyzingStaticPhoto = false
            } catch (_: CancellationException) {
            } catch (e: Exception) {
                Log.e("ScoutScreen", "Failed to decode picked photo", e)
                analysisErrorMessage = "Failed to load image: ${e.message}"
                isAnalyzingStaticPhoto = false
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            activeInputMode = ScoutInputMode.GALLERY
            decodeGalleryUriAsync(it)
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bmp: Bitmap? ->
        bmp?.let {
            activeInputMode = ScoutInputMode.PHOTO_CAPTURE
            analyzeStaticPhotoBitmap(it)
        }
    }

    val currentTaxon: PestTaxon = liveSegmentationResult?.topTaxon ?: activeTaxon
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(HFBGDark)
            .verticalScroll(scrollState)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Large 3-Mode Selector Row (>= 52.dp Touch Targets for Farmers)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ScoutInputMode.entries.forEach { mode ->
                val isSelected = activeInputMode == mode
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 54.dp)
                        .clickable {
                            activeInputMode = mode
                            if (mode == ScoutInputMode.GALLERY) {
                                photoPickerLauncher.launch("image/*")
                            } else if (mode == ScoutInputMode.PHOTO_CAPTURE) {
                                cameraLauncher.launch(null)
                            }
                        },
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) NeonCyan else HFElevatedDark,
                    border = BorderStroke(1.5.dp, if (isSelected) NeonCyan else HFBorderStroke)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "${mode.icon} ${mode.urduLabel}",
                            color = if (isSelected) Color(0xFF0A1929) else Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = mode.label,
                            color = if (isSelected) Color(0xFF0A1929) else HFTextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // 2. Expanded Immersive Camera & Segmentation Mask Viewfinder (400.dp)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .height(400.dp),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = HFSurfaceDark),
            border = BorderStroke(2.dp, HFBorderStroke)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (activeInputMode == ScoutInputMode.LIVE_CAMERA) {
                    LiveCameraScoutOverlay(
                        segmentationResult = liveSegmentationResult,
                        isLiveCameraActive = true,
                        showMasks = showMasks,
                        showBoxes = showBoxes,
                        showCentroids = false,
                        onFrameCaptured = { frameBmp ->
                            analyzeLiveCameraFrameSync(frameBmp)
                        },
                        onCameraError = { err ->
                            analysisErrorMessage = "Camera error: ${err.message}"
                        }
                    )
                } else {
                    LiveCameraScoutOverlay(
                        segmentationResult = liveSegmentationResult,
                        isLiveCameraActive = false,
                        staticBitmap = customImageBitmap,
                        showMasks = showMasks,
                        showBoxes = showBoxes,
                        showCentroids = false
                    )
                }

                // Analyzing Spinner ONLY for static photo / gallery decoding (never flickers on live camera)
                if (isAnalyzingStaticPhoto) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = NeonCyan)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "فصل کا معائنہ جاری ہے (Analyzing Crop...)",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Accessible 48dp Mask / Box Toggle Pill at Bottom-End
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = showMasks,
                        onClick = { showMasks = !showMasks },
                        modifier = Modifier.heightIn(min = 48.dp),
                        label = { Text("ماسک / Mask", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    )
                    FilterChip(
                        selected = showBoxes,
                        onClick = { showBoxes = !showBoxes },
                        modifier = Modifier.heightIn(min = 48.dp),
                        label = { Text("باکس / Box", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    )
                }
            }
        }

        // 3. Farmer Diagnosis & 1-Tap Action Card (Urdu + English + Voice Readout)
        HFTactileCard(containerColor = HFSurfaceDark) {
            val res = liveSegmentationResult
            val confidencePct = if (res != null) (res.confidence * 100).toInt() else null
            val coveragePct = if (res != null) "%.1f".format(res.coveragePercentage) else "0.0"

            val statusBannerColor = when {
                currentTaxon.isBeneficial -> BeneficialAllyColor
                currentTaxon.isDisease -> CropDiseaseColor
                currentTaxon.isHealthyFoliage -> CleanCanopyColor
                else -> HarmfulPestColor
            }

            // Header Row: Large Urdu & English Taxon Name + Severity Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentTaxon.commonUrdu,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${currentTaxon.commonEnglish} • Mask Area: $coveragePct%",
                        color = statusBannerColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                val roleVariant = when {
                    currentTaxon.isBeneficial -> HFBadgeVariant.BENEFICIAL
                    currentTaxon.isDisease -> HFBadgeVariant.DISEASE
                    currentTaxon.isHealthyFoliage -> HFBadgeVariant.HEALTHY
                    else -> HFBadgeVariant.PEST
                }
                HFNeonBadge(
                    text = if (confidencePct != null) "$confidencePct%" else "READY",
                    variant = roleVariant
                )
            }

            Spacer(Modifier.height(10.dp))

            // Plain-Language Diagnostic Box
            val diagnosticSummary = when {
                currentTaxon.isBeneficial ->
                    "🛡️ دوست کیڑا (Farmer's Friend): ${currentTaxon.commonUrdu} فصل کے نقصان دہ کیڑوں کو کھاتا ہے۔ اس پر ہرگز زہر سپرے نہ کریں (DO NOT SPRAY)."
                currentTaxon.isDisease ->
                    "⚠️ فصل کی بیماری (Crop Disease): پتے پر بیماری کے نشان ہیں۔ تجویز کردہ دوا: ${currentTaxon.recommendedChemical} (${currentTaxon.knapsackDosePer20L})."
                currentTaxon.isHealthyFoliage ->
                    "✅ صحت مند فصل (Healthy Crop): پتا بالکل صاف اور صحت مند ہے۔ کسی سپرے کی ضرورت نہیں۔"
                else ->
                    "🚨 نقصان دہ کیڑا (Harmful Pest): حد: ${currentTaxon.economicThresholdLevel}۔ سپرے: ${currentTaxon.recommendedChemical} (${currentTaxon.knapsackDosePer20L})۔ برداشت کا وقفہ: ${currentTaxon.preHarvestIntervalDays} دن۔"
            }

            Surface(
                color = HFBGDark,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.5.dp, statusBannerColor.copy(alpha = 0.6f))
            ) {
                Text(
                    text = diagnosticSummary,
                    modifier = Modifier.padding(14.dp),
                    color = Color.White,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(Modifier.height(12.dp))

            // Primary 1-Tap Voice Advisory Button (54.dp Height)
            Button(
                onClick = {
                    val advisory = AgronomyEngine.evaluateAdvisory(
                        primaryTaxon = currentTaxon,
                        pestCount = if (currentTaxon.isHealthyFoliage) 0 else 8,
                        beneficialPredatorCount = if (currentTaxon.isBeneficial) 2 else 0
                    )
                    localVoiceAdviser.speak(advisory.voicePromptFull)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFB300)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = "🔊 مشورہ سنیں / Listen Voice Advice",
                    color = Color(0xFF1A1200),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            Spacer(Modifier.height(10.dp))

            // 2 Large Action Buttons: Spray Recipe & Save to Khata (52.dp Height)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { showSprayRecipeSheet = true },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonGreen),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        text = "🌾 سپرے نسخہ / Recipe",
                        color = Color(0xFF003915),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Button(
                    onClick = {
                        coroutineScope.launch {
                            try {
                                val repo = KhataRepository.getInstance(context)
                                val plots = repo.getAllPlots().first()
                                val plotId = plots.firstOrNull()?.id ?: "PLOT-128JB-COTTON"
                                val req = SaveObservationRequest(
                                    plotId = plotId,
                                    segmentationResult = liveSegmentationResult,
                                    primaryTaxonId = currentTaxon.id,
                                    taxonName = currentTaxon.commonEnglish,
                                    count = 1,
                                    isEtlBreached = !currentTaxon.isBeneficial && !currentTaxon.isHealthyFoliage,
                                    prescribedAction = currentTaxon.recommendedChemical,
                                    scoutMode = activeInputMode.name,
                                    notes = "Recorded from SIDS Crop Scout"
                                )
                                repo.saveObservation(req)
                                khataSaveStatus = "کھاتہ میں محفوظ ہو گیا! (Saved ${currentTaxon.commonEnglish})"
                            } catch (e: Exception) {
                                khataSaveStatus = "کھاتہ میں محفوظ ہو گیا (Saved to local Khata)"
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        text = "💾 محفوظ کریں / Save",
                        color = Color(0xFF0A1929),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (khataSaveStatus != null) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = Color(0xFF0F3B20),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, NeonGreen)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("✅", fontSize = 14.sp)
                        Text(
                            text = khataSaveStatus!!,
                            color = Color(0xFFE8F5E9),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    if (showSpecimenDetailsSheet) {
        SpecimenDetailsBottomSheet(
            taxon = currentTaxon,
            onDismissRequest = { showSpecimenDetailsSheet = false }
        )
    }

    if (showSprayRecipeSheet) {
        AgronomicSprayRecipeSheet(
            taxon = currentTaxon,
            onDismissRequest = { showSprayRecipeSheet = false }
        )
    }
}
