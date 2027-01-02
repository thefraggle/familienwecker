package de.familienwecker.famwake.data

import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.android
import de.familienwecker.famwake.model.DayProfile
import de.familienwecker.famwake.model.FamilyMember
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.toInstant
import com.google.firebase.Timestamp // Added import for native Firebase Timestamp

/**
 * Deserialisiert breakfastDurationMinutes sicher aus Firestore / Map (Long, Number oder null).
 * Verhindert SerializationException durch Vermeidung von get<Any?>() in GitLive.
 */
fun parseBreakfastDuration(raw: Any?): Long? = when (raw) {
    is Long -> raw
    is Number -> raw.toLong()
    is String -> raw.trim().toLongOrNull() ?: raw.trim().toDoubleOrNull()?.toLong()
    else -> null
}

/**
 * Mapper: Firestore DocumentSnapshot → FamilyMember (GitLive API)
 * Nutzt android.get() für alle Felder die Serialization-Probleme verursachen könnten.
 */
@Suppress("UNCHECKED_CAST")
fun DocumentSnapshot.toFamilyMember(): FamilyMember = android.toFamilyMember()

@Suppress("UNCHECKED_CAST")
fun com.google.firebase.firestore.DocumentSnapshot.toFamilyMember(): FamilyMember {
    val rawProfiles = get("dayProfiles") as? Map<*, *>
    val dayProfiles = rawProfiles?.mapNotNull { (key, value) ->
        val dayNum = key.toString().toIntOrNull() ?: return@mapNotNull null
        val map = value as? Map<*, *> ?: return@mapNotNull null
        val leaveStr2 = map["leaveHomeTime"] as? String
        val earliestRaw = map["earliestWakeUp"] as? String
        val latestRaw = map["latestWakeUp"] as? String
        val bathroomRaw = map["bathroomDurationMinutes"]
        val bufferRaw = map["bufferMinutes"]
        dayNum to DayProfile(
            isActive = map["isActive"] as? Boolean ?: true,
            earliestWakeUp = earliestRaw?.let {
                try { LocalTime.parse(it) } catch (e: Exception) { LocalTime(6, 0) }
            } ?: LocalTime(6, 0),
            latestWakeUp = latestRaw?.let {
                try { LocalTime.parse(it) } catch (e: Exception) { LocalTime(7, 30) }
            } ?: LocalTime(7, 30),
            bathroomDurationMinutes = when (bathroomRaw) {
                is Long -> bathroomRaw
                is Number -> bathroomRaw.toLong()
                else -> 20L
            },
            wantsBreakfast = map["wantsBreakfast"] as? Boolean ?: true,
            leaveHomeTime = leaveStr2?.let {
                try { LocalTime.parse(it) } catch (e: Exception) { null }
            },
            // Nullable: null = globaler Puffer, sonst individueller Override
            bufferMinutes = when (bufferRaw) {
                is Long -> bufferRaw
                is Number -> bufferRaw.toLong()
                else -> null
            },
            breakfastDurationMinutes = parseBreakfastDuration(map["breakfastDurationMinutes"]),
            isSimpleMode = map["isSimpleMode"] as? Boolean ?: false,
            sequenceOrder = when (val seqRaw = map["sequenceOrder"]) {
                is Long -> seqRaw.toInt()
                is Number -> seqRaw.toInt()
                else -> null
            },
            shiftName = map["shiftName"] as? String
        )
    }?.toMap()?.takeIf { it.isNotEmpty() }

    // get() auf nativem DocumentSnapshot umgeht Serialization-Probleme mit Any? und Timestamp
    val createdAtRaw = get("createdAt")
    val createdAt: Long? = when (createdAtRaw) {
        is Timestamp -> createdAtRaw.seconds * 1000L
        is Number -> createdAtRaw.toLong()
        else -> null
    }

    val lastUpdatedRaw = get("lastUpdatedAt")
    val lastUpdatedAt: Long? = when (lastUpdatedRaw) {
        is Timestamp -> lastUpdatedRaw.seconds * 1000L
        is Number -> lastUpdatedRaw.toLong()
        else -> null
    }

    // Snooze-State: als Firestore Timestamp gespeichert
    val snoozeUntilRaw = get("snoozeUntil")
    val snoozeUntil: kotlinx.datetime.LocalDateTime? = when (snoozeUntilRaw) {
        is Timestamp -> {
            val millis = snoozeUntilRaw.seconds * 1000L + snoozeUntilRaw.nanoseconds / 1_000_000L
            kotlinx.datetime.Instant.fromEpochMilliseconds(millis)
                .toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault())
        }
        else -> null
    }
    val snoozeCount: Int = when (val raw = get("snoozeCount")) {
        is Long -> raw.toInt()
        is Number -> raw.toInt()
        else -> 0
    }

    return FamilyMember(
        id = id,
        name = getString("name") ?: "Unknown",
        latestWakeUp = getString("latestWakeUp")?.let {
            try { LocalTime.parse(it) } catch (e: Exception) { LocalTime(7, 30) }
        } ?: LocalTime(7, 30),
        earliestWakeUp = getString("earliestWakeUp")?.let {
            try { LocalTime.parse(it) } catch (e: Exception) { LocalTime(6, 0) }
        } ?: LocalTime(6, 0),
        bathroomDurationMinutes = getLong("bathroomDurationMinutes") ?: 20L,
        wantsBreakfast = getBoolean("wantsBreakfast") ?: true,
        leaveHomeTime = getString("leaveHomeTime")?.let {
            try { LocalTime.parse(it) } catch (e: Exception) { null }
        },
        breakfastDurationMinutes = parseBreakfastDuration(get("breakfastDurationMinutes")),
        isPaused = getBoolean("isPaused") ?: false,
        isAwakeToday = getBoolean("isAwakeToday") ?: false,
        lastResetDate = getString("lastResetDate") ?: "",
        claimedByUserId = getString("claimedByUserId"),
        claimedByUserName = getString("claimedByUserName"),
        claimedByDeviceId = getString("claimedByDeviceId"),
        sequenceOrder = getLong("sequenceOrder")?.toInt() ?: 0,
        createdAt = createdAt,
        lastUpdatedAt = lastUpdatedAt,
        deviceAlarmEnabled = getBoolean("deviceAlarmEnabled"),
        dayProfiles = dayProfiles,
        isSimpleMode = getBoolean("isSimpleMode") ?: false,
        snoozeUntil = snoozeUntil,
        snoozeCount = snoozeCount
    )
}

