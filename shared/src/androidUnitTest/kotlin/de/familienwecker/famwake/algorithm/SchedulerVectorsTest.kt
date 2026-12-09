package de.familienwecker.famwake.algorithm

import de.familienwecker.famwake.model.FamilyMember
import de.familienwecker.famwake.model.ScheduleMessage
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class SchedulerVectorsTest {

    private val scheduler = Scheduler()

    private fun resolveVectorsFile(): File {
        val candidates = listOf(
            File("../test-vectors/scheduler_cases.json"),
            File("test-vectors/scheduler_cases.json"),
            File("../../test-vectors/scheduler_cases.json")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("test-vectors/scheduler_cases.json not found from ${File(".").absolutePath}")
    }

    private fun parseTime(value: String): LocalTime {
        val parts = value.split(":")
        return LocalTime(parts[0].toInt(), parts[1].toInt())
    }

    private fun formatTime(t: LocalTime): String {
        val h = t.hour.toString().padStart(2, '0')
        val m = t.minute.toString().padStart(2, '0')
        return "$h:$m"
    }

    private fun messageTypeName(msg: ScheduleMessage): String = when (msg) {
        is ScheduleMessage.OptimalPlan -> "OptimalPlan"
        is ScheduleMessage.NoActiveMembers -> "NoActiveMembers"
        is ScheduleMessage.NoActiveSchedule -> "NoActiveSchedule"
        is ScheduleMessage.MemberConflict -> "MemberConflict"
        is ScheduleMessage.NoValidScheduleFound -> "NoValidScheduleFound"
        is ScheduleMessage.BufferReduced -> "BufferReduced"
        is ScheduleMessage.TimeAdjusted -> "TimeAdjusted"
        is ScheduleMessage.BreakfastReduced -> "BreakfastReduced"
        is ScheduleMessage.BreakfastAndTimeAdjusted -> "BreakfastAndTimeAdjusted"
        is ScheduleMessage.MemberLimitExceeded -> "MemberLimitExceeded"
    }

    @Test
    fun runCrossPlatformSchedulerVectors() {
        val root = Json.parseToJsonElement(resolveVectorsFile().readText(Charsets.UTF_8)).jsonObject
        val cases = root.getValue("cases").jsonArray

        for (caseEl in cases) {
            val c = caseEl.jsonObject
            val name = c.getValue("name").jsonPrimitive.content
            val breakfastDur = c.getValue("breakfastDurationMinutes").jsonPrimitive.long
            val bufferMin = c.getValue("globalBufferMinutes").jsonPrimitive.long
            val membersJson = c.getValue("members").jsonArray

            val members = membersJson.map { mEl ->
                val m = mEl.jsonObject
                FamilyMember(
                    id = m.getValue("id").jsonPrimitive.content,
                    name = m.getValue("name").jsonPrimitive.content,
                    earliestWakeUp = parseTime(m.getValue("earliestWakeUp").jsonPrimitive.content),
                    latestWakeUp = parseTime(m.getValue("latestWakeUp").jsonPrimitive.content),
                    bathroomDurationMinutes = m.getValue("bathroomDurationMinutes").jsonPrimitive.long,
                    wantsBreakfast = m.getValue("wantsBreakfast").jsonPrimitive.boolean,
                    leaveHomeTime = m["leaveHomeTime"]?.let { el ->
                        el.jsonPrimitive.takeIf { it.isString }?.content?.let(::parseTime)
                    },
                    isPaused = m["isPaused"]?.jsonPrimitive?.booleanOrNull ?: false,
                    isSimpleMode = m["isSimpleMode"]?.jsonPrimitive?.booleanOrNull ?: false,
                    snoozeUntil = if (m["hasSnooze"]?.jsonPrimitive?.booleanOrNull == true) {
                        LocalDateTime(2026, 9, 10, 7, 5)
                    } else null
                )
            }

            val result = scheduler.calculateIdealSchedule(
                members = members,
                breakfastDurationMinutes = breakfastDur,
                globalBufferMinutes = bufferMin
            )

            val expected = c.getValue("expected").jsonObject
            assertEquals(expected.getValue("isValid").jsonPrimitive.boolean, result.isValid, "[$name] isValid")
            assertEquals(expected.getValue("scheduleMessage").jsonPrimitive.content, messageTypeName(result.scheduleMessage), "[$name] scheduleMessage")

            val expectedBreakfast = expected["breakfastTime"]?.jsonPrimitive?.takeIf { it.isString }?.content
            assertEquals(expectedBreakfast, result.breakfastTime?.let(::formatTime), "[$name] breakfastTime")

            val expectedSchedules = expected.getValue("memberSchedules").jsonArray
            assertEquals(expectedSchedules.size, result.memberSchedules.size, "[$name] memberSchedules.size")

            for (expEl in expectedSchedules) {
                val exp = expEl.jsonObject
                val memberId = exp.getValue("memberId").jsonPrimitive.content
                val actual = result.memberSchedules.find { it.member.id == memberId }
                assertNotNull(actual, "[$name] missing member $memberId")
                assertEquals(exp.getValue("wakeUpTime").jsonPrimitive.content, formatTime(actual.wakeUpTime), "[$name] wakeUpTime for $memberId")
                assertEquals(exp.getValue("bathroomStartTime").jsonPrimitive.content, formatTime(actual.bathroomStartTime), "[$name] bathStart for $memberId")
                assertEquals(exp.getValue("bathroomEndTime").jsonPrimitive.content, formatTime(actual.bathroomEndTime), "[$name] bathEnd for $memberId")
                assertEquals(exp.getValue("bufferAfter").jsonPrimitive.longOrNull ?: 0L, actual.bufferAfter, "[$name] bufferAfter for $memberId")
            }
        }
    }
}
