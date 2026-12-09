package de.familienwecker.famwake.ui.screens

import android.net.Uri
import android.media.AudioAttributes
import android.util.Log
import de.familienwecker.famwake.FamWakeApplication
import de.familienwecker.famwake.data.AppSettings

import de.familienwecker.famwake.model.SnoozeConfig
import de.familienwecker.famwake.model.toKmpLocalDateTime
import de.familienwecker.famwake.MainActivity
import android.app.NotificationManager
import android.content.Context
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmOff
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.compose.*
import de.familienwecker.famwake.ui.theme.FamilienweckerTheme
import de.familienwecker.famwake.ui.theme.*
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import de.familienwecker.famwake.R
import androidx.core.net.toUri
import com.aptabase.Aptabase
import kotlinx.datetime.todayIn
import kotlinx.datetime.plus
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.toLocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class RingingActivity : AppCompatActivity() {

    private var mediaPlayer: MediaPlayer? = null
    private var fadeInJob: kotlinx.coroutines.Job? = null
    private var currentMemberId: String = ""
    private var currentMemberName: String = ""
    private var alarmTriggeredTime: java.time.LocalTime = java.time.LocalTime.now()
    private lateinit var alarmScheduler: de.familienwecker.famwake.alarm.AlarmScheduler

    private val isDeviceUnlocked: Boolean
        get() = getSystemService(android.os.UserManager::class.java)?.isUserUnlocked ?: true

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val memberId = intent.getStringExtra("MEMBER_ID") ?: ""
        val memberName = intent.getStringExtra("MEMBER_NAME") ?: getString(R.string.default_someone)
        currentMemberId = memberId
        currentMemberName = memberName
        alarmTriggeredTime = java.time.LocalTime.now()
        alarmScheduler = de.familienwecker.famwake.alarm.AlarmScheduler(this)

        // WICHTIG: Wenn die Activity startet, canceln wir die Notification.
        // Das stoppt den dortigen Fallback-Sound und verhindert Dopplungen.
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        // Notification canceln – gleiche ID-Berechnung wie in AlarmReceiver.notify()
        notificationManager.cancel(memberId.hashCode().and(0x7fffffff))

        showOnLockScreenAndTurnScreenOn()
        playRingtone()
        // Tracking: Wecker wurde tatsächlich ausgelöst (getrennt von Snooze tracken)
        if (isDeviceUnlocked && FamWakeApplication.isAptabaseConfigured) {
            Aptabase.instance.trackEvent("alarm_triggered")
        }

        // Auto-Timeout: Nach 10 Minuten ohne Interaktion automatisch beenden
        lifecycleScope.launch {
            kotlinx.coroutines.delay(10 * 60 * 1000L)
            executeStop(isMissedTimeout = true)
        }

        val unlockedAtCreate = isDeviceUnlocked
        val appSettings = if (unlockedAtCreate) (application as FamWakeApplication).appSettings else null
        val currentSnoozeCount = appSettings?.snoozeCount?.value
            ?: de.familienwecker.famwake.alarm.AlarmBackupPrefs.getSnoozeCount(this, memberId)

        setContent {
            FamilienweckerTheme {
                // System-Back blockieren, damit der Wecker nicht ohne executeStop()/Folgealarm stumm beendet wird
                BackHandler(enabled = true) { }
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {

                    RingingScreen(
                        memberName = memberName,
                        snoozeCount = currentSnoozeCount,
                        onStopClicked = {
                            executeStop(isMissedTimeout = false)
                        },
                        onSnoozeClicked = {
                            val unlockedNow = isDeviceUnlocked
                            val currentSettings = if (unlockedNow) (application as FamWakeApplication).appSettings else null
                            val count = currentSettings?.snoozeCount?.value
                                ?: de.familienwecker.famwake.alarm.AlarmBackupPrefs.getSnoozeCount(this@RingingActivity, memberId)
                            if (count >= SnoozeConfig.MAX_SNOOZE_COUNT) {
                                Toast.makeText(
                                    this@RingingActivity,
                                    getString(R.string.snooze_max_reached),
                                    Toast.LENGTH_LONG
                                ).show()
                                return@RingingScreen
                            }

                            val newCount = count + 1
                            val snoozeMinutes = SnoozeConfig.SNOOZE_DURATION_MINUTES
                            val snoozeTime = java.time.LocalDateTime.now().plusMinutes(snoozeMinutes.toLong())

                            currentSettings?.setSnoozeUntil(snoozeTime.toKmpLocalDateTime())
                            currentSettings?.setSnoozeCount(newCount)

                            // Snooze-Backup für Reboot-Recovery (Device-Protected Storage)
                            val snoozeMillis = snoozeTime.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                            de.familienwecker.famwake.alarm.AlarmBackupPrefs.saveSnooze(this@RingingActivity, snoozeMillis, newCount, memberId)

                            val soundUri = currentSettings?.alarmSoundUri?.value
                                ?: intent.getStringExtra("SOUND_URI")
                                ?: de.familienwecker.famwake.alarm.AlarmBackupPrefs.getSoundUri(this@RingingActivity)

                            alarmScheduler.scheduleWakeUp(
                                wakeUpTime = snoozeTime.toKmpLocalDateTime(),
                                memberId = memberId,
                                memberName = memberName,
                                soundUri = soundUri,
                                isSnooze = true,
                                snoozeCount = newCount
                            )

                            // Firestore-Sync (detached Scope mit Timeout, da finishAndRemoveTask() lifecycleScope abbricht)
                            val familyId = currentSettings?.familyId?.value
                            if (unlockedNow && familyId != null && !currentSettings.isLocalOnlyFamily.value) {
                                kotlinx.coroutines.CoroutineScope(
                                    kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob()
                                ).launch {
                                    try {
                                        kotlinx.coroutines.withTimeoutOrNull(4000L) {
                                            val repo = FamWakeApplication.instance.firebaseRepository
                                            com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid?.let { uid ->
                                                repo.setUserActionMeta(uid, familyId)
                                            }
                                            repo.updateMemberSnoozeState(
                                                familyId, memberId,
                                                snoozeTime.toKmpLocalDateTime(), newCount
                                            )
                                        }
                                    } catch (e: CancellationException) { throw e }
                                    catch (e: Exception) {
                                        if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                                            Log.w("RingingActivity", "Snooze Firestore sync failed: ${e.message}")
                                        }
                                    }
                                }
                            }

                            if (unlockedNow && FamWakeApplication.isAptabaseConfigured) {
                                Aptabase.instance.trackEvent("alarm_snoozed", mapOf("snooze_count" to newCount))
                            }
                            stopRingtoneAndLock()
                        }
                    )
                }
            }
        }
    }

    private fun showOnLockScreenAndTurnScreenOn() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private val alarmAudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private fun buildMediaPlayer(uri: Uri): MediaPlayer? {
        return try {
            MediaPlayer().apply {
                setAudioAttributes(alarmAudioAttributes)
                setDataSource(this@RingingActivity, uri)
                prepare()
                isLooping = true
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun playRingtone() {
        val unlocked = isDeviceUnlocked
        val appSettings = if (unlocked) (application as FamWakeApplication).appSettings else null
        val savedUriString = appSettings?.alarmSoundUri?.value
            ?: intent.getStringExtra("SOUND_URI")
            ?: de.familienwecker.famwake.alarm.AlarmBackupPrefs.getSoundUri(this)
        val isGentleWake = appSettings?.isGentleWakeEnabled?.value ?: false

        // Versuche zunächst den gespeicherten Ton, dann System-Alarm, dann System-Ringtone
        val uriChain = listOfNotNull(
            savedUriString?.let { it.toUri() },
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        )

        for (uri in uriChain) {
            val player = buildMediaPlayer(uri)
            if (player != null) {
                mediaPlayer = player
                if (isGentleWake) {
                    player.setVolume(0.05f, 0.05f)
                    player.start()
                    startVolumeFadeIn(player)
                } else {
                    player.setVolume(1.0f, 1.0f)
                    player.start()
                }
                return
            }
        }
        // Wenn alle Versuche scheitern, klingelt die App lautlos (besser als Crash)
    }

    /**
     * Erhöht die Lautstärke des Alarmtons über 30 Sekunden schrittweise von 5 % auf 100 %.
     */
    private fun startVolumeFadeIn(player: MediaPlayer) {
        fadeInJob?.cancel()
        fadeInJob = lifecycleScope.launch {
            val durationMs = 30_000L
            val stepIntervalMs = 500L
            val totalSteps = (durationMs / stepIntervalMs).toInt()
            val startVolume = 0.05f
            val endVolume = 1.0f

            for (step in 1..totalSteps) {
                kotlinx.coroutines.delay(stepIntervalMs)
                if (!player.isPlaying) break
                val fraction = step.toFloat() / totalSteps
                val currentVolume = startVolume + (endVolume - startVolume) * fraction
                try {
                    player.setVolume(currentVolume, currentVolume)
                } catch (e: Exception) {
                    if (de.familienwecker.famwake.BuildConfig.DEBUG) Log.w("RingingActivity", "Failed to adjust volume: ${e.message}")
                    break
                }
            }
        }
    }

    private fun executeStop(isMissedTimeout: Boolean) {
        val unlocked = isDeviceUnlocked
        val appSettings = if (unlocked) (application as FamWakeApplication).appSettings else null

        // Snooze-Status löschen, damit der Banner auf MainScreen verschwindet
        appSettings?.setSnoozeUntil(null)
        appSettings?.setSnoozeCount(0)
        de.familienwecker.famwake.alarm.AlarmBackupPrefs.clearSnooze(this, currentMemberId)
        if (!isMissedTimeout) {
            appSettings?.setAwakeToday(true)
            val todayStr = java.time.LocalDate.now().toString()
            de.familienwecker.famwake.alarm.AlarmBackupPrefs.setAwakeTodayDate(this, todayStr)
        }
        val savedLocalTimeBeforeCancel = de.familienwecker.famwake.alarm.AlarmBackupPrefs.getAllBackups(this)
            .find { it.memberId == currentMemberId }?.localTimeStr
        alarmScheduler.cancelWakeUp(currentMemberId, isSnooze = true)
        alarmScheduler.cancelWakeUp(currentMemberId, isSnooze = false)

        if (unlocked && appSettings != null) {
            val familyId = appSettings.familyId.value
            val isLocalOnly = appSettings.isLocalOnlyFamily.value
            val appContext = applicationContext
            kotlinx.coroutines.CoroutineScope(
                kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob()
            ).launch {
                try {
                    val memberRepo = FamWakeApplication.instance.memberRepository
                    val currentMembers = memberRepo.members.first()
                    val updatedMembers = currentMembers.map { m ->
                        if (m.id == currentMemberId) {
                            m.copy(
                                isAwakeToday = if (isMissedTimeout) m.isAwakeToday else true,
                                snoozeUntil = null,
                                snoozeCount = 0
                            )
                        } else m
                    }
                    val targetMember = updatedMembers.find { it.id == currentMemberId }
                    if (targetMember != null) {
                        memberRepo.upsertMember(targetMember)
                    }

                    if (appSettings.isAlarmEnabled.value && currentMemberId.isNotEmpty() && updatedMembers.isNotEmpty()) {
                        val tz = kotlinx.datetime.TimeZone.currentSystemDefault()
                        val nowKmp = kotlinx.datetime.Clock.System.now().toLocalDateTime(tz)
                        val globalBuffer = de.familienwecker.famwake.alarm.AlarmBackupPrefs.getGlobalBufferMinutes(appContext)
                        val plan = de.familienwecker.famwake.algorithm.AlarmPlanner.planSchedules(
                            members = updatedMembers,
                            myMemberId = currentMemberId,
                            selectedDate = null,
                            globalBufferMinutes = globalBuffer,
                            vacationUntil = appSettings.vacationUntil.value,
                            isAwakeToday = true,
                            now = nowKmp,
                            timeZone = tz
                        )
                        val decision = de.familienwecker.famwake.algorithm.AlarmPlanner.decideAlarmAction(
                            schedule = plan.deviceSchedule,
                            myMemberId = currentMemberId,
                            isAwakeToday = true,
                            vacationUntil = appSettings.vacationUntil.value,
                            snoozeUntil = null,
                            now = nowKmp,
                            timeZone = tz
                        )
                        if (decision is de.familienwecker.famwake.algorithm.AlarmDecision.ScheduleRegular) {
                            de.familienwecker.famwake.alarm.AlarmScheduler(appContext).scheduleWakeUp(
                                wakeUpTime = decision.wakeUpTime,
                                memberId = decision.memberId,
                                memberName = decision.memberName,
                                soundUri = appSettings.alarmSoundUri.value,
                                isSnooze = false
                            )
                        }
                    }

                    if (familyId != null && currentMemberId.isNotEmpty() && !isLocalOnly) {
                        kotlinx.coroutines.withTimeoutOrNull(4000L) {
                            val repo = FamWakeApplication.instance.firebaseRepository
                            com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid?.let { uid ->
                                repo.setUserActionMeta(uid, familyId)
                            }
                            repo.updateMemberSnoozeState(familyId, currentMemberId, null, 0)
                            if (!isMissedTimeout) {
                                repo.updateMemberAwakeToday(familyId, currentMemberId, true)
                            }
                        }
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                        Log.e("RingingActivity", "executeStop background sync failed: ${e.message}", e)
                    }
                }
            }
        } else if (currentMemberId.isNotEmpty() && !savedLocalTimeBeforeCancel.isNullOrBlank()) {
            // Direct Boot Fallback: Folgewecker aus gespeicherter Wanduhr-Zeit für morgen planen
            runCatching {
                val lt = java.time.LocalTime.parse(savedLocalTimeBeforeCancel)
                val tomorrowDate = java.time.LocalDate.now().plusDays(1)
                val tomorrowDt = java.time.LocalDateTime.of(tomorrowDate, lt)
                alarmScheduler.scheduleWakeUp(
                    wakeUpTime = tomorrowDt.toKmpLocalDateTime(),
                    memberId = currentMemberId,
                    memberName = currentMemberName,
                    soundUri = intent.getStringExtra("SOUND_URI")
                        ?: de.familienwecker.famwake.alarm.AlarmBackupPrefs.getSoundUri(this),
                    isSnooze = false,
                    persistBackup = true
                )
            }
        }

        if (isMissedTimeout) {
            try {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    val channel = android.app.NotificationChannel(
                        "missed_alarm",
                        getString(R.string.notif_channel_missed_alarm),
                        NotificationManager.IMPORTANCE_DEFAULT
                    )
                    nm.createNotificationChannel(channel)
                }
                val notifText = getString(R.string.notif_alarm_missed, alarmTriggeredTime.hour, alarmTriggeredTime.minute)
                val fallbackTitle = getString(R.string.app_name_short)
                val notif = android.app.Notification.Builder(this, "missed_alarm")
                    .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                    .setContentTitle(if (currentMemberName.isNotEmpty()) currentMemberName else fallbackTitle)
                    .setContentText(notifText)
                    .setAutoCancel(true)
                    .build()
                nm.notify(currentMemberId.hashCode().and(0x7fffffff), notif)
            } catch (e: Exception) {
                if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                    android.util.Log.w("RingingActivity", "Missed alarm notification failed", e)
                }
            }
            stopRingtoneAndLock()
            finish()
        } else {
            if (unlocked && FamWakeApplication.isAptabaseConfigured) {
                Aptabase.instance.trackEvent("alarm_dismissed")
            }
            stopRingtoneAndOpenApp()
        }
    }

    // Stop: Sound aus, Flags behalten damit MainActivity sichtbar wird
    private fun stopRingtoneAndOpenApp() {
        fadeInJob?.cancel()
        fadeInJob = null
        try {
            if (isDeviceUnlocked) {
                val appSettings = (application as FamWakeApplication).appSettings
                appSettings.setLastAlarmTime(System.currentTimeMillis())
            }
        } catch (e: Exception) {
            if (de.familienwecker.famwake.BuildConfig.DEBUG) Log.w("RingingActivity", "Failed to update last alarm time", e)
        }
        try {
            mediaPlayer?.stop()
        } catch (e: IllegalStateException) {
            if (de.familienwecker.famwake.BuildConfig.DEBUG) Log.w("RingingActivity", "Failed to stop media player: ${e.message}")
        }
        mediaPlayer?.release()
        mediaPlayer = null
        // KEINE Flags löschen – Keyguard bleibt dismissed, damit die App sichtbar ist
        finish()
    }

    // Snooze: Sound aus, Flags löschen damit Handy gesperrt bleibt
    private fun stopRingtoneAndLock() {
        fadeInJob?.cancel()
        fadeInJob = null
        try {
            if (isDeviceUnlocked) {
                val appSettings = (application as FamWakeApplication).appSettings
                appSettings.setLastAlarmTime(System.currentTimeMillis())
            }
        } catch (e: Exception) {
            if (de.familienwecker.famwake.BuildConfig.DEBUG) Log.w("RingingActivity", "Failed to update last alarm time", e)
        }
        try {
            mediaPlayer?.stop()
        } catch (e: IllegalStateException) {
            if (de.familienwecker.famwake.BuildConfig.DEBUG) Log.w("RingingActivity", "Failed to stop media player: ${e.message}")
        }
        mediaPlayer?.release()
        mediaPlayer = null
        
        // Window-Flags zurücksetzen → Handy kehrt zum Sperrbildschirm zurück
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(false)
            setTurnScreenOn(false)
        } else {
            @Suppress("DEPRECATION")
            window.clearFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        
        finishAndRemoveTask()
    }

    override fun onDestroy() {
        super.onDestroy()
        fadeInJob?.cancel()
        fadeInJob = null
        try {
            mediaPlayer?.stop()
        } catch (_: IllegalStateException) {
            // MediaPlayer war evtl. noch nicht gestartet
        }
        mediaPlayer?.release()
        mediaPlayer = null
    }
}