/**
 * Formatiert ein LocalTime-Objekt strikt als "HH:mm", damit Sekunden/Nanosekunden
 * nicht nach Firestore gelangen.
 */
private fun LocalTime.toFirestoreTimeString(): String =
    "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"

/**
 * Mapper: DayProfile → Firestore Map
 */
fun DayProfile.toFirestoreMap(): Map<String, Any?> = buildMap {
    put("isActive", isActive)
    put("earliestWakeUp", earliestWakeUp.toFirestoreTimeString())
    put("latestWakeUp", latestWakeUp.toFirestoreTimeString())
    put("bathroomDurationMinutes", bathroomDurationMinutes)
    put("wantsBreakfast", wantsBreakfast)
    leaveHomeTime?.let { put("leaveHomeTime", it.toFirestoreTimeString()) }
    bufferMinutes?.let { put("bufferMinutes", it) }
    breakfastDurationMinutes?.let { put("breakfastDurationMinutes", it) }
    put("isSimpleMode", isSimpleMode)
    sequenceOrder?.let { put("sequenceOrder", it) }
    shiftName?.let { put("shiftName", it) }
}

/**
 * Mapper: FamilyMember → Firestore Map (GitLive API, Legacy für Tests)
 */
fun FamilyMember.toFirestoreMap(): Map<String, Any?> {
    val dayProfilesData = dayProfiles?.mapKeys { it.key.toString() }
        ?.mapValues { (_, profile) -> profile.toFirestoreMap() }

    return hashMapOf(
        "name" to name,
        "earliestWakeUp" to earliestWakeUp.toFirestoreTimeString(),
        "latestWakeUp" to latestWakeUp.toFirestoreTimeString(),
        "bathroomDurationMinutes" to bathroomDurationMinutes,
        "wantsBreakfast" to wantsBreakfast,
        "leaveHomeTime" to leaveHomeTime?.toFirestoreTimeString(),
        "breakfastDurationMinutes" to breakfastDurationMinutes,
        "isPaused" to isPaused,
        "isAwakeToday" to isAwakeToday,
        "lastResetDate" to lastResetDate,
        "claimedByUserId" to claimedByUserId,
        "claimedByUserName" to claimedByUserName,
        "claimedByDeviceId" to claimedByDeviceId,
        "sequenceOrder" to sequenceOrder,
        "createdAt" to (createdAt ?: dev.gitlive.firebase.firestore.FieldValue.serverTimestamp),
        "lastUpdatedAt" to dev.gitlive.firebase.firestore.FieldValue.serverTimestamp,
        "deviceAlarmEnabled" to deviceAlarmEnabled,
        "dayProfiles" to dayProfilesData,
        "isSimpleMode" to isSimpleMode,
        "snoozeUntil" to snoozeUntil?.let {
            val instant = it.toInstant(kotlinx.datetime.TimeZone.currentSystemDefault())
            Timestamp(instant.epochSeconds, instant.nanosecondsOfSecond)
        },
        "snoozeCount" to snoozeCount
    )
}

