package de.familienwecker.famwake.alarm

import de.familienwecker.famwake.algorithm.AlarmDecision
import de.familienwecker.famwake.algorithm.AlarmPlanner
import de.familienwecker.famwake.model.DayProfile
import de.familienwecker.famwake.model.FamilyMember
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundAlarmResyncerTest {

    private fun member(
        id: String,
        name: String,
        earliest: LocalTime,
        latest: LocalTime,
        bathMin: Long,
        order: Int,
        deviceAlarmEnabled: Boolean? = true
    ): FamilyMember {
        val profile = DayProfile(
            isActive = true,
            earliestWakeUp = earliest,
            latestWakeUp = latest,
            bathroomDurationMinutes = bathMin,
            wantsBreakfast = false,
            leaveHomeTime = LocalTime(8, 0),
            isSimpleMode = false
        )
        return FamilyMember(
            id = id,
            name = name,
            earliestWakeUp = earliest,
            latestWakeUp = latest,
            bathroomDurationMinutes = bathMin,
            wantsBreakfast = false,
            leaveHomeTime = LocalTime(8, 0),
            sequenceOrder = order,
            deviceAlarmEnabled = deviceAlarmEnabled,
            dayProfiles = (1..7).associateWith { profile }
        )
    }

    @Test
    fun computeDecision_globalBufferShiftsWakeUpEarlier() {
        val now = LocalDateTime(2027, 1, 4, 22, 0) // Montag 22:00 -> plant Dienstag 2027-01-05
        val tz = TimeZone.of("Europe/Berlin")
        val mama = member("m1", "Mama", LocalTime(6, 0), LocalTime(7, 30), 15, 0)
        val papa = member("m2", "Papa", LocalTime(6, 0), LocalTime(7, 30), 15, 1)

        val withoutBuffer = BackgroundAlarmResyncer.computeDecision(
            members = listOf(mama, papa),
            myMemberId = "m1",
            isAlarmEnabled = true,
            globalBufferMinutes = 0L,
            vacationUntil = null,
            isAwakeToday = false,
            snoozeUntil = null,
            now = now,
            timeZone = tz
        )
        val withBuffer = BackgroundAlarmResyncer.computeDecision(
            members = listOf(mama, papa),
            myMemberId = "m1",
            isAlarmEnabled = true,
            globalBufferMinutes = 10L,
            vacationUntil = null,
            isAwakeToday = false,
            snoozeUntil = null,
            now = now,
            timeZone = tz
        )

        assertTrue(withoutBuffer is AlarmDecision.ScheduleRegular)
        assertTrue(withBuffer is AlarmDecision.ScheduleRegular)
        val d0 = withoutBuffer as AlarmDecision.ScheduleRegular
        val d10 = withBuffer as AlarmDecision.ScheduleRegular
        assertEquals(LocalDateTime(2027, 1, 5, 7, 15), d0.wakeUpTime)
        assertEquals(LocalDateTime(2027, 1, 5, 7, 5), d10.wakeUpTime)
    }

    @Test
    fun computeDecision_vacationUntilSchedulesFirstDayAfterVacation() {
        val now = LocalDateTime(2027, 1, 4, 22, 0)
        val tz = TimeZone.of("Europe/Berlin")
        val mama = member("m1", "Mama", LocalTime(6, 0), LocalTime(7, 30), 15, 0)

        val decision = BackgroundAlarmResyncer.computeDecision(
            members = listOf(mama),
            myMemberId = "m1",
            isAlarmEnabled = true,
            globalBufferMinutes = 0L,
            vacationUntil = "2027-01-06",
            isAwakeToday = false,
            snoozeUntil = null,
            now = now,
            timeZone = tz
        )

        assertTrue(decision is AlarmDecision.ScheduleRegular)
        val reg = decision as AlarmDecision.ScheduleRegular
        assertEquals(LocalDate(2027, 1, 7), reg.wakeUpTime.date)
    }

    @Test
    fun computeDecision_returnsNullWhenGlobalAlarmDisabled() {
        val now = LocalDateTime(2027, 1, 4, 22, 0)
        val tz = TimeZone.of("Europe/Berlin")
        val mama = member("m1", "Mama", LocalTime(6, 0), LocalTime(7, 30), 15, 0)

        val decision = BackgroundAlarmResyncer.computeDecision(
            members = listOf(mama),
            myMemberId = "m1",
            isAlarmEnabled = false,
            globalBufferMinutes = 5L,
            vacationUntil = null,
            isAwakeToday = false,
            snoozeUntil = null,
            now = now,
            timeZone = tz
        )

        assertEquals(null, decision)
    }
}
