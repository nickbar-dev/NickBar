package com.example.nickbar

import kotlin.math.abs
import kotlin.math.roundToInt

/** Tracks the unsnapped finger position separately from the displayed layer center. */
internal class StoryCenterSnap(
    private val entryDistance: Float,
    private val exitDistance: Float,
) {
    private var rawPosition = 0.5f
    private var attached = true

    fun begin(position: Float) {
        rawPosition = position
        attached = position == 0.5f
    }

    fun move(delta: Float, bounds: ClosedFloatingPointRange<Float>): Float {
        rawPosition = (rawPosition + delta).coerceIn(bounds)
        val distance = abs(rawPosition - 0.5f)
        attached = if (attached) distance < exitDistance else distance <= entryDistance
        return if (attached) 0.5f else rawPosition
    }
}

/** Holds a right angle until the cumulative rotation moves far enough away. */
internal class StoryAngleSnap {
    private var rawAngle = 0f
    private var attachedAngle: Float? = null

    fun begin(angle: Float) {
        rawAngle = normalizeStoryAngle(angle)
        attachedAngle = rawAngle.takeIf { it % 90f == 0f }
    }

    fun move(delta: Float): Float {
        if (delta == 0f) return attachedAngle ?: rawAngle
        rawAngle = normalizeStoryAngle(rawAngle + delta)
        val held = attachedAngle
        if (held != null && abs(normalizeStoryAngle(rawAngle - held)) < 10f) return held
        val nearest = normalizeStoryAngle((rawAngle / 90f).roundToInt() * 90f)
        attachedAngle = nearest.takeIf { abs(normalizeStoryAngle(rawAngle - it)) <= 4f }
        return attachedAngle ?: rawAngle
    }
}

private fun normalizeStoryAngle(angle: Float) = ((angle + 180f) % 360f + 360f) % 360f - 180f
