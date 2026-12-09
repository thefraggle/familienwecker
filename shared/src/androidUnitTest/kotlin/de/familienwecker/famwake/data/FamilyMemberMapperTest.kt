package de.familienwecker.famwake.data

import de.familienwecker.famwake.model.DayProfile
import de.familienwecker.famwake.model.FamilyMember
import kotlinx.datetime.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FamilyMemberMapperTest {

    @Test
    fun parseBreakfastDuration_nullReturnsNull() {
        assertNull(parseBreakfastDuration(null))
    }

    @Test
    fun parseBreakfastDuration_longValuePreserved() {
        assertEquals(15L, parseBreakfastDuration(15L))
        assertEquals(45L, parseBreakfastDuration(45L))
    }

    @Test
    fun parseBreakfastDuration_numberConvertedToLong() {
        // Firestore can deserialize numbers as Int, Double, or other Numbers
        assertEquals(20L, parseBreakfastDuration(20))
        assertEquals(30L, parseBreakfastDuration(30.0))
        assertEquals(25L, parseBreakfastDuration(25.0f))
        assertEquals(10L, parseBreakfastDuration(10.toShort()))
        assertEquals(5L, parseBreakfastDuration(5.toByte()))
    }

    @Test
    fun parseBreakfastDuration_validNumericStringConvertedToLong() {
        assertEquals(30L, parseBreakfastDuration("30"))
        assertEquals(25L, parseBreakfastDuration(" 25 "))
        assertEquals(40L, parseBreakfastDuration("40.0"))
    }

    @Test
    fun parseBreakfastDuration_invalidTypesReturnNull() {
        assertNull(parseBreakfastDuration("not a number"))
        assertNull(parseBreakfastDuration(""))
        assertNull(parseBreakfastDuration(true))
        assertNull(parseBreakfastDuration(listOf(30)))
        assertNull(parseBreakfastDuration(mapOf("duration" to 30)))
    }

    @Test
    fun toFirestoreMap_includesBreakfastDurationMinutes() {
        val memberWithBreakfast = FamilyMember(
            id = "m-1",
            name = "Test",
            earliestWakeUp = LocalTime(6, 0),
            latestWakeUp = LocalTime(7, 0),
            bathroomDurationMinutes = 15L,
            wantsBreakfast = true,
            breakfastDurationMinutes = 25L
        )
        val mapWith = memberWithBreakfast.toFirestoreMap()
        assertEquals(25L, mapWith["breakfastDurationMinutes"])

        val memberWithoutBreakfast = FamilyMember(
            id = "m-2",
            name = "Test 2",
            earliestWakeUp = LocalTime(6, 0),
            latestWakeUp = LocalTime(7, 0),
            bathroomDurationMinutes = 15L,
            wantsBreakfast = false,
            breakfastDurationMinutes = null
        )
        val mapWithout = memberWithoutBreakfast.toFirestoreMap()
        assertNull(mapWithout["breakfastDurationMinutes"])
    }

    @Test
    fun toFirestoreMap_dayProfilesIncludeBreakfastDurationMinutesAndShiftName() {
        val profile = DayProfile(breakfastDurationMinutes = 35L, shiftName = "Frühschicht")
        val member = FamilyMember(
            id = "m-3",
            name = "Test 3",
            earliestWakeUp = LocalTime(6, 0),
            latestWakeUp = LocalTime(7, 0),
            bathroomDurationMinutes = 15L,
            wantsBreakfast = true,
            dayProfiles = mapOf(1 to profile)
        )
        val map = member.toFirestoreMap()
        @Suppress("UNCHECKED_CAST")
        val dayProfilesMap = map["dayProfiles"] as? Map<String, Map<String, Any?>>
        assertEquals(35L, dayProfilesMap?.get("1")?.get("breakfastDurationMinutes"))
        assertEquals("Frühschicht", dayProfilesMap?.get("1")?.get("shiftName"))
    }

    @Test
    fun toFirestoreMap_formatsLocalTimeWithSecondsAsHHmm() {
        val profile = DayProfile(
            earliestWakeUp = LocalTime(6, 5, 31, 778612000),
            latestWakeUp = LocalTime(7, 30, 45, 123000000),
            leaveHomeTime = LocalTime(8, 0, 12, 999000000)
        )
        val member = FamilyMember(
            id = "m-4",
            name = "Test 4",
            earliestWakeUp = LocalTime(6, 5, 31, 778612000),
            latestWakeUp = LocalTime(7, 30, 45, 123000000),
            leaveHomeTime = LocalTime(8, 0, 12, 999000000),
            bathroomDurationMinutes = 15L,
            wantsBreakfast = true,
            dayProfiles = mapOf(1 to profile)
        )
        val map = member.toFirestoreMap()
        assertEquals("06:05", map["earliestWakeUp"])
        assertEquals("07:30", map["latestWakeUp"])
        assertEquals("08:00", map["leaveHomeTime"])

        @Suppress("UNCHECKED_CAST")
        val dayProfilesMap = map["dayProfiles"] as? Map<String, Map<String, Any?>>
        assertEquals("06:05", dayProfilesMap?.get("1")?.get("earliestWakeUp"))
        assertEquals("07:30", dayProfilesMap?.get("1")?.get("latestWakeUp"))
        assertEquals("08:00", dayProfilesMap?.get("1")?.get("leaveHomeTime"))
    }

    @Test
    fun toCoordinativeUpdateMap_excludesProtectedAndServerFields() {
        val member = FamilyMember(
            id = "m-5",
            name = "Mama",
            earliestWakeUp = LocalTime(6, 30),
            latestWakeUp = LocalTime(7, 30),
            bathroomDurationMinutes = 20L,
            wantsBreakfast = true,
            claimedByUserId = "uid-other",
            deviceAlarmEnabled = false
        )
        val map = member.toCoordinativeUpdateMap()
        val forbidden = listOf(
            "name", "claimedByUserId", "claimedByUserName", "claimedByDeviceId",
            "deviceAlarmEnabled", "createdAt", "soundUri", "systemResetAt"
        )
        forbidden.forEach { key ->
            org.junit.Assert.assertFalse("Coordinative map must not contain $key", map.containsKey(key))
        }
        assertEquals("06:30", map["earliestWakeUp"])
        assertEquals("07:30", map["latestWakeUp"])
    }

    @Test
    fun toOwnerOrUnclaimedUpdateMap_preservesServerFieldsWhileKeepingIdentity() {
        val member = FamilyMember(
            id = "m-6",
            name = "Papa",
            earliestWakeUp = LocalTime(6, 0),
            latestWakeUp = LocalTime(7, 0),
            bathroomDurationMinutes = 15L,
            wantsBreakfast = false,
            claimedByUserId = "uid-me",
            deviceAlarmEnabled = true
        )
        val map = member.toOwnerOrUnclaimedUpdateMap()
        listOf("createdAt", "soundUri", "systemResetAt").forEach { key ->
            org.junit.Assert.assertFalse("Update map must not overwrite $key", map.containsKey(key))
        }
        assertEquals("Papa", map["name"])
        assertEquals("uid-me", map["claimedByUserId"])
        assertEquals(true, map["deviceAlarmEnabled"])
    }
}
