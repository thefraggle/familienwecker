package de.familienwecker.famwake.model

import kotlinx.datetime.LocalTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class ImportedPlanMember(
    val name: String,
    val leaveHomeTime: LocalTime,
    val bathroomDurationMinutes: Int,
    val wantsBreakfast: Boolean,
    val earliestWakeUp: LocalTime,
    val latestWakeUp: LocalTime
)

data class ImportedPlan(
    val version: Int = 1,
    val globalBufferMinutes: Int,
    val breakfastDurationMinutes: Int,
    val members: List<ImportedPlanMember>
) {
    fun toFamilyMembers(idGenerator: (Int) -> String): List<FamilyMember> {
        val bfDur = breakfastDurationMinutes.toLong()
        return members.mapIndexed { index, m ->
            val profile = DayProfile(
                isActive = true,
                earliestWakeUp = m.earliestWakeUp,
                latestWakeUp = m.latestWakeUp,
                bathroomDurationMinutes = m.bathroomDurationMinutes.toLong(),
                wantsBreakfast = m.wantsBreakfast,
                leaveHomeTime = m.leaveHomeTime,
                breakfastDurationMinutes = bfDur,
                isSimpleMode = false
            )
            // Mo–Fr aktiv, Wochenende nicht in Map (= pausiert)
            val dayProfiles = (1..5).associateWith { profile }
            FamilyMember(
                id = idGenerator(index),
                name = m.name,
                earliestWakeUp = m.earliestWakeUp,
                latestWakeUp = m.latestWakeUp,
                bathroomDurationMinutes = m.bathroomDurationMinutes.toLong(),
                wantsBreakfast = m.wantsBreakfast,
                leaveHomeTime = m.leaveHomeTime,
                breakfastDurationMinutes = bfDur,
                sequenceOrder = index,
                dayProfiles = dayProfiles,
                isSimpleMode = false
            )
        }
    }
}

/**
 * Zustandsloser Codec für den 1-Klick-Plan-Import aus dem Web-Rechner (#97).
 * Format v1: JSON {"v":1,"buf":5,"bf":25,"m":[["Name","07:50",15,1]]} in Base64url.
 */
object PlanImportCodec {
    const val CLIPBOARD_PREFIX = "FWPLAN1:"
    private const val MAX_PAYLOAD_LENGTH = 1024
    private val ALLOWED_BUFFERS = setOf(0, 5, 10, 15)
    private val TIME_REGEX = Regex("^([01]\\d|2[0-3]):([0-5]\\d)$")
    private val BASE64URL_REGEX = Regex("^[A-Za-z0-9_-]+$")
    private val IMPORT_URL_REGEX = Regex("""^https?://(?:www\.)?familienwecker\.de/import/?\?(?:[^#]*&)?p=([A-Za-z0-9_-]+)(?:&|#|$)""", RegexOption.IGNORE_CASE)

