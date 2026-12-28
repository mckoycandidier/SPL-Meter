package com.example

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.tan

/**
 * Standard IEC 61672-1 frequency weighting modes for Sound Pressure Level (SPL) measurement.
 */
enum class WeightingMode(
    val unitLabel: String,
    val shortLabel: String,
    val splLabel: String,
) {
    DBA(unitLabel = "dBA", shortLabel = "dBA", splLabel = "dBA SPL"),
    DBC(unitLabel = "dBC", shortLabel = "dBC", splLabel = "dBC SPL"),
    DBZ(unitLabel = "dBZ", shortLabel = "dBZ", splLabel = "dBZ SPL");

    companion object {
        fun fromNameOrDefault(name: String?): WeightingMode {
            if (name == null) return DBA
            return entries.firstOrNull { it.name == name } ?: DBA
        }
    }
}

/**
 * Pure Kotlin Direct Form I Biquad IIR filter operating in IEEE 754 Double precision.
 * Preserves delay states (x1, x2, y1, y2) across consecutive audio buffers so continuous
 * real-time audio streams produce no clicks, pops, or discontinuities.
 *
 * Difference equation:
 * y[n] = b0*x[n] + b1*x[n-1] + b2*x[n-2] - a1*y[n-1] - a2*y[n-2]
 */
class BiquadFilter(
    val b0: Double,
    val b1: Double,
    val b2: Double,
    val a1: Double,
    val a2: Double,
) {
    private var x1: Double = 0.0
    private var x2: Double = 0.0
    private var y1: Double = 0.0
    private var y2: Double = 0.0

    fun process(sample: Double): Double {
        val out = (b0 * sample) + (b1 * x1) + (b2 * x2) - (a1 * y1) - (a2 * y2)
        x2 = x1
        x1 = sample
        y2 = y1
        y1 = out
        return out
    }

    fun reset() {
        x1 = 0.0
        x2 = 0.0
        y1 = 0.0
        y2 = 0.0
    }

    /**
     * Evaluates the complex discrete-time frequency response magnitude |H(e^(j*2*pi*f/fs))|
     * at a given frequency in Hz. Used to normalize cascaded filters to 0.0 dB at 1 kHz
     * and verify IEC 61672-1 compliance in unit tests.
     */
    fun magnitudeResponse(frequencyHz: Double, sampleRateHz: Double): Double {
        val omega = 2.0 * PI * frequencyHz / sampleRateHz
        val cos1 = cos(omega)
        val sin1 = sin(omega)
        val cos2 = cos(2.0 * omega)
        val sin2 = sin(2.0 * omega)

        val numRe = b0 + b1 * cos1 + b2 * cos2
        val numIm = -(b1 * sin1 + b2 * sin2)
        val denRe = 1.0 + a1 * cos1 + a2 * cos2
        val denIm = -(a1 * sin1 + a2 * sin2)

        val numMag = hypot(numRe, numIm)
        val denMag = hypot(denRe, denIm)
        return if (denMag > 0.0) numMag / denMag else 0.0
    }
}

/**
 * Cascaded sequence of second-order IIR biquad sections.
 */
class CascadedBiquadFilter(
    private val sections: List<BiquadFilter>,
    private val outputGain: Double = 1.0,
) {
    fun process(sample: Double): Double {
        var value = sample
        for (i in sections.indices) {
            value = sections[i].process(value)
        }
        return value * outputGain
    }

    fun reset() {
        for (i in sections.indices) {
            sections[i].reset()
        }
    }

    fun magnitudeDb(frequencyHz: Double, sampleRateHz: Double): Double {
        var mag = outputGain
        for (i in sections.indices) {
            mag *= sections[i].magnitudeResponse(frequencyHz, sampleRateHz)
        }
        return 20.0 * log10(mag.coerceAtLeast(1e-12))
    }
}

/**
 * IEC 61672-1 Frequency Weighting Filter Bank designed via frequency-prewarped bilinear
 * transform from the standard analog pole/zero definitions.
 *
 * Reference corner frequencies (IEC 61672-1:2013):
 * - f1 = 20.598997 Hz (double pole in A and C weighting)
 * - f2 = 107.65265 Hz (single pole in A weighting)
 * - f3 = 737.86223 Hz (single pole in A weighting)
 * - f4 = 12194.217 Hz (double pole in A and C weighting)
 *
 * Gain is normalized in the discrete-time domain so |H(1000 Hz)| = 1.0 (0.000 dB).
 */
object FrequencyWeightingFilters {

    const val DEFAULT_SAMPLE_RATE_HZ: Int = 44_100

    private const val F1_HZ = 20.598997
    private const val F2_HZ = 107.65265
    private const val F3_HZ = 737.86223
    private const val F4_HZ = 12194.217
    private const val REFERENCE_FREQ_HZ = 1000.0

