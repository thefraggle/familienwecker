package de.familienwecker.famwake.algorithm

import de.familienwecker.famwake.model.FamilyMember
import de.familienwecker.famwake.model.FamilySchedule
import de.familienwecker.famwake.model.ScheduleMessage
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.seconds

data class SchedulePlanResult(
    val uiSchedule: FamilySchedule,
    val deviceSchedule: FamilySchedule
)

enum class AlarmCancelReason {
    NO_MEMBER_ID,
    AWAKE_TODAY,
    VACATION,
    DAY_INACTIVE,
    NOT_FOUND
}

sealed class AlarmDecision {
    data class ScheduleSnooze(
        val wakeUpTime: LocalDateTime,
        val memberId: String,
        val memberName: String
    ) : AlarmDecision()

    data class ScheduleRegular(
        val wakeUpTime: LocalDateTime,
        val memberId: String,
        val memberName: String,
        val targetDate: LocalDate
    ) : AlarmDecision()

    data object KeepGracePeriod : AlarmDecision()

    data class CancelAll(val reason: AlarmCancelReason) : AlarmDecision()
}

data class RebootAlarmDecision(
    val targetDateTime: LocalDateTime,
    val isImmediateMissed: Boolean,
    val missedAlarmTime: LocalTime? = null,
    val notifyMissed: Boolean = false,
    val isSnooze: Boolean = false
)

/**
 * Tiefes in-process Planungs-Module für UI-Schedule, Device-Alarm-Entscheidungen
 * und Boot-Wiederherstellung. Hält alle Alarm-Regeln an einer Stelle (Locality).
 */
object AlarmPlanner {

    private const val GRACE_PERIOD_MILLIS = 300_000L
    private const val REBOOT_MISSED_WINDOW_MINUTES = 30L

    fun planSchedules(
        members: List<FamilyMember>,
        myMemberId: String?,
        selectedDate: LocalDate?,
        globalBufferMinutes: Long,
        vacationUntil: String?,
        isAwakeToday: Boolean,
        now: LocalDateTime,
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
        scheduler: Scheduler = Scheduler()
    ): SchedulePlanResult {
        val today = now.date
        val tomorrow = today.plus(1, DateTimeUnit.DAY)
        val nowTime = now.time

        val uiTargetDate = resolveUiTargetDate(
            members = members,
            selectedDate = selectedDate,
            globalBufferMinutes = globalBufferMinutes,
            today = today,
            tomorrow = tomorrow,
            nowTime = nowTime,
            timeZone = timeZone,
            scheduler = scheduler
        )
        val uiSchedule = calculateForDate(
            members = members,
            targetDate = uiTargetDate,
            globalBufferMinutes = globalBufferMinutes,
            timeZone = timeZone,
            scheduler = scheduler
        )

        val todayScheduleForGrace = calculateForDate(
            members = members,
            targetDate = today,
            globalBufferMinutes = globalBufferMinutes,
            timeZone = timeZone,
            scheduler = scheduler
        )
        val myTodayWakeUp = myMemberId?.let { id ->
            todayScheduleForGrace.memberSchedules.find { it.member.id == id }?.wakeUpTime
        }

        val deviceTargetDate = resolveDeviceTargetDate(
            members = members,
            myMemberId = myMemberId,
            globalBufferMinutes = globalBufferMinutes,
            vacationUntil = vacationUntil,
            isAwakeToday = isAwakeToday,
            today = today,
            tomorrow = tomorrow,
            nowTime = nowTime,
            timeZone = timeZone,
            scheduler = scheduler
        )
        val deviceSchedule = calculateForDate(
            members = members,
            targetDate = deviceTargetDate,
            globalBufferMinutes = globalBufferMinutes,
            timeZone = timeZone,
            scheduler = scheduler
        ).copy(myTodayWakeUpTime = myTodayWakeUp)

        return SchedulePlanResult(
            uiSchedule = uiSchedule,
            deviceSchedule = deviceSchedule
        )
    }

