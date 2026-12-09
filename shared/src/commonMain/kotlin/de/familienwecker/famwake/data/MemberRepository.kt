package de.familienwecker.famwake.data

import de.familienwecker.famwake.db.MemberDao
import de.familienwecker.famwake.model.FamilyMember
import de.familienwecker.famwake.model.DayProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

private val json = Json { ignoreUnknownKeys = true }

class MemberRepository(private val memberDao: MemberDao) {
    
    val members: Flow<List<FamilyMember>> = memberDao.getAllMembers().map { entities ->
        entities.map { it.toDomain() }
    }.distinctUntilChanged()

    suspend fun cacheMembers(members: List<FamilyMember>) {
        if (members.isEmpty()) {
            memberDao.clearAll()
            return
        }
        val entities = members.map { it.toEntity() }
        memberDao.upsertMembers(entities)                           // 1. zuerst einfügen/updaten
        memberDao.deleteNotInIds(entities.map { it.id })           // 2. dann stale löschen → kein 0-State
    }

    suspend fun upsertMember(member: FamilyMember) {
        memberDao.upsertMembers(listOf(member.toEntity()))
    }

    suspend fun deleteMember(id: String) {
        memberDao.deleteMember(id)
    }

    suspend fun clearCache() {
        memberDao.clearAll()
    }

    companion object {
        @kotlin.concurrent.Volatile
        var debugLogging: Boolean = false
    }
}

// Mapper-Extensions
private fun de.familienwecker.famwake.db.FamilyMemberEntity.toDomain(): FamilyMember = FamilyMember(
    id = id,
    name = name,
    earliestWakeUp = try {
        kotlinx.datetime.LocalTime.parse(earliestWakeUp)
    } catch (e: Exception) {
        if (MemberRepository.debugLogging) println("MemberRepository: invalid earliestWakeUp '$earliestWakeUp' for $id: ${e.message}")
        kotlinx.datetime.LocalTime(6, 0)
    },
    latestWakeUp = try {
        kotlinx.datetime.LocalTime.parse(latestWakeUp)
    } catch (e: Exception) {
        if (MemberRepository.debugLogging) println("MemberRepository: invalid latestWakeUp '$latestWakeUp' for $id: ${e.message}")
        kotlinx.datetime.LocalTime(7, 30)
    },
    bathroomDurationMinutes = bathroomDurationMinutes,
    wantsBreakfast = wantsBreakfast,
    leaveHomeTime = leaveHomeTime?.let {
        try {
            kotlinx.datetime.LocalTime.parse(it)
        } catch (e: Exception) {
            if (MemberRepository.debugLogging) println("MemberRepository: invalid leaveHomeTime '$it' for $id: ${e.message}")
            null
        }
    },
    breakfastDurationMinutes = breakfastDurationMinutes,
    isPaused = isPaused,
    isAwakeToday = isAwakeToday,
    lastResetDate = lastResetDate,
    claimedByUserId = claimedByUserId,
    claimedByUserName = claimedByUserName,
    claimedByDeviceId = claimedByDeviceId,
    sequenceOrder = sequenceOrder,
    createdAt = createdAt,
    lastUpdatedAt = lastUpdatedAt,
    deviceAlarmEnabled = deviceAlarmEnabled,
    dayProfiles = dayProfilesJson?.let {
        try {
            json.decodeFromString(it)
        } catch (e: Exception) {
            if (MemberRepository.debugLogging) println("MemberRepository: invalid dayProfilesJson for $id: ${e.message}")
            null
        }
    },
    isSimpleMode = isSimpleMode,
    snoozeUntil = snoozeUntil?.let {
        try {
            kotlinx.datetime.LocalDateTime.parse(it)
        } catch (e: Exception) {
            if (MemberRepository.debugLogging) println("MemberRepository: invalid snoozeUntil '$it' for $id: ${e.message}")
            null
        }
    },
    snoozeCount = snoozeCount
)

private fun FamilyMember.toEntity(): de.familienwecker.famwake.db.FamilyMemberEntity = de.familienwecker.famwake.db.FamilyMemberEntity(
    id = id,
    name = name,
    earliestWakeUp = earliestWakeUp.toString(),
    latestWakeUp = latestWakeUp.toString(),
    bathroomDurationMinutes = bathroomDurationMinutes,
    wantsBreakfast = wantsBreakfast,
    leaveHomeTime = leaveHomeTime?.toString(),
    breakfastDurationMinutes = breakfastDurationMinutes,
    isPaused = isPaused,
    isAwakeToday = isAwakeToday,
    lastResetDate = lastResetDate,
    claimedByUserId = claimedByUserId,
    claimedByUserName = claimedByUserName,
    claimedByDeviceId = claimedByDeviceId,
    sequenceOrder = sequenceOrder,
    createdAt = createdAt,
    lastUpdatedAt = lastUpdatedAt,
    deviceAlarmEnabled = deviceAlarmEnabled,
    dayProfilesJson = dayProfiles?.let { json.encodeToString(it) },
    isSimpleMode = isSimpleMode,
    snoozeUntil = snoozeUntil?.toString(),
    snoozeCount = snoozeCount
)
