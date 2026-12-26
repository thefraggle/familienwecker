package de.familienwecker.famwake.model

import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemberScheduleSummaryTest {

    private fun shortDay(day: Int): String = when (day) {
        1 -> "Mo"
        2 -> "Di"
        3 -> "Mi"
        4 -> "Do"
        5 -> "Fr"
        6 -> "Sa"
        7 -> "So"
        else -> ""
    }

    @Test
    fun defaultNewMemberDayProfiles_activatesWeekdaysOnly() {
        val profiles = defaultNewMemberDayProfiles()
        assertEquals(7, profiles.size)
        for (day in 1..5) {
            val profile = profiles.getValue(day)
            assertTrue(profile.isActive, "Day $day should be active")
            assertEquals(LocalTime(6, 0), profile.earliestWakeUp)
            assertEquals(LocalTime(7, 30), profile.latestWakeUp)
            assertEquals(20L, profile.bathroomDurationMinutes)
            assertTrue(profile.wantsBreakfast)
        }
        for (day in 6..7) {
            assertFalse(profiles.getValue(day).isActive, "Weekend day $day should be inactive")
        }
    }

    @Test
    fun defaultLegacyMemberDayProfiles_activatesAllSevenDays() {
        val profiles = defaultLegacyMemberDayProfiles(
            earliestWakeUp = LocalTime(5, 30),
            latestWakeUp = LocalTime(6, 45),
            bathroomDurationMinutes = 15L,
            wantsBreakfast = false,
            leaveHomeTime = LocalTime(7, 30),
            breakfastDurationMinutes = 25L,
            isSimpleMode = false
        )
        assertEquals(7, profiles.size)
        for (day in 1..7) {
            val profile = profiles.getValue(day)
            assertTrue(profile.isActive)
            assertEquals(LocalTime(5, 30), profile.earliestWakeUp)
            assertEquals(LocalTime(6, 45), profile.latestWakeUp)
            assertEquals(15L, profile.bathroomDurationMinutes)
            assertFalse(profile.wantsBreakfast)
            assertEquals(LocalTime(7, 30), profile.leaveHomeTime)
            assertEquals(25L, profile.breakfastDurationMinutes)
        }
    }

    @Test
    fun togglePresetDays_activatesWhenIncompleteAndDeactivatesWhenAllActive_preservingTimes() {
        val customMonday = DayProfile(
            isActive = true,
            earliestWakeUp = LocalTime(5, 15),
            latestWakeUp = LocalTime(6, 0),
            bathroomDurationMinutes = 15L
        )
        val initial = defaultNewMemberDayProfiles().toMutableMap().apply {
            put(1, customMonday)
            put(3, getValue(3).copy(isActive = false))
        }

        // Not all 1..5 active -> activates 1..5 while keeping Monday's custom times
        val activated = togglePresetDays(initial, setOf(1, 2, 3, 4, 5))
        for (day in 1..5) {
            assertTrue(activated.getValue(day).isActive)
        }
        assertEquals(LocalTime(5, 15), activated.getValue(1).earliestWakeUp)
        assertFalse(activated.getValue(6).isActive)

        // All 1..5 now active -> deactivates 1..5 while preserving Monday's custom times
        val deactivated = togglePresetDays(activated, setOf(1, 2, 3, 4, 5))
        for (day in 1..5) {
            assertFalse(deactivated.getValue(day).isActive)
        }
        assertEquals(LocalTime(5, 15), deactivated.getValue(1).earliestWakeUp)
    }

    @Test
    fun formatActiveDaysSummary_formatsRangesAndLists() {
        assertEquals("Mo–So", formatActiveDaysSummary(null, ::shortDay))

        val weekdays = defaultNewMemberDayProfiles()
        assertEquals("Mo–Fr", formatActiveDaysSummary(weekdays, ::shortDay))

        val weekend = (1..7).associateWith { day -> DayProfile(isActive = day in 6..7) }
        assertEquals("Sa–So", formatActiveDaysSummary(weekend, ::shortDay))

        val monToThu = (1..7).associateWith { day -> DayProfile(isActive = day in 1..4) }
        assertEquals("Mo–Do", formatActiveDaysSummary(monToThu, ::shortDay))

        val nonContiguous = (1..7).associateWith { day -> DayProfile(isActive = day in setOf(1, 3, 5)) }
        assertEquals("Mo, Mi, Fr", formatActiveDaysSummary(nonContiguous, ::shortDay))

        val noneActive = (1..7).associateWith { DayProfile(isActive = false) }
        assertNull(formatActiveDaysSummary(noneActive, ::shortDay))
    }

    @Test
    fun resolveReferenceWakeProfile_handlesNullPreferredAndInactive() {
        val legacyMember = FamilyMember(
            id = "m1",
            name = "Mama",
            earliestWakeUp = LocalTime(6, 15),
            latestWakeUp = LocalTime(7, 0),
            bathroomDurationMinutes = 20L,
            wantsBreakfast = true,
            dayProfiles = null
        )
        val legacyResolved = resolveReferenceWakeProfile(legacyMember, preferredDay = 3)
        assertEquals(LocalTime(6, 15), legacyResolved?.earliestWakeUp)
        assertEquals(LocalTime(7, 0), legacyResolved?.latestWakeUp)

        val weekdayMember = legacyMember.copy(
            dayProfiles = defaultNewMemberDayProfiles().toMutableMap().apply {
                put(1, DayProfile(isActive = true, earliestWakeUp = LocalTime(5, 45), latestWakeUp = LocalTime(6, 30)))
            }
        )
        // Preferred day 1 is active -> uses day 1
        assertEquals(LocalTime(5, 45), resolveReferenceWakeProfile(weekdayMember, preferredDay = 1)?.earliestWakeUp)
        // Preferred day 7 is inactive -> falls back to first active day (day 1)
        assertEquals(LocalTime(5, 45), resolveReferenceWakeProfile(weekdayMember, preferredDay = 7)?.earliestWakeUp)

        val allOffMember = legacyMember.copy(
            dayProfiles = (1..7).associateWith { DayProfile(isActive = false) }
        )
        assertNull(resolveReferenceWakeProfile(allOffMember, preferredDay = 1))
    }

    @Test
    fun selectActiveTooltipKey_returnsAtMostOneUnseenKey() {
        val candidates = listOf(
            "weekdays" to true,
            "wake_window" to false,
            "bathroom" to false
        )
        assertEquals("wake_window", selectActiveTooltipKey(tooltipsEnabled = true, candidates = candidates))
        assertNull(selectActiveTooltipKey(tooltipsEnabled = false, candidates = candidates))
        assertNull(
            selectActiveTooltipKey(
                tooltipsEnabled = true,
                candidates = listOf("weekdays" to true, "wake_window" to true)
            )
        )
    }
}