    fun isInGracePeriod(
        myMember: FamilyMember?,
        now: LocalDateTime,
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
        todayWakeUpOverride: LocalTime? = null
    ): Boolean {
        val today = now.date
        val myWakeUpToday = todayWakeUpOverride
            ?: myMember?.dayProfiles?.get(today.dayOfWeek.value)?.latestWakeUp
            ?: myMember?.latestWakeUp
            ?: return false
        val todayAlarmMillis = LocalDateTime(today, myWakeUpToday).toInstant(timeZone).toEpochMilliseconds()
        val nowMillis = now.toInstant(timeZone).toEpochMilliseconds()
        return (nowMillis - todayAlarmMillis) in 0..GRACE_PERIOD_MILLIS
    }

    fun decideAlarmAction(
        schedule: FamilySchedule,
        myMemberId: String?,
        isAwakeToday: Boolean,
        vacationUntil: String?,
        snoozeUntil: LocalDateTime?,
        now: LocalDateTime,
        timeZone: TimeZone = TimeZone.currentSystemDefault()
    ): AlarmDecision {
        val currentMyMemberId = myMemberId ?: return AlarmDecision.CancelAll(AlarmCancelReason.NO_MEMBER_ID)
        val today = now.date
        val tomorrow = today.plus(1, DateTimeUnit.DAY)
        val nowTime = now.time

        val myMemberSchedule = schedule.memberSchedules.find { it.member.id == currentMyMemberId }
        val targetDate = schedule.targetDate
            ?: if (myMemberSchedule != null && nowTime > myMemberSchedule.wakeUpTime) tomorrow else today

        if (isAwakeToday && targetDate == today) {
            return AlarmDecision.CancelAll(AlarmCancelReason.AWAKE_TODAY)
        }

        if (!vacationUntil.isNullOrBlank() && targetDate.toString() <= vacationUntil) {
            return AlarmDecision.CancelAll(AlarmCancelReason.VACATION)
        }

        if (!isAwakeToday && snoozeUntil != null && snoozeUntil > now) {
            val memberName = myMemberSchedule?.member?.name ?: ""
            return AlarmDecision.ScheduleSnooze(
                wakeUpTime = snoozeUntil,
                memberId = currentMyMemberId,
                memberName = memberName
            )
        }

        // Grace-Period gegen die tatsächlich geplante heutige Weckzeit (unabhängig vom Folgetag-Target)
        val graceWakeUp = schedule.myTodayWakeUpTime ?: myMemberSchedule?.wakeUpTime
        if (targetDate != today && !isAwakeToday && graceWakeUp != null) {
            val todayAlarmMillis = LocalDateTime(today, graceWakeUp).toInstant(timeZone).toEpochMilliseconds()
            val nowMillis = now.toInstant(timeZone).toEpochMilliseconds()
            if ((nowMillis - todayAlarmMillis) in 0..GRACE_PERIOD_MILLIS) {
                return AlarmDecision.KeepGracePeriod
            }
        }

        if (myMemberSchedule == null) {
            return AlarmDecision.CancelAll(AlarmCancelReason.NOT_FOUND)
        }

        val wakeUpTime = myMemberSchedule.wakeUpTime

        val dayProfiles = myMemberSchedule.member.dayProfiles
        if (dayProfiles != null && dayProfiles[targetDate.dayOfWeek.value]?.isActive != true) {
            return AlarmDecision.CancelAll(AlarmCancelReason.DAY_INACTIVE)
        }

        return AlarmDecision.ScheduleRegular(
            wakeUpTime = LocalDateTime(targetDate, wakeUpTime),
            memberId = currentMyMemberId,
            memberName = myMemberSchedule.member.name,
            targetDate = targetDate
        )
    }

