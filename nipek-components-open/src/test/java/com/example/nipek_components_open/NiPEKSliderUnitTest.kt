package com.example.nipek_components_open

import org.junit.Assert.assertEquals
import org.junit.Test

class NiPEKSliderUnitTest {

    @Test
    fun snapSliderValueHandlesContinuousAndClamping() {
        assertEquals(0.5f, snapSliderValue(0.5f, 0f, 1f, 0f), 0f)
        assertEquals(0f, snapSliderValue(-1f, 0f, 1f, 0f), 0f)
        assertEquals(1f, snapSliderValue(2f, 0f, 1f, 0f), 0f)
    }

    @Test
    fun snapSliderValueAvoidsDecimalDrift() {
        assertEquals(0.3f, snapSliderValue(0.30000004f, 0f, 1f, 0.1f), 0f)
        assertEquals(0.6f, snapSliderValue(0.56f, 0f, 1f, 0.1f), 0f)
        assertEquals(0.15f, snapSliderValue(0.14f, 0f, 1f, 0.05f), 0f)
        assertEquals(0f, snapSliderValue(0.1f, -10f, 10f, 2.5f), 0f)
    }

    @Test
    fun snapSliderValueAllowsMaxForNonDivisibleStep() {
        assertEquals(9f, snapSliderValue(9.4f, 0f, 10f, 3f), 0f)
        assertEquals(10f, snapSliderValue(9.6f, 0f, 10f, 3f), 0f)
        assertEquals(10f, snapSliderValue(10f, 0f, 10f, 3f), 0f)
    }

    @Test
    fun stepSliderValueMovesExactlyAcrossDecimalAndBoundarySteps() {
        var value = 0f
        repeat(3) {
            value = stepSliderValue(value, 0f, 1f, 0.1f, 1)
        }
        assertEquals(0.3f, value, 0f)
        assertEquals(0.2f, stepSliderValue(value, 0f, 1f, 0.1f, -1), 0f)
        assertEquals(10f, stepSliderValue(9f, 0f, 10f, 3f, 1), 0f)
        assertEquals(9f, stepSliderValue(10f, 0f, 10f, 3f, -1), 0f)
        assertEquals(0f, stepSliderValue(0f, 0f, 10f, 3f, -1), 0f)
    }

    @Test
    fun decimalScaleMatchesStepPrecision() {
        assertEquals(0, decimalScale(5f))
        assertEquals(1, decimalScale(0.1f))
        assertEquals(2, decimalScale(0.05f))
        assertEquals(2, decimalScale(0.25f))
    }
}
