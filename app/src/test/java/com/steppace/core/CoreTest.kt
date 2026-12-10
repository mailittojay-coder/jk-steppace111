package com.steppace.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CalcTest {
    @Test
    fun manualStrideWins() {
        assertEquals(0.8, Calc.strideLengthM(170, 120.0, 0.8, true), 1e-9)
    }

    @Test
    fun flatStrideFromHeight() {
        assertEquals(1.70 * 0.415, Calc.strideLengthM(170, null, null, false), 1e-9)
    }

    @Test
    fun strideGrowsWithCadence() {
        val slow = Calc.strideLengthM(170, 80.0, null, true)
        val fast = Calc.strideLengthM(170, 140.0, null, true)
        assertTrue(fast > slow)
    }

    @Test
    fun paceFromSpeed() {
        // 1.25 m/s is 4.5 km/h, which is 800 s/km (13:20).
        assertEquals(800.0, Calc.paceSecPerKm(1.25)!!, 1e-9)
        assertNull(Calc.paceSecPerKm(0.1))
        assertNull(Calc.paceSecPerKm(9.0))
    }

    @Test
    fun caloriesScaleWithWeightAndTime() {
        val a = Calc.netKcal(1.4, 70, 3600.0)
        val b = Calc.netKcal(1.4, 140, 3600.0)
        assertEquals(a * 2, b, 1e-9)
        assertTrue(a > 100 && a < 300)
    }
}

class PaceEstimatorTest {
    @Test
    fun steadyWalkGivesExpectedCadence() {
        val p = PaceEstimator()
        // 2 steps per second = 120 steps/min.
        var t = 0L
        repeat(20) {
            p.onSteps(1, t)
            t += 500
        }
        val c = p.cadenceSpm
        assertNotNull(c)
        assertEquals(120.0, c!!, 6.0)
    }

    @Test
    fun decaysToNullWhenStopped() {
        val p = PaceEstimator()
        var t = 0L
        repeat(20) {
            p.onSteps(1, t)
            t += 500
        }
        assertNotNull(p.update(t))
        assertNull(p.update(t + 10_000))
    }

    @Test
    fun tooFewStepsGiveNothing() {
        val p = PaceEstimator()
        p.onSteps(1, 0)
        p.onSteps(1, 600)
        assertNull(p.cadenceSpm)
    }

    @Test
    fun pauseResetsWindow() {
        val p = PaceEstimator()
        var t = 0L
        repeat(15) { p.onSteps(1, t); t += 500 }
        t += 20_000
        p.onSteps(1, t)
        assertNull(p.cadenceSpm)
    }
}

class SessionStateTest {
    private fun fresh(unit: Double = 1000.0) =
        SessionState(startedAtMs = 0L, segmentStartElapsed = 0L, splitUnitM = unit)

    @Test
    fun movingTimeExcludesPauses() {
        var s = fresh()
        s = s.copy(accumulatedMs = s.movingMs(10_000), segmentStartElapsed = null)
        assertEquals(10_000L, s.movingMs(500_000))
        s = s.copy(segmentStartElapsed = 100_000)
        assertEquals(15_000L, s.movingMs(105_000))
    }

    @Test
    fun ignoresStepsWhilePaused() {
        val s = fresh().copy(segmentStartElapsed = null)
        val after = s.applySteps(5, 4.0, 1.0, 600.0, 1000)
        assertEquals(0, after.steps)
    }

    @Test
    fun recordsSplitsAtEachBoundary() {
        var s = fresh()
        // 1.2 km after 600 s, then 2.1 km after 1100 s.
        s = s.applySteps(100, 1200.0, 50.0, 500.0, 600_000)
        assertEquals(listOf(600), s.splitsSec)
        s = s.applySteps(100, 900.0, 40.0, 500.0, 1_100_000)
        assertEquals(listOf(600, 500), s.splitsSec)
    }

    @Test
    fun bestPaceNeedsEnoughSteps() {
        var s = fresh()
        s = s.applySteps(5, 3.0, 0.1, 300.0, 3000)
        assertNull(s.bestPaceSecPerKm)
        s = s.applySteps(20, 14.0, 0.5, 420.0, 12_000)
        assertEquals(420.0, s.bestPaceSecPerKm!!, 1e-9)
        s = s.applySteps(20, 14.0, 0.5, 500.0, 24_000)
        assertEquals(420.0, s.bestPaceSecPerKm!!, 1e-9)
    }

    @Test
    fun codecRoundTrips() {
        val s = SessionState(
            startedAtMs = 123L,
            accumulatedMs = 4567L,
            segmentStartElapsed = null,
            steps = 99,
            distanceM = 70.25,
            calories = 3.5,
            bestPaceSecPerKm = 480.0,
            splitsSec = listOf(610, 590),
            lastSplitMovingMs = 1_200_000L,
            splitUnitM = 1609.344,
        )
        assertEquals(s, SessionCodec.decode(SessionCodec.encode(s)))

        val running = s.copy(segmentStartElapsed = 42L, bestPaceSecPerKm = null, splitsSec = emptyList())
        assertEquals(running, SessionCodec.decode(SessionCodec.encode(running)))
    }

    @Test
    fun codecRejectsGarbage() {
        assertNull(SessionCodec.decode(null))
        assertNull(SessionCodec.decode(""))
        assertNull(SessionCodec.decode("1|2|3"))
        assertNull(SessionCodec.decode("a|b|c|d|e|f|g|h|i|j"))
    }
}

class StatsTest {
    private val today = LocalDate.of(2026, 12, 10)

