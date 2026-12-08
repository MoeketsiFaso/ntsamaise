package com.moeketsifaso.ntsamaise

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
fun ObstacleScreen(onBack: () -> Unit) {
    val language = LocalAppLanguage.current
    val context = LocalContext.current.applicationContext
    var paused by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<DetectionFeedback?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var lastFrameTime by remember { mutableLongStateOf(0L) }
    var stale by remember { mutableStateOf(false) }
    var hapticsEnabled by remember { mutableStateOf(true) }
    val haptics = remember { ObstacleHaptics(context) }
    val observationWindow = remember { DistanceObservationWindow() }

    DisposableEffect(Unit) {
        onDispose {
            haptics.cancel()
        }
    }

    val activeObstacle = feedback?.obstacle
    val currentDistance = activeObstacle?.estimatedDistance
    val smoothedObservation = remember(activeObstacle, lastFrameTime) {
        if (activeObstacle != null) observationWindow.add(activeObstacle, lastFrameTime) else null
    }
    val distanceMeters = smoothedObservation?.estimatedDistance ?: currentDistance
    val proximity = activeObstacle?.proximity ?: distanceMeters?.let { classifyProximity(it, 0.1f, 0.5f) }

    val prompt = if (paused || stale || error != null) null else
        feedback?.speech?.takeIf { it.isNotBlank() }?.let { direction ->
            distanceMeters?.let { distanceSpeech(direction, it) } ?: direction
        }

    val speechError = rememberSpokenDetection(prompt, 400, 1_500, 5_000)
    var translation by remember { mutableStateOf<TranslationResult?>(null) }

    LaunchedEffect(prompt) {
        translation = prompt?.let { language.output(it) }
    }

    // Trigger directional and urgency-modulated haptic feedback
    LaunchedEffect(activeObstacle, distanceMeters, paused, stale, hapticsEnabled) {
        if (!paused && !stale && error == null && hapticsEnabled && activeObstacle != null && proximity != null) {
            val direction = when {
                activeObstacle.bounds.right <= 0.35f -> ObstacleDirection.LEFT
                activeObstacle.bounds.left >= 0.65f -> ObstacleDirection.RIGHT
                else -> ObstacleDirection.AHEAD
            }
            haptics.vibrate(direction, proximity, SystemClock.elapsedRealtime())
        }
    }

    // Silence old results if inference stops producing frames
    LaunchedEffect(paused) {
        while (!paused) {
            delay(500)
            if (lastFrameTime != 0L && SystemClock.elapsedRealtime() - lastFrameTime > 2_500) {
                stale = true
                observationWindow.clear()
                haptics.cancel()
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        UiText(
            "Detect Obstacles",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.semantics { heading() }
        )

        UiText(
            "Experimental camera alerts. Hold the phone upright, facing forward. " +
                "Left and right refer to the camera view. Automatic distances and directional vibration assist your orientation. " +
                "Steps, potholes and other drop-offs may be missed. Keep using your usual mobility aid.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Button(
            onClick = onBack,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
        ) {
            UiText("Back to home")
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    paused = !paused
                    feedback = null
                    error = null
                    lastFrameTime = 0L
                    stale = false
                    observationWindow.clear()
                    haptics.cancel()
                },
                modifier = Modifier.weight(1f).heightIn(min = 56.dp)
            ) {
                UiText(if (paused) "Resume detection" else "Pause detection")
            }

            OutlinedButton(
                onClick = {
                    hapticsEnabled = !hapticsEnabled
                    if (!hapticsEnabled) haptics.cancel()
                },
                modifier = Modifier.weight(1f).heightIn(min = 56.dp)
            ) {
                UiText(if (hapticsEnabled) "Haptics: Enabled" else "Haptics: Disabled")
            }
        }

        // Live camera preview with obstacle bounding box overlay
        if (!paused) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
            ) {
                CameraPreview(
                    createProcessor = { SurroundingsDetector(context, obstacles = true) },
                    onResult = {
                        feedback = it
                        error = null
                        stale = false
                        lastFrameTime = SystemClock.elapsedRealtime()
                    },
                    onError = {
                        error = it
                        feedback = null
                        observationWindow.clear()
                        haptics.cancel()
                    },
                    onReady = { ready ->
                        if (!ready) {
                            feedback = null
                            lastFrameTime = 0L
                            stale = false
                            observationWindow.clear()
                            haptics.cancel()
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Visual bounding box overlay
                if (activeObstacle != null) {
                    val boxColor = when (proximity) {
                        ObstacleProximity.IMMEDIATE -> Color(0xFFFF1744) // Urgent Red
                        ObstacleProximity.NEAR -> Color(0xFFFFD600)      // Warning Amber
                        else -> Color(0xFF00E676)                        // Approaching Green
                    }
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val b = activeObstacle.bounds
                        val leftPx = b.left.coerceIn(0f, 1f) * size.width
                        val topPx = b.top.coerceIn(0f, 1f) * size.height
                        val widthPx = ((b.right.coerceIn(0f, 1f) - b.left.coerceIn(0f, 1f)) * size.width).coerceAtLeast(4f)
                        val heightPx = ((b.bottom.coerceIn(0f, 1f) - b.top.coerceIn(0f, 1f)) * size.height).coerceAtLeast(4f)

                        drawRect(
                            color = boxColor,
                            topLeft = Offset(leftPx, topPx),
                            size = Size(widthPx, heightPx),
                            style = Stroke(width = 4.dp.toPx())
                        )
                    }
                }
            }
        }

        // Status & Guidance Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite },
            colors = CardDefaults.cardColors(
                containerColor = when {
                    paused -> MaterialTheme.colorScheme.surfaceVariant
                    proximity == ObstacleProximity.IMMEDIATE -> MaterialTheme.colorScheme.errorContainer
                    proximity == ObstacleProximity.NEAR -> MaterialTheme.colorScheme.secondaryContainer
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                UiText(
                    when {
                        paused -> "Detection paused"
                        error != null -> error!!
                        stale -> "No recent camera results. Pause and resume detection to retry."
                        else -> if (language == AppLanguage.ENGLISH) feedback?.display ?: "Looking for possible obstacles..."
                        else if (prompt != null) translation?.takeIf { it.originalText == prompt }?.translatedText ?: "Translating to Sesotho..."
                        else feedback?.display ?: "Looking for possible obstacles..."
                    },
                    style = MaterialTheme.typography.titleLarge
                )

                if (distanceMeters != null && !paused && !stale && error == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        UiText(
                            "${language.ui("Estimated distance")}: ${distanceText(distanceMeters)} m",
                            style = MaterialTheme.typography.titleMedium
                        )

                        proximity?.let { prox ->
                            SuggestionChip(
                                onClick = {},
                                label = {
                                    UiText(language.ui(prox.label))
                                }
                            )
                        }
                    }
                }
            }
        }

        speechError?.let { UiText(it) }
    }
}
