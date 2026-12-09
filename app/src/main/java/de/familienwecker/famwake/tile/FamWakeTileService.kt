package de.familienwecker.famwake.tile

import android.graphics.drawable.Icon
import android.os.Build
import android.os.UserManager
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import de.familienwecker.famwake.FamWakeApplication
import de.familienwecker.famwake.R
import de.familienwecker.famwake.alarm.AlarmBackupPrefs
import de.familienwecker.famwake.alarm.AlarmScheduler
import de.familienwecker.famwake.model.toKmpLocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.toLocalDateTime
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Quick Settings Tile Service für Android.
 * Ermöglicht das Umschalten des Weckers (AN / AUS) direkt aus dem Systemmenü.
 */
@RequiresApi(Build.VERSION_CODES.N)
class FamWakeTileService : TileService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    private fun isDeviceUnlocked(): Boolean =
        getSystemService(UserManager::class.java)?.isUserUnlocked ?: true

    override fun onClick() {
        super.onClick()
        if (!isDeviceUnlocked()) {
            updateTileState()
            return
        }
        val app = application as? FamWakeApplication ?: return
        val currentEnabled = app.appSettings.isAlarmEnabled.value
        val newEnabled = !currentEnabled

        app.appSettings.setAlarmEnabled(newEnabled)

        val scheduler = AlarmScheduler(this)
        val memberId = app.appSettings.myMemberId.value

        if (!newEnabled) {
            AlarmBackupPrefs.setEnabled(this, false)
            if (memberId != null) {
                // Wecker abbrechen, aber Backup-Zeit erhalten (clearBackup = false),
                // damit beim erneuten Aktivieren über die Kachel der Wecker wiederhergestellt werden kann.
                scheduler.cancelWakeUp(memberId, isSnooze = false, clearBackup = false)
                scheduler.cancelWakeUp(memberId, isSnooze = true, clearBackup = true)
            }
        } else {
            AlarmBackupPrefs.setEnabled(this, true)
            // Room + AlarmPlanner nutzen, damit auch nach vorherigem App-Off (Backup == 0L)
            // oder zwischenzeitlichen Planänderungen der exakte nächste Wecker geplant wird.
            if (memberId != null) {
                val appContext = applicationContext
                serviceScope.launch(Dispatchers.IO) {
                    try {
                        val members = app.memberRepository.members.first()
                        var scheduledOk = false
                        if (members.isNotEmpty()) {
                            val tz = kotlinx.datetime.TimeZone.currentSystemDefault()
                            val nowKmp = kotlinx.datetime.Clock.System.now().toLocalDateTime(tz)
                            val globalBuffer = AlarmBackupPrefs.getGlobalBufferMinutes(appContext)
                            val isAwake = app.appSettings.isAwakeTodayEffective()
                            val plan = de.familienwecker.famwake.algorithm.AlarmPlanner.planSchedules(
                                members = members,
                                myMemberId = memberId,
                                selectedDate = null,
                                globalBufferMinutes = globalBuffer,
                                vacationUntil = app.appSettings.vacationUntil.value,
                                isAwakeToday = isAwake,
                                now = nowKmp,
                                timeZone = tz
                            )
                            val decision = de.familienwecker.famwake.algorithm.AlarmPlanner.decideAlarmAction(
                                schedule = plan.deviceSchedule,
                                myMemberId = memberId,
                                isAwakeToday = isAwake,
                                vacationUntil = app.appSettings.vacationUntil.value,
                                snoozeUntil = null,
                                now = nowKmp,
                                timeZone = tz
                            )
                            when (decision) {
                                is de.familienwecker.famwake.algorithm.AlarmDecision.ScheduleRegular -> {
                                    scheduledOk = scheduler.scheduleWakeUp(
                                        wakeUpTime = decision.wakeUpTime,
                                        memberId = decision.memberId,
                                        memberName = decision.memberName,
                                        soundUri = app.appSettings.alarmSoundUri.value
                                    )
                                }
                                is de.familienwecker.famwake.algorithm.AlarmDecision.KeepGracePeriod,
                                is de.familienwecker.famwake.algorithm.AlarmDecision.CancelAll -> {
                                    scheduledOk = true
                                }
                                is de.familienwecker.famwake.algorithm.AlarmDecision.ScheduleSnooze -> {
                                    scheduledOk = scheduler.scheduleWakeUp(
                                        wakeUpTime = decision.wakeUpTime,
                                        memberId = decision.memberId,
                                        memberName = decision.memberName,
                                        soundUri = app.appSettings.alarmSoundUri.value,
                                        isSnooze = true
                                    )
                                }
                            }
                        } else {
                            // Fallback auf Backup, falls Room noch leer
                            val savedMillis = AlarmBackupPrefs.getWakeUpMillis(appContext)
                            val memberName = AlarmBackupPrefs.getMemberName(appContext) ?: ""
                            val soundUri = AlarmBackupPrefs.getSoundUri(appContext)
                            if (savedMillis > 0L) {
                                val zone = ZoneId.systemDefault()
                                val savedDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(savedMillis), zone)
                                val alarmTime = savedDateTime.toLocalTime()
                                val now = LocalDateTime.now(zone)
                                val targetKmpDateTime = de.familienwecker.famwake.algorithm.NextAlarmCalculator.calculateNextAlarmFromSavedTime(
                                    alarmTime = kotlinx.datetime.LocalTime(alarmTime.hour, alarmTime.minute, alarmTime.second),
                                    now = now.toKmpLocalDateTime()
                                )
                                scheduledOk = scheduler.scheduleWakeUp(
                                    wakeUpTime = targetKmpDateTime,
                                    memberId = memberId,
                                    memberName = memberName,
                                    soundUri = soundUri
                                )
                            } else {
                                scheduledOk = true
                            }
                        }
                        if (!scheduledOk) {
                            app.appSettings.setAlarmEnabled(false)
                            AlarmBackupPrefs.setEnabled(appContext, false)
                            kotlinx.coroutines.withContext(Dispatchers.Main) { updateTileState() }
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* Best-effort tile schedule */ }
                }
            }
        }

        // Firestore Update im Hintergrund (sofern online, familyId vorhanden und nicht local-only)
        val familyId = app.appSettings.familyId.value
        val currentUid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
        if (familyId != null && memberId != null && !app.appSettings.isLocalOnlyFamily.value) {
            serviceScope.launch(Dispatchers.IO) {
                try {
                    if (currentUid != null) {
                        app.firebaseRepository.setUserActionMeta(currentUid, familyId)
                    }
                    app.firebaseRepository.updateDeviceAlarmEnabled(familyId, memberId, newEnabled)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Best-effort sync */ }
            }
        }

        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val unlocked = isDeviceUnlocked()
        val app = if (unlocked) application as? FamWakeApplication else null
        val isEnabled = if (unlocked) {
            app?.appSettings?.isAlarmEnabled?.value ?: true
        } else {
            AlarmBackupPrefs.isEnabled(this)
        }

        tile.state = if (isEnabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.app_name_short)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_alarm_tile)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (isEnabled) getString(R.string.quick_tile_alarm_on) else getString(R.string.quick_tile_alarm_off)
        }
        tile.updateTile()
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