    fun decideRebootAlarm(
        savedDateTime: LocalDateTime,
        now: LocalDateTime,
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
        snoozeUntilDateTime: LocalDateTime? = null
    ): RebootAlarmDecision {
        if (snoozeUntilDateTime != null && snoozeUntilDateTime > now) {
            return RebootAlarmDecision(
                targetDateTime = snoozeUntilDateTime,
                isImmediateMissed = false,
                isSnooze = true
            )
        }

        if (savedDateTime > now) {
            return RebootAlarmDecision(
                targetDateTime = savedDateTime,
                isImmediateMissed = false
            )
        }

        val alarmTime = savedDateTime.time
        if (now.time < alarmTime) {
            return RebootAlarmDecision(
                targetDateTime = LocalDateTime(now.date, alarmTime),
                isImmediateMissed = false
            )
        }

        val todayAlarm = LocalDateTime(now.date, alarmTime)
        val minutesMissed = (now.toInstant(timeZone) - todayAlarm.toInstant(timeZone)).inWholeMinutes
        return if (minutesMissed in 0..REBOOT_MISSED_WINDOW_MINUTES) {
            val tenSecondsLater = (now.toInstant(timeZone) + 10.seconds).toLocalDateTime(timeZone)
            RebootAlarmDecision(
                targetDateTime = tenSecondsLater,
                isImmediateMissed = true
            )
        } else {
            RebootAlarmDecision(
                targetDateTime = LocalDateTime(now.date.plus(1, DateTimeUnit.DAY), alarmTime),
                isImmediateMissed = false,
                missedAlarmTime = alarmTime,
                notifyMissed = true
            )
        }
    }

    private fun sortMembersForDate(members: List<FamilyMember>, date: LocalDate): List<FamilyMember> {
        val dow = date.dayOfWeek.value
        return members.sortedWith(
            compareBy(
                { it.dayProfiles?.get(dow)?.sequenceOrder ?: it.sequenceOrder },
                { it.createdAt ?: 0L },
                { it.id }
            )
        )
    }

    private fun findNextActiveDate(
        members: List<FamilyMember>,
        myMemberId: String?,
        fromDate: LocalDate,
        startOffset: Int,
        maxOffset: Int,
        timeZone: TimeZone
    ): LocalDate {
        for (offset in startOffset..maxOffset) {
            val checkDate = fromDate.plus(offset, DateTimeUnit.DAY)
            val resolved = members.map { NextAlarmCalculator.resolveEffectiveMember(it, forDate = checkDate, timeZone = timeZone) }
            val hasActive = if (myMemberId != null) {
                resolved.find { it.id == myMemberId }?.let { !it.isPaused } ?: resolved.any { !it.isPaused }
            } else {
                resolved.any { !it.isPaused }
            }
            if (hasActive) return checkDate
        }
        return fromDate.plus(startOffset, DateTimeUnit.DAY)
    }

    private fun resolveUiTargetDate(
        members: List<FamilyMember>,
        selectedDate: LocalDate?,
        globalBufferMinutes: Long,
        today: LocalDate,
        tomorrow: LocalDate,
        nowTime: LocalTime,
        timeZone: TimeZone,
        scheduler: Scheduler
    ): LocalDate {
        if (selectedDate != null) {
            if (selectedDate == today) {
                val todayMembers = sortMembersForDate(
                    members.map { NextAlarmCalculator.resolveEffectiveMember(it, forDate = today, timeZone = timeZone) },
                    today
                )
                if (todayMembers.any { !it.isPaused }) {
                    val todaySchedule = scheduler.calculateIdealSchedule(todayMembers, globalBufferMinutes = globalBufferMinutes)
                    val latestAlarm = todaySchedule.memberSchedules.maxByOrNull { it.wakeUpTime }?.wakeUpTime
                    if (latestAlarm != null && nowTime < latestAlarm) {
                        return today
                    }
                }
                return today.plus(7, DateTimeUnit.DAY)
            }
            return selectedDate
        }

        val todayMembers = sortMembersForDate(
            members.map { NextAlarmCalculator.resolveEffectiveMember(it, forDate = today, timeZone = timeZone) },
            today
        )
        if (todayMembers.any { !it.isPaused }) {
            val todaySchedule = scheduler.calculateIdealSchedule(todayMembers, globalBufferMinutes = globalBufferMinutes)
            val latestAlarm = todaySchedule.memberSchedules.maxByOrNull { it.wakeUpTime }?.wakeUpTime
            if (latestAlarm != null && nowTime < latestAlarm) {
                return today
            }
        }

        val tomorrowMembers = members.map { NextAlarmCalculator.resolveEffectiveMember(it, forDate = tomorrow, timeZone = timeZone) }
        return if (tomorrowMembers.any { !it.isPaused }) tomorrow else today
    }

