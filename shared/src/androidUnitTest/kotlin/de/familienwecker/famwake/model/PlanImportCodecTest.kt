package de.familienwecker.famwake.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class PlanImportCodecTest {

    private fun loadVectors(): File {
        val candidates = listOf(
            File("../test-vectors/plan_import_cases.json"),
            File("test-vectors/plan_import_cases.json"),
            File("../../test-vectors/plan_import_cases.json")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("test-vectors/plan_import_cases.json not found from ${File(".").absolutePath}")
    }

    @Test
    fun vectors_matchExpectedValidityAndDerivedTimes() {
        val cases = Json.parseToJsonElement(loadVectors().readText()).jsonArray
        for (rawCase in cases) {
            val c = rawCase.jsonObject
            val name = c["name"]!!.jsonPrimitive.content
            val input = c["input"]!!.jsonPrimitive.content
            val clipboardOnly = c["clipboardOnly"]!!.jsonPrimitive.boolean
            val valid = c["valid"]!!.jsonPrimitive.boolean

            val parsed = if (clipboardOnly) {
                PlanImportCodec.parseClipboardText(input)
            } else {
                PlanImportCodec.parse(input)
            }

            if (!valid) {
                assertNull("Expected null for invalid case $name", parsed)
            } else {
                assertNotNull("Expected non-null for valid case $name", parsed)
                val plan = parsed!!
                val expected = c["expected"]!!.jsonObject
                assertEquals(name, expected["globalBufferMinutes"]!!.jsonPrimitive.int, plan.globalBufferMinutes)
                assertEquals(name, expected["breakfastDurationMinutes"]!!.jsonPrimitive.int, plan.breakfastDurationMinutes)
                val expMembers = expected["members"]!!.jsonArray
                assertEquals(name, expMembers.size, plan.members.size)
                expMembers.forEachIndexed { idx, rawExp ->
                    val em = rawExp.jsonObject
                    val actual = plan.members[idx]
                    assertEquals("$name[$idx].name", em["name"]!!.jsonPrimitive.content, actual.name)
                    assertEquals("$name[$idx].leave", em["leaveHomeTime"]!!.jsonPrimitive.content, actual.leaveHomeTime.toString())
                    assertEquals("$name[$idx].bath", em["bathroomDurationMinutes"]!!.jsonPrimitive.int, actual.bathroomDurationMinutes)
                    assertEquals("$name[$idx].bf", em["wantsBreakfast"]!!.jsonPrimitive.boolean, actual.wantsBreakfast)
                    assertEquals("$name[$idx].latest", em["latestWakeUp"]!!.jsonPrimitive.content, actual.latestWakeUp.toString())
                    assertEquals("$name[$idx].earliest", em["earliestWakeUp"]!!.jsonPrimitive.content, actual.earliestWakeUp.toString())
                }

                // Roundtrip + toFamilyMembers Check
                val encoded = PlanImportCodec.encode(plan)
                val reparsed = PlanImportCodec.parse(encoded)
                assertEquals(plan, reparsed)
                val domainMembers = plan.toFamilyMembers { "id-$it" }
                assertEquals(plan.members.size, domainMembers.size)
                domainMembers.forEachIndexed { idx, dm ->
                    assertEquals(idx, dm.sequenceOrder)
                    assertEquals(plan.breakfastDurationMinutes.toLong(), dm.breakfastDurationMinutes)
                    assertEquals(setOf(1, 2, 3, 4, 5), dm.dayProfiles?.keys)
                }
            }
        }
    }
}
