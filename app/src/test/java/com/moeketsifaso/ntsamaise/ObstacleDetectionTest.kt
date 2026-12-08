package com.moeketsifaso.ntsamaise

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ObstacleDetectionTest {
    private fun box(left: Float, right: Float, top: Float = 0.2f, bottom: Float = 0.9f,
                    score: Float = 0.8f, label: String = "chair") =
        DetectedObject(label, score, left, top, right, bottom)

    @Test fun directionsUseUprightImageBounds() {
        assertEquals(ObstacleDirection.LEFT, selectObstacle(listOf(box(0f, 0.3f)))?.direction)
        assertEquals(ObstacleDirection.AHEAD, selectObstacle(listOf(box(0.4f, 0.6f)))?.direction)
        assertEquals(ObstacleDirection.RIGHT, selectObstacle(listOf(box(0.7f, 1f)))?.direction)
    }

    @Test fun wideBoxIntersectingCenterIsAheadEvenWhenItsCenterIsToTheSide() {
        assertEquals(ObstacleDirection.AHEAD, selectObstacle(listOf(box(0f, 0.5f)))?.direction)
    }

    @Test fun centralCandidateTakesPriorityOverLargerPeripheralObject() {
        val result = selectObstacle(listOf(box(0f, 0.3f, label = "car"), box(0.4f, 0.6f)))
        assertEquals("chair", result?.label)
    }

    @Test fun largestCentralCandidateWinsRegardlessOfInputOrder() {
        val objects = listOf(box(0.4f, 0.6f), box(0.2f, 0.8f, label = "person"))
        assertEquals("person", selectObstacle(objects)?.label)
        assertEquals(selectObstacle(objects), selectObstacle(objects.reversed()))
    }

    @Test fun rejectsTinyLowConfidenceMalformedAndNonFiniteBoxes() {
        for (candidate in listOf(box(0.4f, 0.41f), box(0f, 1f, score = 0.49f),
            box(0.8f, 0.2f), box(0f, 1f, top = 0.9f, bottom = 0.2f),
            box(Float.NaN, 1f), box(0f, 1f, score = Float.NaN), box(0f, 1f, label = ""),
            box(2f, 3f))) {
            assertNull(selectObstacle(listOf(candidate)))
        }
    }

    @Test fun clipsPartiallyVisibleBoxesToImage() {
        val result = selectObstacle(listOf(box(-1f, 0.2f, top = -1f, bottom = 0.5f)))
        assertEquals(ObstacleDirection.LEFT, result?.direction)
        assertEquals(0.1f, result!!.area, 0.001f)
    }

    @Test fun missingDetectionsNeverAnnounceThatPathIsClear() {
        val result = obstacleFeedback(emptyList())
        assertEquals("", result.speech)
        assertTrue(result.display.contains("does not mean the path is clear"))
    }

    @Test fun changingObjectLabelsInSameDirectionDoesNotChangeSpokenAlert() {
        assertEquals(obstacleFeedback(listOf(box(0f, 1f))).speech,
            obstacleFeedback(listOf(box(0f, 1f, label = "person"))).speech)
    }

    @Test fun everyDirectionalAlertHasOfflineSesothoTranslation() = runBlocking {
        GoogleCloudTranslator.clearCache()
        for (direction in ObstacleDirection.entries) {
            val result = GoogleCloudTranslator.translate(direction.prompt)
            assertEquals(TranslationSource.LOCAL_DICTIONARY, result.source)
            assertNotEquals(direction.prompt, result.translatedText)
        }
        GoogleCloudTranslator.clearCache()
    }

    @Test fun obstacleAnnouncementIntervalsLimitChangesAndRepeats() {
        val gate = AnnouncementGate(1_500, 5_000)
        gate.record("ahead", 100)
        assertFalse(gate.canAnnounce("left", 1_599))
        assertTrue(gate.canAnnounce("left", 1_600))
        assertFalse(gate.canAnnounce("ahead", 5_099))
        assertTrue(gate.canAnnounce("ahead", 5_100))
    }

    @Test fun hazardFilteringRejectsTabletopAndPersonalClutter() {
        for (nonHazard in listOf("cup", "spoon", "fork", "knife", "cell phone", "bottle", "book", "mouse")) {
            assertNull(selectObstacle(listOf(box(0.4f, 0.6f, label = nonHazard))))
        }
        for (hazard in listOf("person", "car", "chair", "bicycle", "dog", "couch", "bus", "truck")) {
            assertNotNull(selectObstacle(listOf(box(0.4f, 0.6f, label = hazard))))
        }
    }

    @Test fun monocularDistanceUsesObjectHeightPriors() {
        val personDist = estimateMonocularDistance("person", 0.5f)
        val chairDist = estimateMonocularDistance("chair", 0.5f)
        assertTrue("Person should estimate further than chair of identical image height", personDist > chairDist)
        assertEquals(1.70f * 1.05f / 0.5f, personDist, 0.05f)
        assertEquals(0.85f * 1.05f / 0.5f, chairDist, 0.05f)
    }

    @Test fun proximityClassificationIdentifiesUrgencyTiers() {
        assertEquals(ObstacleProximity.IMMEDIATE, classifyProximity(1.0f, 0.1f, 0.5f))
        assertEquals(ObstacleProximity.IMMEDIATE, classifyProximity(2.0f, 0.30f, 0.5f))
        assertEquals(ObstacleProximity.IMMEDIATE, classifyProximity(2.0f, 0.1f, 0.95f))
        assertEquals(ObstacleProximity.NEAR, classifyProximity(2.2f, 0.12f, 0.6f))
        assertEquals(ObstacleProximity.APPROACHING, classifyProximity(4.5f, 0.05f, 0.5f))
    }

    @Test fun feedbackIncludesAutomaticDistanceAndProximityObservation() {
        val feedback = obstacleFeedback(listOf(box(0.4f, 0.6f, top = 0.2f, bottom = 0.9f, label = "chair")),
            FrameGeometry(480, 640, 0))
        assertNotNull(feedback.obstacle)
        assertNotNull(feedback.obstacle?.estimatedDistance)
        assertNotNull(feedback.obstacle?.proximity)
        assertTrue(feedback.display.contains("chair"))
        assertTrue(feedback.display.contains("m"))
    }
}
