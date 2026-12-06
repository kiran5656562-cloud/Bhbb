package com.stockfishlive.assistant.recognition

sealed interface StabilityOutcome {
    data object UnchangedSkip : StabilityOutcome
    data class Stabilizing(val consecutiveCount: Int, val confidence: Float) : StabilityOutcome
    data class Confirmed(val result: RecognizedFrameResult) : StabilityOutcome
    data class LowConfidence(val confidence: Float, val consecutiveFailures: Int) : StabilityOutcome
    data class BoardNotFound(val consecutiveFailures: Int) : StabilityOutcome
}

/**
 * Prevents reacting to single-frame animation, dragging, or temporary visual effects
 * by requiring consecutive matching frames before emitting a confirmed board update.
 * Also caches the board digest so static screens skip heavy recognition work.
 */
class FrameStabilityTracker(
    private val requiredStableFrames: Int = 2,
    private val digestStaticThreshold: Float = 3.2f
) {
    private var lastDigest: IntArray? = null
    private var lastConfirmedFen: String? = null
    private var pendingFen: String? = null
    private var pendingCount: Int = 0
    private var consecutiveFailures: Int = 0

    fun reset() {
        lastDigest = null
        lastConfirmedFen = null
        pendingFen = null
        pendingCount = 0
        consecutiveFailures = 0
    }

    fun canSkipStaticFrame(frame: PixelFrame, lastBounds: com.stockfishlive.assistant.model.BoardBounds?): Boolean {
        val bounds = lastBounds ?: return false
        val previous = lastDigest ?: return false
        if (lastConfirmedFen == null) return false
        if (frame.width != bounds.frameWidth || frame.height != bounds.frameHeight) return false
        val currentDigest = frame.computeBoardDigest(bounds)
        val delta = PixelFrame.meanDigestDelta(previous, currentDigest)
        return delta < digestStaticThreshold
    }

    fun evaluate(
        frame: PixelFrame,
        recognized: RecognizedFrameResult?,
        confidenceThreshold: Float
    ): StabilityOutcome {
        if (recognized == null) {
            pendingFen = null
            pendingCount = 0
            lastDigest = null
            consecutiveFailures++
            if (consecutiveFailures >= 3) {
                lastConfirmedFen = null
            }
            return StabilityOutcome.BoardNotFound(consecutiveFailures)
        }

        if (recognized.overallConfidence < confidenceThreshold) {
            pendingFen = null
            pendingCount = 0
            lastDigest = null
            consecutiveFailures++
            if (consecutiveFailures >= 3) {
                lastConfirmedFen = null
            }
            return StabilityOutcome.LowConfidence(recognized.overallConfidence, consecutiveFailures)
        }

        consecutiveFailures = 0
        val currentDigest = frame.computeBoardDigest(recognized.bounds)

        if (recognized.placementFen == lastConfirmedFen) {
            lastDigest = currentDigest
            pendingFen = null
            pendingCount = 0
            return StabilityOutcome.UnchangedSkip
        }

        if (recognized.placementFen == pendingFen) {
            pendingCount++
        } else {
            pendingFen = recognized.placementFen
            pendingCount = 1
        }

        return if (pendingCount >= requiredStableFrames) {
            lastConfirmedFen = recognized.placementFen
            lastDigest = currentDigest
            pendingFen = null
            pendingCount = 0
            StabilityOutcome.Confirmed(recognized)
        } else {
            StabilityOutcome.Stabilizing(pendingCount, recognized.overallConfidence)
        }
    }
}
