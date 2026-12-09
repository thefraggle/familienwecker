package de.familienwecker.famwake.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.familienwecker.famwake.model.toKmpLocalDateTime
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Reagiert auf Systemzeit- und Zeitzonenänderungen (inkl. Sommer-/Winterzeit-Umstellung / DST).
 * Stellt sicher, dass der Wecker immer zur korrekten lokalen Wanduhr-Zeit des Geräts klingelt.
 */
class TimeChangeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val isExactAlarmPermissionChange = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            action == android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        } else false

        if (action != Intent.ACTION_TIME_CHANGED &&
            action != Intent.ACTION_TIMEZONE_CHANGED &&
            action != Intent.ACTION_DATE_CHANGED &&
            !isExactAlarmPermissionChange) return

        val unlocked = context.getSystemService(android.os.UserManager::class.java)?.isUserUnlocked ?: true
        if (unlocked) {
            val app = context.applicationContext as? de.familienwecker.famwake.FamWakeApplication
            if (app?.appSettings?.isEveningReminderEnabled?.value != false) {
                EveningReminderScheduler.schedule(context)
            }
        }

        if (!AlarmBackupPrefs.isEnabled(context)) return

        val backups = AlarmBackupPrefs.getAllBackups(context)
        if (backups.isEmpty()) return

        val zone = ZoneId.systemDefault()
        val now = LocalDateTime.now(zone)
        val scheduler = AlarmScheduler(context)

        for (backup in backups) {
            try {
                // Aktiver Snooze hat Vorrang, sofern noch in der Zukunft
                if (backup.snoozeUntilMillis > System.currentTimeMillis()) {
                    val snoozeDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(backup.snoozeUntilMillis), zone)
                    scheduler.scheduleWakeUp(
                        wakeUpTime = snoozeDateTime.toKmpLocalDateTime(),
                        memberId = backup.memberId,
                        memberName = backup.memberName,
                        soundUri = backup.soundUri,
                        isSnooze = true,
                        snoozeCount = backup.snoozeCount
                    )
                    continue
                }

                // Wanduhr-Zeit bevorzugt nutzen, damit bei Zeitzonenwechseln (z. B. Flugreise)
                // immer 07:00 Ortszeit statt der umgerechneten Heimat-UTC-Zeit verwendet wird.
                val wallDateTime: LocalDateTime? = if (!backup.localTimeStr.isNullOrBlank() && !backup.targetDateStr.isNullOrBlank()) {
                    runCatching {
                        val lt = LocalTime.parse(backup.localTimeStr)
                        val ld = java.time.LocalDate.parse(backup.targetDateStr)
                        LocalDateTime.of(ld, lt)
                    }.getOrNull()
                } else null

                val savedDateTime = wallDateTime ?: run {
                    val savedMillis = backup.wakeUpMillis
                    if (savedMillis == 0L) continue
                    LocalDateTime.ofInstant(Instant.ofEpochMilli(savedMillis), zone)
                }

                val alarmTime: LocalTime = savedDateTime.toLocalTime()
                val targetDateTime = if (savedDateTime.isAfter(now)) {
                    savedDateTime
                } else {
                    val targetKmp = de.familienwecker.famwake.algorithm.NextAlarmCalculator.calculateNextAlarmFromSavedTime(
                        alarmTime = kotlinx.datetime.LocalTime(alarmTime.hour, alarmTime.minute, alarmTime.second),
                        now = now.toKmpLocalDateTime()
                    )
                    LocalDateTime.of(
                        targetKmp.date.year, targetKmp.date.monthNumber, targetKmp.date.dayOfMonth,
                        targetKmp.time.hour, targetKmp.time.minute, targetKmp.time.second
                    )
                }

                scheduler.scheduleWakeUp(
                    wakeUpTime = targetDateTime.toKmpLocalDateTime(),
                    memberId = backup.memberId,
                    memberName = backup.memberName,
                    soundUri = backup.soundUri
                )
            } catch (e: Exception) {
                if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                    android.util.Log.w("TimeChangeReceiver", "Alarm-Wiederherstellung für ${backup.memberId} fehlgeschlagen: ${e.message}")
                }
            }
        }
    }
}
