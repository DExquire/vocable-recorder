package com.vocable.recorder.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IsoPeriodTest {

    @Test
    fun `parses the periods play actually returns`() {
        assertEquals(7, IsoPeriod.toApproximateDays("P7D"))
        assertEquals(7, IsoPeriod.toApproximateDays("P1W"))
        assertEquals(30, IsoPeriod.toApproximateDays("P1M"))
        assertEquals(365, IsoPeriod.toApproximateDays("P1Y"))
        assertEquals(180, IsoPeriod.toApproximateDays("P6M"))
    }

    @Test
    fun `rejects garbage without throwing`() {
        assertNull(IsoPeriod.parse(null))
        assertNull(IsoPeriod.parse(""))
        assertNull(IsoPeriod.parse("P"))
        assertNull(IsoPeriod.parse("1M"))
        assertNull(IsoPeriod.parse("PT1H"))
        assertNull(IsoPeriod.parse("not a period"))
    }

    @Test
    fun `reports the unit label used next to a price`() {
        assertEquals("month", IsoPeriod.unitLabel("P1M"))
        assertEquals("year", IsoPeriod.unitLabel("P1Y"))
        assertEquals("week", IsoPeriod.unitLabel("P1W"))
        assertEquals("day", IsoPeriod.unitLabel("P3D"))
        assertNull(IsoPeriod.unitLabel("nonsense"))
    }
}

class PriceMathTest {

    @Test
    fun `computes annual savings against twelve months`() {
        // $4.99/mo vs $24.99/yr -> 58% saved.
        assertEquals(58, PriceMath.annualSavingsPercent(4_990_000L, 24_990_000L))
    }

    @Test
    fun `returns null when the annual plan is not actually cheaper`() {
        assertNull(PriceMath.annualSavingsPercent(1_000_000L, 12_000_000L))
        assertNull(PriceMath.annualSavingsPercent(1_000_000L, 20_000_000L))
    }

    @Test
    fun `returns null for missing prices`() {
        assertNull(PriceMath.annualSavingsPercent(0L, 24_990_000L))
        assertNull(PriceMath.annualSavingsPercent(4_990_000L, 0L))
        assertNull(PriceMath.annualSavingsPercent(-1L, -1L))
    }

    @Test
    fun `derives a per-month figure from the annual price`() {
        assertEquals(2_082_500L, PriceMath.annualAsMonthlyMicros(24_990_000L))
    }
}

class WaveformSamplerTest {

    @Test
    fun `downsamples to the requested bucket count`() {
        val input = List(1_000) { it / 1_000f }

        val result = WaveformSampler.downsample(input, buckets = 64)

        assertEquals(64, result.size)
        assertTrue(result.all { it in 0f..1f })
    }

    @Test
    fun `keeps peaks rather than averaging them away`() {
        val input = listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f)

        val result = WaveformSampler.downsample(input, buckets = 2)

        assertEquals(listOf(1f, 0f), result)
    }

    @Test
    fun `passes short inputs through unchanged`() {
        val input = listOf(0.1f, 0.5f, 0.9f)

        assertEquals(input, WaveformSampler.downsample(input, buckets = 64))
    }

    @Test
    fun `handles empty and degenerate inputs`() {
        assertTrue(WaveformSampler.downsample(emptyList()).isEmpty())
        assertTrue(WaveformSampler.downsample(listOf(0.5f), buckets = 0).isEmpty())
    }

    @Test
    fun `clamps out of range samples`() {
        val result = WaveformSampler.downsample(listOf(-3f, 7f), buckets = 2)

        assertEquals(listOf(0f, 1f), result)
    }
}

class DurationFormatTest {

    @Test
    fun `formats durations under an hour as minutes and seconds`() {
        assertEquals("0:00", DurationFormat.clock(0L))
        assertEquals("0:09", DurationFormat.clock(9_400L))
        assertEquals("1:05", DurationFormat.clock(65_000L))
        assertEquals("59:59", DurationFormat.clock(3_599_000L))
    }

    @Test
    fun `formats durations over an hour with an hours field`() {
        assertEquals("1:00:00", DurationFormat.clock(3_600_000L))
        assertEquals("2:03:04", DurationFormat.clock(7_384_000L))
    }

    @Test
    fun `treats negative durations as zero`() {
        assertEquals("0:00", DurationFormat.clock(-5_000L))
    }

    @Test
    fun `shows tenths on the live timer`() {
        assertEquals("0:00.0", DurationFormat.clockWithTenths(0L))
        assertEquals("0:03.4", DurationFormat.clockWithTenths(3_450L))
        assertEquals("2:00.0", DurationFormat.clockWithTenths(120_000L))
    }

    @Test
    fun `formats file sizes in decimal units`() {
        assertEquals("0 B", DurationFormat.fileSize(0L))
        assertEquals("512 B", DurationFormat.fileSize(512L))
        assertEquals("12 KB", DurationFormat.fileSize(12_400L))
        assertEquals("1.4 MB", DurationFormat.fileSize(1_400_000L))
        assertEquals("2.50 GB", DurationFormat.fileSize(2_500_000_000L))
    }
}