    private fun pt(daysAgo: Int, steps: Int, goal: Int = 8000) =
        DayPoint(today.minusDays(daysAgo.toLong()), steps, goal, steps * 0.7)

    @Test
    fun seriesFillsMissingDaysWithZero() {
        val records = mapOf(today to pt(0, 5000), today.minusDays(2) to pt(2, 9000))
        val s = Stats.series(records, today, 4, 8000)
        assertEquals(4, s.size)
        assertEquals(today.minusDays(3), s.first().date)
        assertEquals(today, s.last().date)
        assertEquals(listOf(0, 9000, 0, 5000), s.map { it.steps })
    }

    @Test
    fun summaryIgnoresEmptyDaysForAverage() {
        val sum = Stats.summarize(listOf(pt(3, 0), pt(2, 10_000), pt(1, 6000), pt(0, 8000)))
        assertEquals(8000, sum.avgSteps)
        assertEquals(10_000, sum.bestSteps)
        assertEquals(24_000L, sum.totalSteps)
        assertEquals(2, sum.goalsHit)
        assertEquals(3, sum.activeDays)
    }

    @Test
    fun streakSurvivesAnUnfinishedToday() {
        val met = mapOf(
            today.minusDays(1) to true,
            today.minusDays(2) to true,
            today.minusDays(3) to false,
        )
        assertEquals(2, Stats.currentStreak(met, today))
        assertEquals(3, Stats.currentStreak(met + (today to true), today))
        assertEquals(0, Stats.currentStreak(emptyMap(), today))
    }

    @Test
    fun hourlyCodecHandlesShortAndBadInput() {
        val decoded = Hourly.decode("1,2,x,4")
        assertEquals(24, decoded.size)
        assertEquals(listOf(1, 2, 0, 4), decoded.take(4))
        assertEquals("1,2,3", Hourly.encode(listOf(1, 2, 3)))
    }
}

class AvgCadenceTest {
    @Test
    fun averageIsStepsPerActiveMinute() {
        // 6000 steps in 50 active minutes = 120 steps/min.
        assertEquals(120.0, Stats.avgCadenceSpm(6000, 3000)!!, 1e-9)
    }

    @Test
    fun needsAMinuteOfActivity() {
        assertNull(Stats.avgCadenceSpm(100, 59))
        assertNull(Stats.avgCadenceSpm(0, 600))
        assertNotNull(Stats.avgCadenceSpm(100, 60))
    }
}

class WeekAndCsvTest {
    // Thursday 10 Dec 2026, so the week began on Monday 7 Dec.
    private val today = LocalDate.of(2026, 12, 10)

    private fun pt(date: LocalDate, steps: Int) = DayPoint(date, steps, 8000, 0.0)

    @Test
    fun weekStartIsMonday() {
        assertEquals(LocalDate.of(2026, 12, 7), Stats.weekStart(today))
        assertEquals(LocalDate.of(2026, 12, 7), Stats.weekStart(LocalDate.of(2026, 12, 7)))
        assertEquals(LocalDate.of(2026, 12, 7), Stats.weekStart(LocalDate.of(2026, 12, 13)))
    }

    @Test
    fun weekStepsCountsOnlyThisWeekUpToToday() {
        val records = listOf(
            pt(LocalDate.of(2026, 12, 6), 9999), // last Sunday: excluded
            pt(LocalDate.of(2026, 12, 7), 1000),
            pt(LocalDate.of(2026, 12, 9), 2000),
            pt(today, 500),
            pt(LocalDate.of(2026, 12, 11), 7777), // future: excluded
        ).associateBy { it.date }
        assertEquals(3500, Stats.weekSteps(records, today))
        assertEquals(0, Stats.weekSteps(emptyMap(), today))
    }

    @Test
    fun csvEscapesSpecialCharacters() {
        assertEquals("plain", Csv.escape("plain"))
        assertEquals("\"a,b\"", Csv.escape("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", Csv.escape("say \"hi\""))
        assertEquals("", Csv.escape(null))
        assertEquals("1.500", Csv.escape(1.5))
        assertEquals("", Csv.escape(Double.NaN))
    }

    @Test
    fun csvBuildsHeaderAndRows() {
        val text = Csv.build(listOf("a", "b"), listOf(listOf(1, "x,y"), listOf(null, 2.0)))
        assertEquals("a,b\r\n1,\"x,y\"\r\n,2.000\r\n", text)
    }
}

class FormatTest {
    @Test
    fun paceFormatting() {
        assertEquals("10:00", Format.pace(600.0, UnitSystem.METRIC))
        assertEquals("16:06", Format.pace(600.0, UnitSystem.IMPERIAL))
        assertEquals("--:--", Format.pace(null, UnitSystem.METRIC))
        assertEquals("--:--", Format.pace(Double.POSITIVE_INFINITY, UnitSystem.METRIC))
    }

    @Test
    fun durationFormatting() {
        assertEquals("05:09", Format.duration(309))
        assertEquals("1:02:05", Format.duration(3725))
        assertEquals("00:00", Format.duration(-4))
        assertEquals("1h 23m", Format.activeTime(83 * 60L))
        assertEquals("7m", Format.activeTime(7 * 60L))
    }

    @Test
    fun distanceAndSpeed() {
        assertEquals("1.61", Format.distance(1609.344, UnitSystem.METRIC))
        assertEquals("1.00", Format.distance(1609.344, UnitSystem.IMPERIAL))
        assertEquals("5.0", Format.speed(1.3889, UnitSystem.METRIC))
    }
}