    private fun resolveDeviceTargetDate(
        members: List<FamilyMember>,
        myMemberId: String?,
        globalBufferMinutes: Long,
        vacationUntil: String?,
        isAwakeToday: Boolean,
        today: LocalDate,
        tomorrow: LocalDate,
        nowTime: LocalTime,
        timeZone: TimeZone,
        scheduler: Scheduler
    ): LocalDate {
        val isVacationActive = !vacationUntil.isNullOrBlank() && today.toString() <= vacationUntil
        if (isVacationActive) {
            val vacEndLocalDate = runCatching { LocalDate.parse(vacationUntil!!) }.getOrNull()
                ?: return tomorrow
            val startSearchDate = vacEndLocalDate.plus(1, DateTimeUnit.DAY)
            return findNextActiveDate(
                members = members,
                myMemberId = myMemberId,
                fromDate = startSearchDate,
                startOffset = 0,
                maxOffset = 6,
                timeZone = timeZone
            )
        }

        if (isAwakeToday) {
            return findNextActiveDate(members, myMemberId, today, startOffset = 1, maxOffset = 7, timeZone = timeZone)
        }

        val todayMembers = sortMembersForDate(
            members.map { NextAlarmCalculator.resolveEffectiveMember(it, forDate = today, timeZone = timeZone) },
            today
        )
        if (todayMembers.none { !it.isPaused }) {
            return findNextActiveDate(members, myMemberId, today, startOffset = 1, maxOffset = 7, timeZone = timeZone)
        }

        val todaySchedule = scheduler.calculateIdealSchedule(todayMembers, globalBufferMinutes = globalBufferMinutes)
        val myTodaySchedule = myMemberId?.let { id -> todaySchedule.memberSchedules.find { it.member.id == id } }
        val latestAlarm = todaySchedule.memberSchedules.maxByOrNull { it.wakeUpTime }?.wakeUpTime

        val stayToday = when {
            myTodaySchedule != null -> nowTime < myTodaySchedule.wakeUpTime
            myMemberId == null && latestAlarm != null -> nowTime < latestAlarm
            else -> false
        }
        return if (stayToday) today else findNextActiveDate(members, myMemberId, today, startOffset = 1, maxOffset = 7, timeZone = timeZone)
    }

    private fun calculateForDate(
        members: List<FamilyMember>,
        targetDate: LocalDate,
        globalBufferMinutes: Long,
        timeZone: TimeZone,
        scheduler: Scheduler
    ): FamilySchedule {
        val calculationMembers = sortMembersForDate(
            members.map { NextAlarmCalculator.resolveEffectiveMember(it, forDate = targetDate, timeZone = timeZone) },
            targetDate
        )
        return if (calculationMembers.none { !it.isPaused }) {
            FamilySchedule(emptyList(), null, true, ScheduleMessage.NoActiveSchedule).copy(targetDate = targetDate)
        } else {
            scheduler.calculateIdealSchedule(calculationMembers, globalBufferMinutes = globalBufferMinutes)
                .copy(targetDate = targetDate)
        }
    }
}