    fun parseClipboardText(raw: String?): ImportedPlan? {
        val trimmed = raw?.trim() ?: return null
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith(CLIPBOARD_PREFIX, ignoreCase = true)) {
            return parsePayload(trimmed.substring(CLIPBOARD_PREFIX.length).trim())
        }
        val urlMatch = IMPORT_URL_REGEX.find(trimmed) ?: return null
        return parsePayload(urlMatch.groupValues[1])
    }

    fun parse(raw: String?): ImportedPlan? {
        val trimmed = raw?.trim() ?: return null
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith(CLIPBOARD_PREFIX, ignoreCase = true)) {
            return parsePayload(trimmed.substring(CLIPBOARD_PREFIX.length).trim())
        }
        val urlMatch = IMPORT_URL_REGEX.find(trimmed)
        if (urlMatch != null) {
            return parsePayload(urlMatch.groupValues[1])
        }
        return parsePayload(trimmed)
    }

    fun encode(plan: ImportedPlan): String {
        val membersJson = JsonArray(
            plan.members.map { m ->
                JsonArray(
                    listOf(
                        JsonPrimitive(m.name),
                        JsonPrimitive(formatTime(m.leaveHomeTime)),
                        JsonPrimitive(m.bathroomDurationMinutes),
                        JsonPrimitive(if (m.wantsBreakfast) 1 else 0)
                    )
                )
            }
        )
        val root = JsonObject(
            mapOf(
                "v" to JsonPrimitive(1),
                "buf" to JsonPrimitive(plan.globalBufferMinutes),
                "bf" to JsonPrimitive(plan.breakfastDurationMinutes),
                "m" to membersJson
            )
        )
        return encodeBase64Url(root.toString().encodeToByteArray())
    }

    private fun parsePayload(payload: String): ImportedPlan? {
        if (payload.isEmpty() || payload.length > MAX_PAYLOAD_LENGTH) return null
        if (!BASE64URL_REGEX.matches(payload)) return null
        val bytes = decodeBase64Url(payload) ?: return null
        val jsonText = runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.getOrNull() ?: return null
        val root = runCatching { Json.parseToJsonElement(jsonText).jsonObject }.getOrNull() ?: return null

        val v = root["v"]?.asStrictInt() ?: return null
        if (v != 1) return null

        val buf = root["buf"]?.asStrictInt() ?: return null
        if (buf !in ALLOWED_BUFFERS) return null

        val bf = root["bf"]?.asStrictInt() ?: return null
        if (bf !in 15..45) return null

        val rawMembers = runCatching { root["m"]?.jsonArray }.getOrNull() ?: return null
        if (rawMembers.isEmpty() || rawMembers.size > 6) return null

        val parsedMembers = ArrayList<ImportedPlanMember>(rawMembers.size)
        for (entry in rawMembers) {
            val arr = runCatching { entry.jsonArray }.getOrNull() ?: return null
            if (arr.size != 4) return null

            val namePrim = arr[0] as? JsonPrimitive ?: return null
            if (!namePrim.isString) return null
            val name = namePrim.content.trim()
            if (name.isEmpty() || name.length > 50) return null

            val timePrim = arr[1] as? JsonPrimitive ?: return null
            if (!timePrim.isString) return null
            val timeMatch = TIME_REGEX.matchEntire(timePrim.content.trim()) ?: return null
            val leaveH = timeMatch.groupValues[1].toInt()
            val leaveM = timeMatch.groupValues[2].toInt()
            val leaveTime = LocalTime(leaveH, leaveM)

            val bathMin = arr[2].asStrictInt() ?: return null
            if (bathMin !in 0..180) return null

            val wantsBf = arr[3].asStrictBoolOrIntFlag() ?: return null

            val leaveTotalMin = leaveH * 60 + leaveM
            val bDur = if (wantsBf) bf else 0
            val latestMin = ((leaveTotalMin - bathMin - bDur) % 1440 + 1440) % 1440
            val earliestMin = maxOf(0, latestMin - 90)

            parsedMembers.add(
                ImportedPlanMember(
                    name = name,
                    leaveHomeTime = leaveTime,
                    bathroomDurationMinutes = bathMin,
                    wantsBreakfast = wantsBf,
                    earliestWakeUp = LocalTime(earliestMin / 60, earliestMin % 60),
                    latestWakeUp = LocalTime(latestMin / 60, latestMin % 60)
                )
            )
        }

        return ImportedPlan(
            version = 1,
            globalBufferMinutes = buf,
            breakfastDurationMinutes = bf,
            members = parsedMembers
        )
    }

    private fun JsonElement.asStrictInt(): Int? {
        val prim = this as? JsonPrimitive ?: return null
        if (prim.isString) return null
        return prim.intOrNull
    }

    private fun JsonElement.asStrictBoolOrIntFlag(): Boolean? {
        val prim = this as? JsonPrimitive ?: return null
        if (prim.isString) return null
        prim.booleanOrNull?.let { return it }
        return when (prim.intOrNull) {
            1 -> true
            0 -> false
            else -> null
        }
    }

    private fun formatTime(t: LocalTime): String =
        "${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"

    private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    private fun encodeBase64Url(input: ByteArray): String {
        val out = StringBuilder((input.size * 4 + 2) / 3)
        var i = 0
        while (i < input.size) {
            val b0 = input[i].toInt() and 0xFF
            val hasB1 = i + 1 < input.size
            val hasB2 = i + 2 < input.size
            val b1 = if (hasB1) input[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) input[i + 2].toInt() and 0xFF else 0

            out.append(B64_ALPHABET[b0 ushr 2])
            out.append(B64_ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            if (hasB1) out.append(B64_ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
            if (hasB2) out.append(B64_ALPHABET[b2 and 0x3F])
            i += 3
        }
        return out.toString()
    }

    private fun decodeBase64Url(input: String): ByteArray? {
        if (input.length % 4 == 1) return null
        val out = ArrayList<Byte>((input.length * 3) / 4)
        var buffer = 0
        var bits = 0
        for (ch in input) {
            val valIdx = B64_ALPHABET.indexOf(ch)
            if (valIdx < 0) return null
            buffer = (buffer shl 6) or valIdx
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.add(((buffer ushr bits) and 0xFF).toByte())
            }
        }
        return out.toByteArray()
    }
}