private fun FamilyMember.buildNativeCommonFields(): MutableMap<String, Any?> {
    val dayProfilesData = dayProfiles?.mapKeys { it.key.toString() }
        ?.mapValues { (_, profile) -> profile.toFirestoreMap() }
    val snoozeTs = snoozeUntil?.let {
        val instant = it.toInstant(kotlinx.datetime.TimeZone.currentSystemDefault())
        Timestamp(instant.epochSeconds, instant.nanosecondsOfSecond)
    }
    return hashMapOf(
        "earliestWakeUp" to earliestWakeUp.toFirestoreTimeString(),
        "latestWakeUp" to latestWakeUp.toFirestoreTimeString(),
        "bathroomDurationMinutes" to bathroomDurationMinutes,
        "wantsBreakfast" to wantsBreakfast,
        "leaveHomeTime" to leaveHomeTime?.toFirestoreTimeString(),
        "breakfastDurationMinutes" to breakfastDurationMinutes,
        "isPaused" to isPaused,
        "isAwakeToday" to isAwakeToday,
        "lastResetDate" to lastResetDate,
        "sequenceOrder" to sequenceOrder,
        "lastUpdatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp(),
        "dayProfiles" to dayProfilesData,
        "isSimpleMode" to isSimpleMode,
        "snoozeUntil" to snoozeTs,
        "snoozeCount" to snoozeCount
    )
}

/**
 * Koordinatives Teil-Update für fremd-geclaimte Profile:
 * Enthält weder Identitäts-/Claim-Felder, noch deviceAlarmEnabled, soundUri oder systemResetAt.
 */
fun FamilyMember.toCoordinativeUpdateMap(): Map<String, Any?> = buildNativeCommonFields()

/**
 * Teil-Update für eigene oder ungeclaimte Profile:
 * Erhält serverseitige Felder (createdAt, soundUri, systemResetAt).
 */
fun FamilyMember.toOwnerOrUnclaimedUpdateMap(): Map<String, Any?> = buildNativeCommonFields().apply {
    put("name", name)
    put("claimedByUserId", claimedByUserId)
    put("claimedByUserName", claimedByUserName)
    put("claimedByDeviceId", claimedByDeviceId)
    put("deviceAlarmEnabled", deviceAlarmEnabled)
}

/**
 * Vollständige Create-Map (natives Firebase SDK, Timestamp-sicher).
 */
fun FamilyMember.toCreateFirestoreMap(): Map<String, Any?> = toOwnerOrUnclaimedUpdateMap().toMutableMap().apply {
    put("createdAt", createdAt ?: com.google.firebase.firestore.FieldValue.serverTimestamp())
}
