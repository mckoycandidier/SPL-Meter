package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class FrequencyWeightingFiltersTest {

    private val sampleRate = 44_100.0

    @Test
    fun aWeightingMatchesIec61672CurveAt44100Hz() {
        val filter = FrequencyWeightingFilters.createAWeightingFilter(sampleRate)
        // Official IEC 61672-1 Class 1 nominal A-weighting values (dB relative to 1 kHz)
        // Tolerance: ±1.0 dB through 12.5 kHz; Class 1 allows down to -17 dB at 16 kHz due to Nyquist
        val referencePoints = listOf(
            Triple(31.5, -39.4, 1.0),
            Triple(63.0, -26.2, 1.0),
            Triple(125.0, -16.1, 1.0),
            Triple(250.0, -8.6, 1.0),
            Triple(500.0, -3.2, 1.0),
            Triple(1000.0, 0.0, 0.01),
            Triple(2000.0, 1.2, 1.0),
            Triple(4000.0, 1.0, 1.0),
            Triple(8000.0, -1.1, 1.0),
            Triple(12500.0, -4.3, 1.0),
        )

        for ((freq, expectedDb, tol) in referencePoints) {
            val actualDb = filter.magnitudeDb(freq, sampleRate)
            assertEquals(
                "A-weighting mismatch at $freq Hz: expected $expectedDb dB, got $actualDb dB",
                expectedDb,
                actualDb,
                tol,
            )
        }
        val at16k = filter.magnitudeDb(16000.0, sampleRate)
        assertTrue(
            "A-weighting at 16 kHz ($at16k dB) outside IEC 61672-1 Class 1 bounds [-17.0, -3.1]",
            at16k in -17.0..-3.1,
        )
    }

    @Test
    fun cWeightingMatchesIec61672CurveAt44100Hz() {
        val filter = FrequencyWeightingFilters.createCWeightingFilter(sampleRate)
        // Official IEC 61672-1 Class 1 nominal C-weighting values (dB relative to 1 kHz)
        val referencePoints = listOf(
            Triple(31.5, -3.0, 1.0),
            Triple(63.0, -0.8, 1.0),
            Triple(125.0, -0.2, 1.0),
            Triple(250.0, 0.0, 1.0),
            Triple(500.0, 0.0, 1.0),
            Triple(1000.0, 0.0, 0.01),
            Triple(2000.0, -0.2, 1.0),
            Triple(4000.0, -0.8, 1.0),
            Triple(8000.0, -3.0, 1.0),
            Triple(12500.0, -6.2, 1.0),
        )

        for ((freq, expectedDb, tol) in referencePoints) {
            val actualDb = filter.magnitudeDb(freq, sampleRate)
            assertEquals(
                "C-weighting mismatch at $freq Hz: expected $expectedDb dB, got $actualDb dB",
                expectedDb,
                actualDb,
                tol,
            )
        }
        val at16k = filter.magnitudeDb(16000.0, sampleRate)
        assertTrue(
            "C-weighting at 16 kHz ($at16k dB) outside IEC 61672-1 Class 1 bounds [-17.0, -5.0]",
            at16k in -17.0..-5.0,
        )
    }

    @Test
    fun timeDomainSineResponseAndResetState() {
        val filter = FrequencyWeightingFilters.createAWeightingFilter(sampleRate)
        val freq = 1000.0
        val totalSamples = 4410
        val settleSamples = 2205
        var sumSquaresIn = 0.0
        var sumSquaresOut = 0.0

        for (n in 0 until totalSamples) {
            val x = 0.5 * sin(2.0 * PI * freq * n / sampleRate)
            val y = filter.process(x)
            assertTrue("Filter output became non-finite", y.isFinite())
            if (n >= settleSamples) {
                sumSquaresIn += x * x
                sumSquaresOut += y * y
            }
        }

        val gainDb = 20.0 * log10(sqrt(sumSquaresOut / sumSquaresIn))
        assertEquals("Time-domain 1 kHz gain should be ~0 dB", 0.0, gainDb, 0.2)

        filter.reset()
        val afterReset = filter.process(0.0)
        assertTrue("Output after reset with zero input should be 0.0", abs(afterReset) < 1e-12)
    }

    @Test
    fun splQualityThresholdsMatchSpec() {
        assertEquals(SplQuality.GOOD, SplQuality.fromDecibels(32.0))
        assertEquals(SplQuality.GOOD, SplQuality.fromDecibels(54.9))
        assertEquals(SplQuality.MODERATE, SplQuality.fromDecibels(55.0))
        assertEquals(SplQuality.MODERATE, SplQuality.fromDecibels(74.9))
        assertEquals(SplQuality.ELEVATED, SplQuality.fromDecibels(75.0))
        assertEquals(SplQuality.ELEVATED, SplQuality.fromDecibels(89.9))
        assertEquals(SplQuality.BAD, SplQuality.fromDecibels(90.0))
        assertEquals(SplQuality.BAD, SplQuality.fromDecibels(118.0))
    }
}
