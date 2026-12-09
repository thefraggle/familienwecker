package de.familienwecker.famwake.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import de.familienwecker.famwake.MainActivity
import de.familienwecker.famwake.alarm.AlarmPlatformScheduler
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

class AlarmScheduler(private val context: Context) : AlarmPlatformScheduler {
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    /**
     * Plant einen exakten Systemwecker. Verwendet [AlarmManager.setAlarmClock] um
     * aggressive Doze-Modes von Herstellern zu umgehen.
     * Speichert die Alarm-Daten zusätzlich in [AlarmBackupPrefs] (plain SharedPreferences),
     * damit der [BootReceiver] sie nach einem Reboot lesen kann – noch bevor der erste
     * Unlock erfolgt ist (EncryptedSharedPreferences wären da nicht verfügbar).
     *
     * @param onPermissionDenied Callback wenn SCHEDULE_EXACT_ALARM fehlt (Android 12+).
     * @return true wenn der Alarm erfolgreich im System registriert wurde, false wenn Berechtigung fehlt.
     */
    fun scheduleWakeUp(
        wakeUpTime: LocalDateTime,
        memberId: String,
        memberName: String,
        soundUri: String? = null,
        isSnooze: Boolean = false,
        snoozeCount: Int = 1,
        persistBackup: Boolean = true,
        onPermissionDenied: (() -> Unit)? = null
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (!alarmManager.canScheduleExactAlarms()) {
                onPermissionDenied?.invoke()
                return false
            }
        }

        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra("MEMBER_ID", memberId)
            putExtra("MEMBER_NAME", memberName)
            soundUri?.let { putExtra("SOUND_URI", it) }
        }

        // Bitmask verhindert Int.MIN_VALUE-Kollision bei hashCode()
        // Snooze-Alarme erhalten einen eigenen Slot (Suffix)
        val idForHash = if (isSnooze) memberId + "_snooze" else memberId
        val requestCode = idForHash.hashCode().and(0x7fffffff)

        // FLAG_UPDATE_CURRENT is used to prevent lost alarms.
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // AlarmClockInfo benötigt als Show-Intent eine getActivity-Intent (nicht getBroadcast).
        // Fehler hier führen auf manchen Android-Versionen dazu, dass der Receiver nie aufgerufen wird.
        val showIntent = PendingIntent.getActivity(
            context,
            requestCode + 1,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val timeInMillis = wakeUpTime.toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds()
        val alarmClockInfo = AlarmManager.AlarmClockInfo(timeInMillis, showIntent)
        try {
            alarmManager.setAlarmClock(alarmClockInfo, pendingIntent)
        } catch (e: SecurityException) {
            if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                android.util.Log.w("AlarmScheduler", "SecurityException bei setAlarmClock: ${e.message}")
            }
            onPermissionDenied?.invoke()
            return false
        } catch (e: IllegalStateException) {
            if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                android.util.Log.w("AlarmScheduler", "IllegalStateException bei setAlarmClock: ${e.message}")
            }
            return false
        }

        // Backup in plain SharedPreferences – lesbar auch vor erstem Unlock nach Reboot
        if (persistBackup) {
            if (!isSnooze) {
                AlarmBackupPrefs.save(context, memberId, memberName, soundUri, timeInMillis)
            } else {
                AlarmBackupPrefs.saveSnooze(context, timeInMillis, snoozeCount, memberId)
            }
        }
        return true
    }

    override fun scheduleWakeUp(
        wakeUpTime: LocalDateTime,
        memberId: String,
        memberName: String,
        soundUri: String?,
        isSnooze: Boolean,
        onPermissionDenied: (() -> Unit)?
    ): Boolean {
        return scheduleWakeUp(
            wakeUpTime = wakeUpTime,
            memberId = memberId,
            memberName = memberName,
            soundUri = soundUri,
            isSnooze = isSnooze,
            snoozeCount = 1,
            persistBackup = true,
            onPermissionDenied = onPermissionDenied
        )
    }

    fun cancelWakeUp(memberId: String, isSnooze: Boolean = false, clearBackup: Boolean = true) {
        val intent = Intent(context, AlarmReceiver::class.java)
        // Gleiche Bitmask wie in scheduleWakeUp – damit stimmen schedule und cancel überein
        val idForHash = if (isSnooze) memberId + "_snooze" else memberId
        val requestCode = idForHash.hashCode().and(0x7fffffff)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            alarmManager.cancel(pendingIntent)
        } catch (e: Exception) {
            if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                android.util.Log.w("AlarmScheduler", "cancelWakeUp fehlgeschlagen: ${e.message}")
            }
        }

        // Backup-Eintrag gezielt löschen (Snooze vs. Hauptwecker trennen)
        if (clearBackup) {
            if (!isSnooze) {
                AlarmBackupPrefs.clear(context, memberId)
            } else {
                AlarmBackupPrefs.clearSnooze(context, memberId)
            }
        }
    }

    override fun cancelWakeUp(memberId: String, isSnooze: Boolean) {
        cancelWakeUp(memberId, isSnooze, clearBackup = true)
    }
}
