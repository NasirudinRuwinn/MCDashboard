package com.nsr.evdashboard.domain.model

/** Input for the riding style classifier (Requirement 14). */
data class RidingInput(
    val rpm: Int,
    val rpmMax: Int,
    val accelKmhPerSec: Double,
    val speedKmh: Int,
    val lowRpmStableMillis: Long,
)

/** Lean angle in degrees and lateral/longitudinal G-force (Requirement 19). */
data class MotionReading(val leanAngleDeg: Float, val gLat: Float, val gLong: Float)

/** Track metadata from the active media session (Requirement 18.5). */
data class NowPlaying(val title: String, val artist: String)