    /**
     * Builds the 6th-order (3 cascaded biquads) IEC 61672-1 A-weighting filter.
     */
    fun createAWeightingFilter(
        sampleRateHz: Double = DEFAULT_SAMPLE_RATE_HZ.toDouble(),
    ): CascadedBiquadFilter {
        val k = 2.0 * sampleRateHz
        val w1 = prewarpOmega(F1_HZ, sampleRateHz)
        val w2 = prewarpOmega(F2_HZ, sampleRateHz)
        val w3 = prewarpOmega(F3_HZ, sampleRateHz)
        val w4 = prewarpOmega(F4_HZ, sampleRateHz)

        // Section 1: s^2 / (s + w1)^2  (2nd-order high-pass at f1)
        val sec1 = bilinearBiquad(
            capB2 = 1.0, capB1 = 0.0, capB0 = 0.0,
            capA1 = 2.0 * w1, capA0 = w1 * w1,
            k = k,
        )

        // Section 2: s^2 / ((s + w2)(s + w3))  (high-pass shaping at f2 and f3)
        val sec2 = bilinearBiquad(
            capB2 = 1.0, capB1 = 0.0, capB0 = 0.0,
            capA1 = w2 + w3, capA0 = w2 * w3,
            k = k,
        )

        // Section 3: w4^2 / (s + w4)^2  (2nd-order low-pass at f4)
        val sec3 = bilinearBiquad(
            capB2 = 0.0, capB1 = 0.0, capB0 = w4 * w4,
            capA1 = 2.0 * w4, capA0 = w4 * w4,
            k = k,
        )

        val refGain = sectionsMagnitude(listOf(sec1, sec2, sec3), REFERENCE_FREQ_HZ, sampleRateHz)
        val gainCorrection = if (refGain > 0.0) 1.0 / refGain else 1.0
        return CascadedBiquadFilter(listOf(sec1, sec2, sec3), outputGain = gainCorrection)
    }

    /**
     * Builds the 4th-order (2 cascaded biquads) IEC 61672-1 C-weighting filter.
     */
    fun createCWeightingFilter(
        sampleRateHz: Double = DEFAULT_SAMPLE_RATE_HZ.toDouble(),
    ): CascadedBiquadFilter {
        val k = 2.0 * sampleRateHz
        val w1 = prewarpOmega(F1_HZ, sampleRateHz)
        val w4 = prewarpOmega(F4_HZ, sampleRateHz)

        // Section 1: s^2 / (s + w1)^2  (2nd-order high-pass at f1)
        val sec1 = bilinearBiquad(
            capB2 = 1.0, capB1 = 0.0, capB0 = 0.0,
            capA1 = 2.0 * w1, capA0 = w1 * w1,
            k = k,
        )

        // Section 2: w4^2 / (s + w4)^2  (2nd-order low-pass at f4)
        val sec2 = bilinearBiquad(
            capB2 = 0.0, capB1 = 0.0, capB0 = w4 * w4,
            capA1 = 2.0 * w4, capA0 = w4 * w4,
            k = k,
        )

        val refGain = sectionsMagnitude(listOf(sec1, sec2), REFERENCE_FREQ_HZ, sampleRateHz)
        val gainCorrection = if (refGain > 0.0) 1.0 / refGain else 1.0
        return CascadedBiquadFilter(listOf(sec1, sec2), outputGain = gainCorrection)
    }

    private fun prewarpOmega(frequencyHz: Double, sampleRateHz: Double): Double {
        val safeFreq = frequencyHz.coerceAtMost(sampleRateHz * 0.45)
        return 2.0 * sampleRateHz * tan(PI * safeFreq / sampleRateHz)
    }

    /**
     * Converts a general 2nd-order analog transfer function:
     *   H(s) = (capB2*s^2 + capB1*s + capB0) / (s^2 + capA1*s + capA0)
     * into a normalized discrete-time BiquadFilter using s = k * (1 - z^-1) / (1 + z^-1).
     */
    private fun bilinearBiquad(
        capB2: Double,
        capB1: Double,
        capB0: Double,
        capA1: Double,
        capA0: Double,
        k: Double,
    ): BiquadFilter {
        val k2 = k * k
        val b0 = capB2 * k2 + capB1 * k + capB0
        val b1 = 2.0 * capB0 - 2.0 * capB2 * k2
        val b2 = capB2 * k2 - capB1 * k + capB0

        val a0 = k2 + capA1 * k + capA0
        val a1 = 2.0 * capA0 - 2.0 * k2
        val a2 = k2 - capA1 * k + capA0

        return BiquadFilter(
            b0 = b0 / a0,
            b1 = b1 / a0,
            b2 = b2 / a0,
            a1 = a1 / a0,
            a2 = a2 / a0,
        )
    }

    private fun sectionsMagnitude(
        sections: List<BiquadFilter>,
        frequencyHz: Double,
        sampleRateHz: Double,
    ): Double {
        var mag = 1.0
        for (i in sections.indices) {
            mag *= sections[i].magnitudeResponse(frequencyHz, sampleRateHz)
        }
        return mag
    }
}