@Composable
fun RingingScreen(
    memberName: String,
    snoozeCount: Int,
    onStopClicked: () -> Unit,
    onSnoozeClicked: () -> Unit
) {
    val snoozeMaxReached = snoozeCount >= SnoozeConfig.MAX_SNOOZE_COUNT
    val reducedMotion = de.familienwecker.famwake.ui.components.isReducedMotionEnabled()

    // Lottie-Animation
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.wakeup))
    val lottieProgress by animateLottieCompositionAsState(
        composition = composition,
        iterations = if (reducedMotion) 1 else LottieConstants.IterateForever
    )

    // Zufälligen Grußtext einmalig beim Start wählen (stabil über Recompositions)
    val messages = stringArrayResource(R.array.ringing_messages)
    val randomMessage = remember { messages.random() }

    // Gradient: Dunkellila oben → Warmes Pfirsich unten
    val gradientBrush = Brush.verticalGradient(
        colors = listOf(
            RingingPurpleDark,
            RingingPurpleMed,
            RingingPeach
        )
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(brush = gradientBrush)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 28.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(16.dp))

            // Panda Lottie-Animation
            LottieAnimation(
                composition = composition,
                progress = { lottieProgress },
                modifier = Modifier
                    .size(280.dp)
            )

            // Texte
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.ringing_wake_up, memberName),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    color = Color.White
                )
                Text(
                    text = randomMessage,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }

            // Buttons mit Glassmorphism
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Snooze (dunkler Kontrast-Scrim >= 7:1 WCAG AA/AAA über RingingPeach) – disabled wenn Max erreicht
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(RingingPurpleDark.copy(alpha = if (snoozeMaxReached) 0.50f else 0.76f))
                        .border(
                            width = 1.dp,
                            color = Color.White.copy(alpha = if (snoozeMaxReached) 0.25f else 0.45f),
                            shape = RoundedCornerShape(12.dp)
                        )
                        .then(
                            if (snoozeMaxReached) {
                                Modifier
                                    .alpha(0.75f)
                                    .semantics {
                                        role = Role.Button
                                        disabled()
                                    }
                            } else {
                                Modifier.clickable(
                                    role = Role.Button,
                                    onClick = onSnoozeClicked
                                )
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Snooze,
                            contentDescription = stringResource(R.string.cd_snooze_alarm),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (snoozeMaxReached) {
                                stringResource(R.string.snooze_max_reached)
                            } else {
                                stringResource(
                                    R.string.snooze_counter,
                                    snoozeCount + 1,
                                    SnoozeConfig.MAX_SNOOZE_COUNT
                                )
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }
                }

                // Stop (solider weißer Hintergrund)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.92f))
                        .clickable(
                            role = androidx.compose.ui.semantics.Role.Button,
                            onClick = onStopClicked
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.AlarmOff,
                            contentDescription = stringResource(R.string.cd_stop_alarm),
                            tint = RingingPurpleDark,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.ringing_stop),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = RingingPurpleDark
                        )
                    }
                }
            }
        }
    }
}
