package de.familienwecker.famwake.algorithm

import de.familienwecker.famwake.model.DayProfile
import de.familienwecker.famwake.model.FamilyMember
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AlarmPlannerTest {

    private val tz = TimeZone.UTC

    private fun member(
        id: String = "m1",
        name: String = "Mama",
        earliest: LocalTime = LocalTime(6, 30),
        latest: LocalTime = LocalTime(7, 30),
        leave: LocalTime = LocalTime(8, 0),
        activeDays: Set<Int> = (1..7).toSet()
    ): FamilyMember {
        val profiles = (1..7).associateWith { dow ->
            DayProfile(
                isActive = dow in activeDays,
                earliestWakeUp = earliest,
                latestWakeUp = latest,
                bathroomDurationMinutes = 20,
                wantsBreakfast = false,
                leaveHomeTime = leave
            )
        }
        return FamilyMember(
            id = id,
            name = name,
            earliestWakeUp = earliest,
            latestWakeUp = latest,
            bathroomDurationMinutes = 20,
            wantsBreakfast = false,
            leaveHomeTime = leave,
            dayProfiles = profiles
        )
    }

    @Test
    fun planSchedules_vacationActive_skipsToFirstActiveDayAfterVacation() {
        // 2026-09-10 = Donnerstag (4). Urlaub bis 2026-09-17 (Donnerstag).
        // Erster Tag nach Urlaub: 2026-09-18 (Freitag, 5). Nur Montag (1) aktiv -> 2026-09-21.
        val m = member(activeDays = setOf(1))
        val now = LocalDateTime(2026, 9, 10, 6, 0)

        val result = AlarmPlanner.planSchedules(
            members = listOf(m),
            myMemberId = "m1",
            selectedDate = null,
            globalBufferMinutes = 0,
            vacationUntil = "2026-09-17",
            isAwakeToday = false,
            now = now,
            timeZone = tz
        )

        assertEquals(LocalDate(2026, 9, 21), result.deviceSchedule.targetDate)
    }

    @Test
    fun planSchedules_invalidVacationString_fallsBackToTomorrow() {
        val m = member()
        val now = LocalDateTime(2026, 9, 10, 6, 0)

        val result = AlarmPlanner.planSchedules(
            members = listOf(m),
            myMemberId = "m1",
            selectedDate = null,
            globalBufferMinutes = 0,
            vacationUntil = "not-a-date",
            isAwakeToday = false,
            now = now,
            timeZone = tz
        )

        // invalid date string compares lexicographically: "2026-09-10" <= "not-a-date" is true,
        // parsing fails -> fallback to tomorrow (2026-09-11)
        assertEquals(LocalDate(2026, 9, 11), result.deviceSchedule.targetDate)
    }

    @Test
    fun planSchedules_isAwakeToday_movesDeviceScheduleToTomorrow() {
        val m = member(earliest = LocalTime(6, 30), latest = LocalTime(7, 30))
        val now = LocalDateTime(2026, 9, 10, 6, 0)

        val result = AlarmPlanner.planSchedules(
            members = listOf(m),
            myMemberId = "m1",
            selectedDate = null,
            globalBufferMinutes = 0,
            vacationUntil = null,
            isAwakeToday = true,
            now = now,
            timeZone = tz
        )

        assertEquals(LocalDate(2026, 9, 11), result.deviceSchedule.targetDate)
    }

    @Test
    fun decideAlarmAction_activeSnoozeTakesPrecedenceOverRegularSchedule() {
        val m = member()
        val now = LocalDateTime(2026, 9, 10, 7, 1)
        val plan = AlarmPlanner.planSchedules(
            members = listOf(m),
            myMemberId = "m1",
            selectedDate = null,
            globalBufferMinutes = 0,
            vacationUntil = null,
            isAwakeToday = false,
            now = now,
            timeZone = tz
        )
        val snoozeUntil = LocalDateTime(2026, 9, 10, 7, 6)

        val decision = AlarmPlanner.decideAlarmAction(
            schedule = plan.deviceSchedule,
            myMemberId = "m1",
            isAwakeToday = false,
            vacationUntil = null,
            snoozeUntil = snoozeUntil,
            now = now,
            timeZone = tz
        )

        val snooze = assertIs<AlarmDecision.ScheduleSnooze>(decision)
        assertEquals(snoozeUntil, snooze.wakeUpTime)
        assertEquals("m1", snooze.memberId)
    }

    @Test
    fun decideAlarmAction_withinGracePeriod_keepsExistingAlarm() {
        // 2026-09-10 is Thursday (4). WakeUp is 07:30. At 07:32 (2 min after), deviceTargetDate is tomorrow,
        // but we are inside the 5-minute grace period and not awake yet -> KeepGracePeriod.
        val m = member(earliest = LocalTime(7, 30), latest = LocalTime(7, 30), leave = LocalTime(8, 0))
        val now = LocalDateTime(2026, 9, 10, 7, 32)
        val plan = AlarmPlanner.planSchedules(
            members = listOf(m),
            myMemberId = "m1",
            selectedDate = null,
            globalBufferMinutes = 0,
            vacationUntil = null,
            isAwakeToday = false,
            now = now,
            timeZone = tz
        )

        val decision = AlarmPlanner.decideAlarmAction(
            schedule = plan.deviceSchedule,
            myMemberId = "m1",
            isAwakeToday = false,
            vacationUntil = null,
            snoozeUntil = null,
            now = now,
            timeZone = tz
        )

        assertIs<AlarmDecision.KeepGracePeriod>(decision)
    }

    @Test
    fun decideRebootAlarm_missedWithin30Min_triggersImmediate() {
        val saved = LocalDateTime(2026, 9, 10, 7, 0)
        val now = LocalDateTime(2026, 9, 10, 7, 15)

        val decision = AlarmPlanner.decideRebootAlarm(savedDateTime = saved, now = now)
        assertTrue(decision.isImmediateMissed)
        assertEquals(LocalDateTime(2026, 9, 10, 7, 15, 10), decision.targetDateTime)
    }

    @Test
    fun decideRebootAlarm_missedOver30Min_notifiesAndSchedulesNextDay() {
        val saved = LocalDateTime(2026, 9, 10, 7, 0)
        val now = LocalDateTime(2026, 9, 10, 8, 0)

        val decision = AlarmPlanner.decideRebootAlarm(savedDateTime = saved, now = now)
        assertTrue(!decision.isImmediateMissed)
        assertTrue(decision.notifyMissed)
        assertEquals(LocalDateTime(2026, 9, 11, 7, 0), decision.targetDateTime)
    }

    @Test
    fun planSchedules_weekendGap_skipsToMonday() {
        // 2026-09-11 is Friday (5). Only Mon..Fri (1..5) active, Sa/So inactive.
        // After waking up on Friday (isAwakeToday = true), next alarm must be Monday 2026-09-14.
        val m = member(activeDays = setOf(1, 2, 3, 4, 5))
        val now = LocalDateTime(2026, 9, 11, 7, 35)

        val result = AlarmPlanner.planSchedules(
            members = listOf(m),
            myMemberId = "m1",
            selectedDate = null,
            globalBufferMinutes = 0,
            vacationUntil = null,
            isAwakeToday = true,
            now = now,
            timeZone = tz
        )

        assertEquals(LocalDate(2026, 9, 14), result.deviceSchedule.targetDate)
        assertTrue(result.deviceSchedule.memberSchedules.any { it.member.id == "m1" })
    }

    @Test
    fun decideAlarmAction_gracePeriodAcrossDifferentNextDayWakeTime() {
        // Friday (2026-09-11) wake time is 07:00, Saturday (2026-09-12) wake time is 08:30.
        // At Friday 07:02 (within 5-min grace period of 07:00), deviceSchedule already jumped to Saturday 08:30.
        // Grace period must still be detected using Friday's 07:00 wake time!
        val profiles = (1..7).associateWith { dow ->
            DayProfile(
                isActive = true,
                earliestWakeUp = if (dow == 6) LocalTime(8, 30) else LocalTime(7, 0),
                latestWakeUp = if (dow == 6) LocalTime(8, 30) else LocalTime(7, 0),
                bathroomDurationMinutes = 20,
                wantsBreakfast = false,
                leaveHomeTime = if (dow == 6) LocalTime(9, 0) else LocalTime(7, 30)
            )
        }
        val m = FamilyMember(
            id = "m1",
            name = "Mama",
            earliestWakeUp = LocalTime(7, 0),
            latestWakeUp = LocalTime(7, 0),
            bathroomDurationMinutes = 20,
            wantsBreakfast = false,
            leaveHomeTime = LocalTime(7, 30),
            dayProfiles = profiles
        )
        val now = LocalDateTime(2026, 9, 11, 7, 2)
        val plan = AlarmPlanner.planSchedules(
            members = listOf(m),
            myMemberId = "m1",
            selectedDate = null,
            globalBufferMinutes = 0,
            vacationUntil = null,
            isAwakeToday = false,
            now = now,
            timeZone = tz
        )

        val decision = AlarmPlanner.decideAlarmAction(
            schedule = plan.deviceSchedule,
            myMemberId = "m1",
            isAwakeToday = false,
            vacationUntil = null,
            snoozeUntil = null,
            now = now,
            timeZone = tz
        )

        assertIs<AlarmDecision.KeepGracePeriod>(decision)
    }

    @Test
    fun planSchedules_myProfileInactiveTodayWhileOtherMemberPending_looksAhead7Days() {
        // 2026-09-10 = Donnerstag (4). m1 (ich) nur montags (1) aktiv; m2 (Papa) heute um 09:00 aktiv.
        val m1 = member(id = "m1", name = "Mama", activeDays = setOf(1))
        val m2 = member(
            id = "m2",
            name = "Papa",
            earliest = LocalTime(8, 30),
            latest = LocalTime(9, 0),
            leave = LocalTime(9, 30),
            activeDays = setOf(4)
        )
        val now = LocalDateTime(2026, 9, 10, 8, 0)

        val result = AlarmPlanner.planSchedules(
            members = listOf(m1, m2),
            myMemberId = "m1",
            selectedDate = null,
            globalBufferMinutes = 0,
            vacationUntil = null,
            isAwakeToday = false,
            now = now,
            timeZone = tz
        )

        assertEquals(LocalDate(2026, 9, 14), result.deviceSchedule.targetDate)
        val decision = AlarmPlanner.decideAlarmAction(
            schedule = result.deviceSchedule,
            myMemberId = "m1",
            isAwakeToday = false,
            vacationUntil = null,
            snoozeUntil = null,
            now = now,
            timeZone = tz
        )
        val regular = assertIs<AlarmDecision.ScheduleRegular>(decision)
        assertEquals(LocalDate(2026, 9, 14), regular.targetDate)
        assertEquals("m1", regular.memberId)
    }

    @Test
    fun planSchedules_unclaimedDeviceWhileOtherMemberPending_staysToday() {
        val m1 = member(id = "m1", name = "Mama", activeDays = setOf(1))
        val m2 = member(
            id = "m2",
            name = "Papa",
            earliest = LocalTime(8, 30),
            latest = LocalTime(9, 0),
            leave = LocalTime(9, 30),
            activeDays = setOf(4)
        )
        val now = LocalDateTime(2026, 9, 10, 8, 0)

        val result = AlarmPlanner.planSchedules(
            members = listOf(m1, m2),
            myMemberId = null,
            selectedDate = null,
            globalBufferMinutes = 0,
            vacationUntil = null,
            isAwakeToday = false,
            now = now,
            timeZone = tz
        )

        assertEquals(LocalDate(2026, 9, 10), result.deviceSchedule.targetDate)
    }

    @Test
    fun decideAlarmAction_awakeTodayWithFutureTargetDate_ignoresActiveSnooze() {
        val m = member()
        val now = LocalDateTime(2026, 9, 10, 7, 1)
        val plan = AlarmPlanner.planSchedules(
            members = listOf(m),
            myMemberId = "m1",
            selectedDate = null,
            globalBufferMinutes = 0,
            vacationUntil = null,
            isAwakeToday = true,
            now = now,
            timeZone = tz
        )
        val snoozeUntil = LocalDateTime(2026, 9, 10, 7, 6)

        val decision = AlarmPlanner.decideAlarmAction(
            schedule = plan.deviceSchedule,
            myMemberId = "m1",
            isAwakeToday = true,
            vacationUntil = null,
            snoozeUntil = snoozeUntil,
            now = now,
            timeZone = tz
        )

        val regular = assertIs<AlarmDecision.ScheduleRegular>(decision)
        assertEquals(LocalDate(2026, 9, 11), regular.targetDate)
    }

    @Test
    fun decideRebootAlarm_activeSnoozeIn30MinMissedWindow_prioritizesSnooze() {
        val saved = LocalDateTime(2026, 9, 10, 7, 0)
        val now = LocalDateTime(2026, 9, 10, 7, 2)
        val snooze = LocalDateTime(2026, 9, 10, 7, 5)

        val decision = AlarmPlanner.decideRebootAlarm(
            savedDateTime = saved,
            now = now,
            snoozeUntilDateTime = snooze
        )

        assertTrue(decision.isSnooze)
        assertTrue(!decision.isImmediateMissed)
        assertTrue(!decision.notifyMissed)
        assertEquals(snooze, decision.targetDateTime)
    }

    @Test
    fun decideRebootAlarm_expiredSnooze_fallsBackToMissedMainAlarm() {
        val saved = LocalDateTime(2026, 9, 10, 7, 0)
        val now = LocalDateTime(2026, 9, 10, 7, 10)
        val snooze = LocalDateTime(2026, 9, 10, 7, 5)

        val decision = AlarmPlanner.decideRebootAlarm(
            savedDateTime = saved,
            now = now,
            snoozeUntilDateTime = snooze
        )

        assertTrue(!decision.isSnooze)
        assertTrue(decision.isImmediateMissed)
    }

    @Test
    fun planSchedules_sparseDayProfilesMissingWeekendKeys_skipsToMonday() {
        // 2026-09-12 = Samstag (6). dayProfiles enthält nur Montag (1) -> Sa & So fehlen und gelten als pausiert.
        val sparseMember = FamilyMember(
            id = "m1",
            name = "Mama",
            earliestWakeUp = LocalTime(6, 30),
            latestWakeUp = LocalTime(7, 30),
            bathroomDurationMinutes = 20,
            wantsBreakfast = false,
            leaveHomeTime = LocalTime(8, 0),
            dayProfiles = mapOf(
                1 to DayProfile(
                    isActive = true,
                    earliestWakeUp = LocalTime(6, 30),
                    latestWakeUp = LocalTime(7, 30),
                    bathroomDurationMinutes = 20,
                    wantsBreakfast = false,
                    leaveHomeTime = LocalTime(8, 0)
                )
            )
        )
        val now = LocalDateTime(2026, 9, 12, 6, 0)

        val result = AlarmPlanner.planSchedules(
            members = listOf(sparseMember),
            myMemberId = "m1",
            selectedDate = null,
            globalBufferMinutes = 0,
            vacationUntil = null,
            isAwakeToday = false,
            now = now,
            timeZone = tz
        )

        assertEquals(LocalDate(2026, 9, 14), result.deviceSchedule.targetDate)
        assertTrue(result.deviceSchedule.memberSchedules.any { it.member.id == "m1" })
    }

    @Test
    fun decideAlarmAction_sparseDayProfilesMissingTargetDay_cancelsDayInactive() {
        // Ziel-Datum ist Samstag (6), fehlt im gesetzten dayProfiles-Dictionary -> DAY_INACTIVE
        val sparseMember = FamilyMember(
            id = "m1",
            name = "Mama",
            earliestWakeUp = LocalTime(6, 30),
            latestWakeUp = LocalTime(7, 30),
            bathroomDurationMinutes = 20,
            wantsBreakfast = false,
            leaveHomeTime = LocalTime(8, 0),
            dayProfiles = mapOf(1 to DayProfile(isActive = true))
        )
        val targetDate = LocalDate(2026, 9, 12)
        val schedule = de.familienwecker.famwake.model.FamilySchedule(
            memberSchedules = listOf(
                de.familienwecker.famwake.model.ScheduleResult(
                    member = sparseMember,
                    wakeUpTime = LocalTime(7, 0),
                    bathroomStartTime = LocalTime(7, 0),
                    bathroomEndTime = LocalTime(7, 20)
                )
            ),
            breakfastTime = null,
            isValid = true,
            scheduleMessage = de.familienwecker.famwake.model.ScheduleMessage.OptimalPlan,
            targetDate = targetDate
        )

        val decision = AlarmPlanner.decideAlarmAction(
            schedule = schedule,
            myMemberId = "m1",
            isAwakeToday = false,
            vacationUntil = null,
            snoozeUntil = null,
            now = LocalDateTime(2026, 9, 12, 6, 0),
            timeZone = tz
        )

        val cancel = assertIs<AlarmDecision.CancelAll>(decision)
        assertEquals(AlarmCancelReason.DAY_INACTIVE, cancel.reason)
    }
}
