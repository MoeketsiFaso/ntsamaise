package com.moeketsifaso.ntsamaise

/** Bounds are fractions of the upright camera image, not the preview widget. */
internal data class DetectedObject(
    val label: String, val confidence: Float,
    val left: Float, val top: Float, val right: Float, val bottom: Float
)

internal enum class ObstacleDirection(val prompt: String) {
    LEFT("Possible obstacle on the left"),
    AHEAD("Possible obstacle ahead"),
    RIGHT("Possible obstacle on the right")
}

internal enum class ObstacleProximity(val label: String, val sesotho: String) {
    IMMEDIATE("Immediate", "Haufi haholo"),
    NEAR("Near", "Haufi"),
    APPROACHING("Approaching", "Pele")
}

internal data class HazardPrior(
    val typicalHeightMeters: Float
)

/**
 * Standard real-world height priors (in metres) for common COCO navigation obstacle classes.
 * Used for automatic monocular distance estimation using the camera pinhole geometry model.
 */
internal val NAVIGATION_HAZARDS: Map<String, HazardPrior> = mapOf(
    // Pedestrians & living obstacles
    "person" to HazardPrior(1.70f),
    "dog" to HazardPrior(0.55f),
    "cat" to HazardPrior(0.25f),
    "horse" to HazardPrior(1.60f),
    "sheep" to HazardPrior(0.80f),
    "cow" to HazardPrior(1.40f),
    "elephant" to HazardPrior(2.70f),
    "bear" to HazardPrior(1.50f),
    "zebra" to HazardPrior(1.40f),
    "giraffe" to HazardPrior(4.50f),

    // Vehicles & mobility
    "bicycle" to HazardPrior(1.00f),
    "motorcycle" to HazardPrior(1.10f),
    "car" to HazardPrior(1.50f),
    "bus" to HazardPrior(3.20f),
    "truck" to HazardPrior(2.80f),
    "train" to HazardPrior(3.80f),
    "boat" to HazardPrior(2.00f),

    // Street infrastructure & outdoor hazards
    "traffic light" to HazardPrior(1.00f),
    "fire hydrant" to HazardPrior(0.75f),
    "stop sign" to HazardPrior(0.75f),
    "parking meter" to HazardPrior(1.30f),
    "bench" to HazardPrior(0.80f),

    // Indoor furniture & large obstacles
    "chair" to HazardPrior(0.85f),
    "couch" to HazardPrior(0.85f),
    "bed" to HazardPrior(0.70f),
    "dining table" to HazardPrior(0.75f),
    "toilet" to HazardPrior(0.75f),
    "tv" to HazardPrior(0.60f),
    "refrigerator" to HazardPrior(1.75f),
    "potted plant" to HazardPrior(0.70f),
    "suitcase" to HazardPrior(0.70f),
    "door" to HazardPrior(2.00f)
)

/** Non-navigation clutter (handheld, tabletop, or kitchen items) that should not trigger walking hazard alerts. */
internal val EXCLUDED_NON_OBSTACLES: Set<String> = setOf(
    "bottle", "wine glass", "cup", "fork", "knife", "spoon", "bowl",
    "banana", "apple", "sandwich", "orange", "broccoli", "carrot", "hot dog", "pizza", "donut", "cake",
    "laptop", "mouse", "remote", "keyboard", "cell phone", "microwave", "oven", "toaster", "sink",
    "book", "clock", "vase", "scissors", "teddy bear", "hair drier", "toothbrush", "tie", "umbrella"
)

internal fun isNavigationHazard(label: String): Boolean {
    val clean = label.trim().lowercase()
    if (clean.isBlank() || EXCLUDED_NON_OBSTACLES.contains(clean)) return false
    return NAVIGATION_HAZARDS.containsKey(clean) || clean == "obstacle" || clean == "barrier"
}

/**
 * Pinhole camera monocular distance estimation:
 * Distance = (H_real * f_norm) / h_norm
 * Uses normalized focal length ~1.05 corresponding to standard phone camera lens vertical FOV (~52°).
 */
