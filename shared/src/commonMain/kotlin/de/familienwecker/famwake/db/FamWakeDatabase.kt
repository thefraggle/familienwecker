package de.familienwecker.famwake.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "members")
data class FamilyMemberEntity(
    @PrimaryKey val id: String,
    val name: String,
    val earliestWakeUp: String, // LocalTime as String
    val latestWakeUp: String,   // LocalTime as String
    val bathroomDurationMinutes: Long,
    val wantsBreakfast: Boolean,
    val leaveHomeTime: String?, // LocalTime as String
    val isPaused: Boolean,
    val isAwakeToday: Boolean,
    val lastResetDate: String,
    val claimedByUserId: String?,
    val claimedByUserName: String?,
    val claimedByDeviceId: String?,
    val sequenceOrder: Int,
    val createdAt: Long?,
    val lastUpdatedAt: Long?,
    val deviceAlarmEnabled: Boolean?,
    val dayProfilesJson: String?, // JSON serialized Map<Int, DayProfile>
    val snoozeUntil: String? = null, // LocalDateTime as ISO String
    val snoozeCount: Int = 0,
    val breakfastDurationMinutes: Long? = null,
    val isSimpleMode: Boolean = false
)

@Dao
interface MemberDao {
    @Query("SELECT * FROM members ORDER BY sequenceOrder ASC, createdAt ASC")
    fun getAllMembers(): Flow<List<FamilyMemberEntity>>

    @Upsert
    suspend fun upsertMembers(members: List<FamilyMemberEntity>)

    @Query("DELETE FROM members WHERE id = :id")
    suspend fun deleteMember(id: String)

    @Query("DELETE FROM members WHERE id NOT IN (:ids)")
    suspend fun deleteNotInIds(ids: List<String>)

    @Query("DELETE FROM members")
    suspend fun clearAll()
}

// Migration strategy: Ab v4 sind lokale Familien (isLocalOnlyFamily) in Room dauerhaft geschützt.
// Destruktives Dropping ist auf Legacy-Versionen (1..3) beschränkt.
// Bei künftigen Schema-Änderungen (v5+) immer eine explizite AutoMigration oder Migration anlegen.
@Database(entities = [FamilyMemberEntity::class], version = 4, exportSchema = true)
@ConstructedBy(FamWakeDatabaseConstructor::class)
abstract class FamWakeDatabase : RoomDatabase() {
    abstract fun memberDao(): MemberDao
}
