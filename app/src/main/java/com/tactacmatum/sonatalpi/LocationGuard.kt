package com.tactacmatum.sonatalpi

import android.location.Location
import android.os.SystemClock

/**
 * Rejects obvious location spoofing and physically impossible jumps.
 *
 * This is a plausibility filter, not a cryptographic GNSS-authenticity check:
 * a gradual, believable spoof can still pass and must be treated cautiously.
 */
object LocationGuard {
    data class Result(val accepted: Boolean, val reason: String = "")

    fun validate(
        candidate: Location,
        previousTrusted: Location?,
        maxAccuracyMetres: Float = 100f,
        maxSpeedMetresPerSecond: Double = 70.0,
        nowElapsedRealtime: Long = SystemClock.elapsedRealtime()
    ): Result {
        @Suppress("DEPRECATION")
        if (candidate.isFromMockProvider) return Result(false, "mock location")

        if (!candidate.latitude.isFinite() || candidate.latitude !in -90.0..90.0 ||
            !candidate.longitude.isFinite() || candidate.longitude !in -180.0..180.0
        ) return Result(false, "invalid coordinates")

        if (!candidate.hasAccuracy() || !candidate.accuracy.isFinite() ||
            candidate.accuracy <= 0f || candidate.accuracy > maxAccuracyMetres
        ) return Result(false, "poor accuracy")

        if (candidate.elapsedRealtimeNanos <= 0L) return Result(false, "missing monotonic timestamp")
        val ageMs = nowElapsedRealtime - candidate.elapsedRealtimeNanos / 1_000_000L
        if (ageMs !in 0L..30_000L) return Result(false, "stale location")

        if (previousTrusted != null) {
            val elapsedNanos = candidate.elapsedRealtimeNanos - previousTrusted.elapsedRealtimeNanos
            if (elapsedNanos <= 0L) return Result(false, "non-increasing timestamp")

            val seconds = elapsedNanos / 1_000_000_000.0
            val distanceMetres = previousTrusted.distanceTo(candidate).toDouble()
            if (!distanceMetres.isFinite()) return Result(false, "invalid displacement")

            // 70 m/s is about 252 km/h: deliberately generous for a passenger car.
            if (distanceMetres / seconds > maxSpeedMetresPerSecond) {
                return Result(false, "impossible position jump")
            }

            // A large displacement over a short interval is suspicious even if a
            // single noisy timestamp would otherwise make the calculated speed pass.
            if (distanceMetres > 100_000.0 && seconds < 1_800.0) {
                return Result(false, "large position jump")
            }
        }

        return Result(true)
    }
}
