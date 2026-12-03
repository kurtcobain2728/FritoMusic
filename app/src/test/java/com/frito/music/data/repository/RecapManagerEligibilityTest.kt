package com.frito.music.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class RecapManagerEligibilityTest {

    private val utc: ZoneId = ZoneId.of("UTC")

    private fun epochUtc(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(utc).toInstant().toEpochMilli()

    @Test
    fun daily_requiresAtLeastOnePlayToday_andLocksUntilNextCalendarDay() {
        val install = epochUtc(2026, 12, 3, 8, 0)
        val todayNoon = epochUtc(2026, 12, 3, 12, 0)

        // 0 canciones hoy -> bloqueado sin días faltantes
        val noPlays = RecapManager.computeEligibility(
            period = RecapPeriod.DAILY,
            nowMs = todayNoon,
            installTimeMs = install,
            lastGeneratedMs = 0L,
            playsInPeriod = 0,
            hasSavedSnapshot = false,
            zoneId = utc
        )
        assertFalse(noPlays.canGenerate)
        assertEquals(0, noPlays.daysRemaining)
        assertNull(noPlays.nextAvailableDateText)

        // Con 1 canción hoy y sin haber generado aún -> disponible
        val ready = RecapManager.computeEligibility(
            period = RecapPeriod.DAILY,
            nowMs = todayNoon,
            installTimeMs = install,
            lastGeneratedMs = 0L,
            playsInPeriod = 1,
            hasSavedSnapshot = false,
            zoneId = utc
        )
        assertTrue(ready.canGenerate)
        assertEquals(0, ready.daysRemaining)

        // Generado hoy 03/12 a las 10:00, consultado hoy 03/12 a las 23:00 -> falta 1 día (04/12/2026)
        val generatedToday = RecapManager.computeEligibility(
            period = RecapPeriod.DAILY,
            nowMs = epochUtc(2026, 12, 3, 23, 0),
            installTimeMs = install,
            lastGeneratedMs = epochUtc(2026, 12, 3, 10, 0),
            playsInPeriod = 5,
            hasSavedSnapshot = true,
            zoneId = utc
        )
        assertFalse(generatedToday.canGenerate)
        assertEquals(1, generatedToday.daysRemaining)
        assertEquals("04/12/2026", generatedToday.nextAvailableDateText)
        assertTrue(generatedToday.hasSavedSnapshot)

        // Al pasar al día siguiente 04/12/2026 con al menos 1 canción hoy -> vuelve a habilitarse
        val nextDayReady = RecapManager.computeEligibility(
            period = RecapPeriod.DAILY,
            nowMs = epochUtc(2026, 12, 4, 0, 5),
            installTimeMs = install,
            lastGeneratedMs = epochUtc(2026, 12, 3, 23, 0),
            playsInPeriod = 1,
            hasSavedSnapshot = true,
            zoneId = utc
        )
        assertTrue(nextDayReady.canGenerate)
        assertEquals(0, nextDayReady.daysRemaining)
    }

    @Test
    fun monthly_tracksThirtyDaysSinceInstallAndResetsForNextMonthAfterGeneration() {
        val install = epochUtc(2026, 12, 3, 9, 0)

        // Recién instalada -> faltan 30 días
        val day0 = RecapManager.computeEligibility(
            period = RecapPeriod.MONTHLY,
            nowMs = epochUtc(2026, 12, 3, 18, 0),
            installTimeMs = install,
            lastGeneratedMs = 0L,
            playsInPeriod = 10,
            hasSavedSnapshot = false,
            zoneId = utc
        )
        assertFalse(day0.canGenerate)
        assertEquals(30, day0.daysRemaining)
        assertEquals(0, day0.elapsedDays)
        assertEquals(30, day0.requiredDays)
        assertEquals("02/01/2027", day0.nextAvailableDateText)

        // 15 días después -> faltan 15 días
        val day15 = RecapManager.computeEligibility(
            period = RecapPeriod.MONTHLY,
            nowMs = epochUtc(2026, 12, 18, 12, 0),
            installTimeMs = install,
            lastGeneratedMs = 0L,
            playsInPeriod = 25,
            hasSavedSnapshot = false,
            zoneId = utc
        )
        assertFalse(day15.canGenerate)
        assertEquals(15, day15.daysRemaining)
        assertEquals(15, day15.elapsedDays)

        // Día 30 sin reproducciones -> aún no se habilita por falta de canciones
        val day30NoPlays = RecapManager.computeEligibility(
            period = RecapPeriod.MONTHLY,
            nowMs = epochUtc(2027, 1, 2, 12, 0),
            installTimeMs = install,
            lastGeneratedMs = 0L,
            playsInPeriod = 0,
            hasSavedSnapshot = false,
            zoneId = utc
        )
        assertFalse(day30NoPlays.canGenerate)
        assertEquals(0, day30NoPlays.daysRemaining)

        // Día 30 con reproducciones -> disponible
        val day30Ready = RecapManager.computeEligibility(
            period = RecapPeriod.MONTHLY,
            nowMs = epochUtc(2027, 1, 2, 12, 0),
            installTimeMs = install,
            lastGeneratedMs = 0L,
            playsInPeriod = 12,
            hasSavedSnapshot = false,
            zoneId = utc
        )
        assertTrue(day30Ready.canGenerate)
        assertEquals(0, day30Ready.daysRemaining)

        // Recién generado en día 30 -> se bloquea por otros 30 días
        val lockedAgain = RecapManager.computeEligibility(
            period = RecapPeriod.MONTHLY,
            nowMs = epochUtc(2027, 1, 2, 12, 5),
            installTimeMs = install,
            lastGeneratedMs = epochUtc(2027, 1, 2, 12, 0),
            playsInPeriod = 12,
            hasSavedSnapshot = true,
            zoneId = utc
        )
        assertFalse(lockedAgain.canGenerate)
        assertEquals(30, lockedAgain.daysRemaining)
        assertEquals("01/02/2027", lockedAgain.nextAvailableDateText)
    }

    @Test
    fun annual_tracks365DaysSinceInstallAndResetsForNextYearAfterGeneration() {
        val install = epochUtc(2026, 12, 3, 9, 0)

        val day0 = RecapManager.computeEligibility(
            period = RecapPeriod.ANNUAL,
            nowMs = epochUtc(2026, 12, 3, 18, 0),
            installTimeMs = install,
            lastGeneratedMs = 0L,
            playsInPeriod = 5,
            hasSavedSnapshot = false,
            zoneId = utc
        )
        assertFalse(day0.canGenerate)
        assertEquals(365, day0.daysRemaining)
        assertEquals(0, day0.elapsedDays)
        assertEquals(365, day0.requiredDays)
        assertEquals("03/12/2027", day0.nextAvailableDateText)

        // 100 días después -> faltan 265 días
        val day100 = RecapManager.computeEligibility(
            period = RecapPeriod.ANNUAL,
            nowMs = epochUtc(2027, 3, 13, 12, 0),
            installTimeMs = install,
            lastGeneratedMs = 0L,
            playsInPeriod = 140,
            hasSavedSnapshot = false,
            zoneId = utc
        )
        assertFalse(day100.canGenerate)
        assertEquals(265, day100.daysRemaining)
        assertEquals(100, day100.elapsedDays)

        // Al cumplir 365 días con canciones -> habilitado
        val day365Ready = RecapManager.computeEligibility(
            period = RecapPeriod.ANNUAL,
            nowMs = epochUtc(2027, 12, 3, 12, 0),
            installTimeMs = install,
            lastGeneratedMs = 0L,
            playsInPeriod = 500,
            hasSavedSnapshot = false,
            zoneId = utc
        )
        assertTrue(day365Ready.canGenerate)
        assertEquals(0, day365Ready.daysRemaining)

        // Generado el 03/12/2027 -> faltan 365 días para el próximo (02/12/2028 por año bisiesto)
        val afterGen = RecapManager.computeEligibility(
            period = RecapPeriod.ANNUAL,
            nowMs = epochUtc(2027, 12, 3, 12, 10),
            installTimeMs = install,
            lastGeneratedMs = epochUtc(2027, 12, 3, 12, 0),
            playsInPeriod = 500,
            hasSavedSnapshot = true,
            zoneId = utc
        )
        assertFalse(afterGen.canGenerate)
        assertEquals(365, afterGen.daysRemaining)
        assertEquals("02/12/2028", afterGen.nextAvailableDateText)
    }
}
