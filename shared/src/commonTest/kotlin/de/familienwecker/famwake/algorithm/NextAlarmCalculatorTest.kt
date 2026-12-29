package de.familienwecker.famwake.algorithm

import de.familienwecker.famwake.model.DayProfile
import de.familienwecker.famwake.model.FamilyMember
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class NextAlarmCalculatorTest {

    private fun testMember(
        id: String = "m1",
        name: String = "Papa",
        earliestWakeUp: LocalTime = LocalTime(6, 30),
        latestWakeUp: LocalTime = LocalTime(7, 0),
        bathroomDurationMinutes: Long = 20L,
        dayProfiles: Map<Int, DayProfile>? = null,
        isPaused: Boolean = false,
        deviceAlarmEnabled: Boolean? = true
    ) = FamilyMember(
        id = id,
        name = name,
        earliestWakeUp = earliestWakeUp,
        latestWakeUp = latestWakeUp,
        bathroomDurationMinutes = bathroomDurationMinutes,
        wantsBreakfast = true,
        dayProfiles = dayProfiles,
        isPaused = isPaused,
        deviceAlarmEnabled = deviceAlarmEnabled
    )

    @Test
    fun calculateNextAlarmFromSavedTime_beforeAlarm_schedulesForToday() {
        val alarmTime = LocalTime(6, 30)
        val now = LocalDateTime(LocalDate(2026, 11, 3), LocalTime(5, 45))
        val next = NextAlarmCalculator.calculateNextAlarmFromSavedTime(alarmTime, now)

        assertEquals(LocalDate(2026, 11, 3), next.date)
        assertEquals(LocalTime(6, 30), next.time)
    }

    @Test
    fun calculateNextAlarmFromSavedTime_afterAlarm_schedulesForTomorrow() {
        val alarmTime = LocalTime(6, 30)
        val now = LocalDateTime(LocalDate(2026, 11, 3), LocalTime(7, 15))
        val next = NextAlarmCalculator.calculateNextAlarmFromSavedTime(alarmTime, now)

        assertEquals(LocalDate(2026, 11, 4), next.date)
        assertEquals(LocalTime(6, 30), next.time)
    }

    @Test
    fun calculateNextWakeUpForDate_respectsVacation() {
        val member = testMember()
        val targetDate = LocalDate(2026, 11, 4)
        val wakeUp = NextAlarmCalculator.calculateNextWakeUpForDate(
            members = listOf(member),
            targetMemberId = "m1",
            targetDate = targetDate,
            vacationUntil = "2026-11-05"
        )
        assertNull(wakeUp)
    }

    @Test
    fun calculateNextWakeUpForDate_respectsDayProfile() {
        // Mittwoch, 4. Nov 2026 ist DayOfWeek 3 (Wednesday)
        val targetDate = LocalDate(2026, 11, 4)
        assertEquals(3, targetDate.dayOfWeek.value)

        val wedProfile = DayProfile(
            isActive = true,
            earliestWakeUp = LocalTime(6, 45),
            latestWakeUp = LocalTime(7, 30),
            bathroomDurationMinutes = 15L
        )
        val member = testMember(dayProfiles = mapOf(3 to wedProfile))

        val wakeUp = NextAlarmCalculator.calculateNextWakeUpForDate(
            members = listOf(member),
            targetMemberId = "m1",
            targetDate = targetDate
        )

        assertNotNull(wakeUp)
        assertEquals(targetDate, wakeUp.date)
        assertEquals(LocalTime(7, 0), wakeUp.time)
    }

    @Test
    fun calculateNextWakeUpForDate_inactiveDayProfile_returnsNull() {
        val targetDate = LocalDate(2026, 11, 4)
        val wedProfile = DayProfile(isActive = false)
        val member = testMember(dayProfiles = mapOf(3 to wedProfile))

        val wakeUp = NextAlarmCalculator.calculateNextWakeUpForDate(
            members = listOf(member),
            targetMemberId = "m1",
            targetDate = targetDate
        )

        assertNull(wakeUp)
    }

    @Test
    fun calculateNextWakeUpForDate_missingKeyInDayProfiles_returnsNull() {
        // Mittwoch (3) fehlt im gesetzten dayProfiles-Dictionary (nur Montag = 1 vorhanden) -> pausiert
        val targetDate = LocalDate(2026, 11, 4)
        val monProfile = DayProfile(isActive = true)
        val member = testMember(dayProfiles = mapOf(1 to monProfile))

        val wakeUp = NextAlarmCalculator.calculateNextWakeUpForDate(
            members = listOf(member),
            targetMemberId = "m1",
            targetDate = targetDate
        )

        assertNull(wakeUp)
    }

    @Test
    fun resolveEffectiveMember_withoutDayProfiles_appliesSnoozeForTodayAndClearsForTomorrow() {
        val now = kotlinx.datetime.Clock.System.now()
            .let { kotlinx.datetime.Instant.fromEpochMilliseconds(it.toEpochMilliseconds()) }
        val tz = kotlinx.datetime.TimeZone.currentSystemDefault()
        val today = kotlinx.datetime.LocalDateTime(
            kotlinx.datetime.LocalDate(2026, 12, 23),
            kotlinx.datetime.LocalTime(7, 10)
        )
        // Test mit explizitem date = today via calculateNextWakeUpForDate nicht möglich da resolveEffectiveMember Clock.System nutzt;
        // Daher prüfen wir mit zukünftigem snoozeUntil heute (Clock.System + 10 Min) über resolveEffectiveMember:
        val nowInstant = kotlinx.datetime.Clock.System.now()
        val futureSnooze = kotlinx.datetime.Instant.fromEpochMilliseconds(nowInstant.toEpochMilliseconds() + 10 * 60 * 1000)
            .let { kotlinx.datetime.LocalDateTime.parse(it.toString().substringBefore("Z").substringBefore(".")) }
        val todayDate = futureSnooze.date
        val tomorrowDate = kotlinx.datetime.LocalDate.fromEpochDays(todayDate.toEpochDays() + 1)

        val member = testMember(bathroomDurationMinutes = 20L, dayProfiles = null).copy(
            snoozeUntil = futureSnooze,
            snoozeCount = 1
        )

        val resolvedToday = NextAlarmCalculator.resolveEffectiveMember(member, forDate = todayDate, timeZone = kotlinx.datetime.TimeZone.UTC)
        assertEquals(futureSnooze.time, resolvedToday.earliestWakeUp)
        assertEquals(futureSnooze.time, resolvedToday.latestWakeUp)
        assertEquals(15L, resolvedToday.bathroomDurationMinutes) // 5 Min. Badzeit absorbiert

        val resolvedTomorrow = NextAlarmCalculator.resolveEffectiveMember(member, forDate = tomorrowDate, timeZone = kotlinx.datetime.TimeZone.UTC)
        assertEquals(LocalTime(6, 30), resolvedTomorrow.earliestWakeUp)
        assertNull(resolvedTomorrow.snoozeUntil)
        assertEquals(0, resolvedTomorrow.snoozeCount)
    }
}