internal fun estimateMonocularDistance(label: String, normalizedHeight: Float): Float {
    val clean = label.trim().lowercase()
    val prior = NAVIGATION_HAZARDS[clean]?.typicalHeightMeters ?: 1.0f
    val fNorm = 1.05f
    val clampedHeight = normalizedHeight.coerceIn(0.05f, 1.0f)
    val distance = (prior * fNorm) / clampedHeight
    return distance.coerceIn(0.3f, 9.9f)
}

internal fun classifyProximity(distanceMeters: Float, area: Float, bottom: Float): ObstacleProximity = when {
    distanceMeters < 1.5f || area >= 0.25f || bottom >= 0.88f -> ObstacleProximity.IMMEDIATE
    distanceMeters <= 3.0f || area >= 0.10f -> ObstacleProximity.NEAR
    else -> ObstacleProximity.APPROACHING
}

internal data class ObstacleCandidate(
    val label: String,
    val direction: ObstacleDirection,
    val area: Float,
    val bounds: DetectedObject,
    val distanceMeters: Float,
    val proximity: ObstacleProximity
)

/**
 * Experimental image-space heuristic with automatic monocular distance estimation.
 * Filters out non-hazard clutter (e.g. cups, phones, cutlery). Evaluates central walking corridor
 * (0.35..0.65), computes distance from object height priors, and classifies proximity urgency.
 */
internal fun selectObstacle(objects: List<DetectedObject>): ObstacleCandidate? = objects
    .mapNotNull { obj ->
        if (obj.label.isBlank() || !obj.confidence.isFinite() || obj.confidence < 0.5f ||
            !listOf(obj.left, obj.top, obj.right, obj.bottom).all { it.isFinite() }) {
            return@mapNotNull null
        }
        if (!isNavigationHazard(obj.label)) {
            return@mapNotNull null
        }
        val left = obj.left.coerceIn(0f, 1f)
        val right = obj.right.coerceIn(0f, 1f)
        val top = obj.top.coerceIn(0f, 1f)
        val bottom = obj.bottom.coerceIn(0f, 1f)
        val width = right - left
        val height = bottom - top
        if (width <= 0f || height <= 0f) return@mapNotNull null
        val area = width * height
        if (area < 0.04f) return@mapNotNull null

        val centerX = (left + right) / 2f
        val isAhead = (centerX in 0.35f..0.65f) || (width >= 0.35f && left < 0.65f && right > 0.35f) || (left < 0.5f && right >= 0.5f)
        val direction = when {
            isAhead -> ObstacleDirection.AHEAD
            centerX < 0.35f -> ObstacleDirection.LEFT
            else -> ObstacleDirection.RIGHT
        }

        val distanceMeters = estimateMonocularDistance(obj.label, height)
        val proximity = classifyProximity(distanceMeters, area, bottom)

        ObstacleCandidate(obj.label, direction, area, obj, distanceMeters, proximity)
    }
    .sortedWith(
        compareByDescending<ObstacleCandidate> { it.direction == ObstacleDirection.AHEAD }
            .thenByDescending { it.area }
            .thenBy { it.direction.ordinal }
            .thenBy { it.label }
    )
    .firstOrNull()

internal fun obstacleFeedback(
    objects: List<DetectedObject>, geometry: FrameGeometry? = null
): DetectionFeedback {
    val candidate = selectObstacle(objects)
    return if (candidate == null) {
        DetectionFeedback("No supported obstacle detected. This does not mean the path is clear.", "")
    } else {
        val display = "${candidate.direction.prompt}: ${candidate.label} (${distanceText(candidate.distanceMeters)} m, ${candidate.proximity.label})"
        DetectionFeedback(
            display,
            candidate.direction.prompt,
            geometry?.let { ObstacleObservation(candidate.bounds, it, candidate.distanceMeters, candidate.proximity) }
        )
    }
}
