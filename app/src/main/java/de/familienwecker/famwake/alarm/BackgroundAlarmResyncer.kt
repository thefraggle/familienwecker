package de.familienwecker.famwake.alarm

import android.content.Context
import android.os.UserManager
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import de.familienwecker.famwake.BuildConfig
import de.familienwecker.famwake.FamWakeApplication
import de.familienwecker.famwake.algorithm.AlarmDecision
import de.familienwecker.famwake.algorithm.AlarmPlanner
import de.familienwecker.famwake.algorithm.Scheduler
import de.familienwecker.famwake.data.toFamilyMember
import de.familienwecker.famwake.model.FamilyMember
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.Clock
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * Synchronisiert Familienplan- und Urlaubsänderungen im Hintergrund über Silent-FCM-Pushes
 * und aktualisiert lokale Caches sowie AlarmManager-Einträge ohne App-Öffnen (#85).
 */
object BackgroundAlarmResyncer {
    private const val TAG = "BackgroundResyncer"
    private val resyncMutex = Mutex()
    private val scheduler = Scheduler()

    @Volatile
    private var lastResyncCompletedAtMs: Long = 0L

    internal fun computeDecision(
        members: List<FamilyMember>,
        myMemberId: String?,
        isAlarmEnabled: Boolean,
        globalBufferMinutes: Long,
        vacationUntil: String?,
        isAwakeToday: Boolean,
        snoozeUntil: LocalDateTime?,
        now: LocalDateTime,
        timeZone: TimeZone
    ): AlarmDecision? {
        if (!isAlarmEnabled || myMemberId.isNullOrBlank()) return null
        val rawMembers = members.filter { it.deviceAlarmEnabled != false }
        if (rawMembers.isEmpty()) return null

        val plan = AlarmPlanner.planSchedules(
            members = rawMembers,
            myMemberId = myMemberId,
            selectedDate = null,
            globalBufferMinutes = globalBufferMinutes,
            vacationUntil = vacationUntil,
            isAwakeToday = isAwakeToday,
            now = now,
            timeZone = timeZone,
            scheduler = scheduler
        )
        return AlarmPlanner.decideAlarmAction(
            schedule = plan.deviceSchedule,
            myMemberId = myMemberId,
            isAwakeToday = isAwakeToday,
            vacationUntil = vacationUntil,
            snoozeUntil = snoozeUntil,
            now = now,
            timeZone = timeZone
        )
    }

    suspend fun resync(context: Context) {
        val userManager = context.getSystemService(UserManager::class.java)
        if (userManager?.isUserUnlocked == false) return

        val app = context.applicationContext as? FamWakeApplication ?: return
        app.ensureUnlockedInitialized()

        val appSettings = app.appSettings
        val familyId = appSettings.familyId.value
        if (familyId.isNullOrBlank() || appSettings.isLocalOnlyFamily.value) return
        if (FirebaseAuth.getInstance().currentUser == null) return

        // Coalescing: kurz aufeinanderfolgende Edits im 15s-Lock-Fenster bündeln
        delay(2500L)

        resyncMutex.withLock {
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastResyncCompletedAtMs < 2000L) return

            withTimeout(7000L) {
                val db = FirebaseFirestore.getInstance()
                val familyRef = db.collection("families").document(familyId)
                val familySnap = runCatching { familyRef.get(Source.SERVER).await() }
                    .getOrElse { familyRef.get(Source.DEFAULT).await() }
                if (!familySnap.exists()) return@withTimeout

                val membersRef = familyRef.collection("members")
                val membersSnap = runCatching { membersRef.get(Source.SERVER).await() }
                    .getOrElse { membersRef.get(Source.DEFAULT).await() }

                val vacationUntil = familySnap.getString("vacationUntil")
                val globalBuffer = familySnap.getLong("globalBufferMinutes") ?: 0L
                appSettings.setVacationUntil(vacationUntil)
                appSettings.setGlobalBufferMinutes(globalBuffer)
                AlarmBackupPrefs.saveGlobalBufferMinutes(context, globalBuffer)

                if (appSettings.isEveningReminderEnabled.value) {
                    EveningReminderScheduler.schedule(context)
                }

                val fetchedMembers = membersSnap.documents.mapNotNull { nativeDoc ->
                    runCatching { nativeDoc.toFamilyMember() }.getOrNull()
                }
                app.memberRepository.cacheMembers(fetchedMembers)

                val myMemberId = appSettings.myMemberId.value
                val alarmScheduler = AlarmScheduler(context)
                val timeZone = TimeZone.currentSystemDefault()
                val nowDt = Clock.System.now().toLocalDateTime(timeZone)
                val decision = computeDecision(
                    members = fetchedMembers,
                    myMemberId = myMemberId,
                    isAlarmEnabled = appSettings.isAlarmEnabled.value,
                    globalBufferMinutes = globalBuffer,
                    vacationUntil = vacationUntil,
                    isAwakeToday = appSettings.isAwakeTodayEffective(),
                    snoozeUntil = appSettings.snoozeUntil.value,
                    now = nowDt,
                    timeZone = timeZone
                )

                when (decision) {
                    null -> {
                        if (!myMemberId.isNullOrBlank()) {
                            alarmScheduler.cancelWakeUp(myMemberId, isSnooze = false)
                            alarmScheduler.cancelWakeUp(myMemberId, isSnooze = true)
                        }
                    }
                    is AlarmDecision.CancelAll -> {
                        if (!myMemberId.isNullOrBlank()) {
                            alarmScheduler.cancelWakeUp(myMemberId, isSnooze = false)
                            if (decision.reason == de.familienwecker.famwake.algorithm.AlarmCancelReason.AWAKE_TODAY ||
                                decision.reason == de.familienwecker.famwake.algorithm.AlarmCancelReason.VACATION
                            ) {
                                alarmScheduler.cancelWakeUp(myMemberId, isSnooze = true)
                            }
                        }
                    }
                    is AlarmDecision.ScheduleSnooze -> {
                        alarmScheduler.scheduleWakeUp(
                            wakeUpTime = decision.wakeUpTime,
                            memberId = decision.memberId,
                            memberName = decision.memberName,
                            soundUri = appSettings.alarmSoundUri.value,
                            isSnooze = true
                        )
                    }
                    AlarmDecision.KeepGracePeriod -> Unit
                    is AlarmDecision.ScheduleRegular -> {
                        alarmScheduler.scheduleWakeUp(
                            wakeUpTime = decision.wakeUpTime,
                            memberId = decision.memberId,
                            memberName = decision.memberName,
                            soundUri = appSettings.alarmSoundUri.value,
                            isSnooze = false
                        )
                    }
                }
                lastResyncCompletedAtMs = System.currentTimeMillis()
                if (BuildConfig.DEBUG) Log.d(TAG, "Background alarm resync completed for $familyId")
            }
        }
    }
}
