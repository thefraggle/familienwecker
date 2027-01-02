package de.familienwecker.famwake.ui.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.familienwecker.famwake.algorithm.Scheduler
import de.familienwecker.famwake.alarm.AlarmScheduler
import de.familienwecker.famwake.data.AppError
import de.familienwecker.famwake.data.appErrorFromException
import de.familienwecker.famwake.data.toUiText
import de.familienwecker.famwake.data.FirebaseRepository
import de.familienwecker.famwake.util.TooltipKeys
import de.familienwecker.famwake.util.DeviceTrustLevel
import de.familienwecker.famwake.util.DeviceTrustManager
import de.familienwecker.famwake.data.IFirebaseRepository
import de.familienwecker.famwake.model.FamilyMember
import de.familienwecker.famwake.model.FamilySchedule
import de.familienwecker.famwake.model.ScheduleMessage
import de.familienwecker.famwake.model.toJavaLocalTime
import de.familienwecker.famwake.model.toJavaLocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.todayIn
import de.familienwecker.famwake.util.isBefore
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.combine
import de.familienwecker.famwake.R
import de.familienwecker.famwake.FamWakeApplication
import de.familienwecker.famwake.FamWakeMessagingService
import de.familienwecker.famwake.ui.util.UiText
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.auth.auth
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.delay
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Zentraler State-Halter für die FamWake-App.
 *
 * Die Geschäftslogik ist in folgende Extension-Dateien ausgelagert:
 *  - FamilyViewModel+Alarm.kt    → Alarm-Berechnung, applyAlarms, snooze
 *  - FamilyViewModel+Member.kt   → CRUD-Operationen für Familienmitglieder
 *  - FamilyViewModel+Family.kt   → Familie erstellen/beitreten/verlassen
 *  - FamilyViewModel+Settings.kt → Sprache, Theme, Feedback, Admin
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FamilyViewModel(
    application: Application,
    internal val repository: IFirebaseRepository = (application as FamWakeApplication).firebaseRepository,
    internal val appSettings: de.familienwecker.famwake.data.AppSettings = (application as FamWakeApplication).appSettings,
    internal val memberRepository: de.familienwecker.famwake.data.MemberRepository = (application as FamWakeApplication).memberRepository
) : AndroidViewModel(application) {

    // ── Interne Helfer ────────────────────────────────────────────────────────

    internal val scheduler = Scheduler()
    internal val alarmScheduler: de.familienwecker.famwake.alarm.AlarmPlatformScheduler = AlarmScheduler(application)
    internal val auth = Firebase.auth

    /** Kurzform für getApplication() – vermeidet voll qualifizierte Wiederholungen in Extensions. */
    internal val app: Application get() = getApplication()

    /** UID des aktuell eingeloggten Users (null wenn nicht eingeloggt). */
    val currentUserId: String?
        get() = auth.currentUser?.uid

    // ── Offline-Schreib-Hinweis ───────────────────────────────────────────────

    internal val _offlineWriteHint = MutableStateFlow<UiText?>(null)
    val offlineWriteHint: StateFlow<UiText?> = _offlineWriteHint.asStateFlow()
    fun clearOfflineWriteHint() { _offlineWriteHint.value = null }

    /** Interner Zugang zu viewModelScope für Extension-Funktionen. */
    internal val scope get() = viewModelScope

    // ── Settings-Flows (aus AppSettings) ─────────────────────────────────────

    val myMemberId: StateFlow<String?> = appSettings.myMemberId
    val alarmSoundUri: StateFlow<String?> = appSettings.alarmSoundUri
    val isGentleWakeEnabled: StateFlow<Boolean> = appSettings.isGentleWakeEnabled
    val isEveningReminderEnabled: StateFlow<Boolean> = appSettings.isEveningReminderEnabled
    val familyId: StateFlow<String?> = appSettings.familyId
    val joinCode: StateFlow<String?> = appSettings.joinCode
    val familyName: StateFlow<String?> = appSettings.familyName
    val language: StateFlow<String> = appSettings.language
    val themePreference: StateFlow<String> = appSettings.theme
    val isAlarmEnabled: StateFlow<Boolean> = appSettings.isAlarmEnabled
    val isAwakeTodayLocal: StateFlow<Boolean> = appSettings.isAwakeToday
    val onboardingCompleted: StateFlow<Boolean> = appSettings.onboardingCompleted
    val isLocalOnlyFamily: StateFlow<Boolean> = appSettings.isLocalOnlyFamily

    private val _selectedDayOfWeek = MutableStateFlow<Int?>(null)
    val selectedDayOfWeek: StateFlow<Int?> = _selectedDayOfWeek.asStateFlow()
    fun selectDayOfWeek(day: Int?) {
        _selectedDayOfWeek.value = day
        recalculateSchedule()
    }

    // Globaler Puffer zwischen Bad-Slots (aus Firestore Family-Doc / lokalem Cache)
    internal val _globalBufferMinutes = MutableStateFlow(appSettings.globalBufferMinutes.value)
    val globalBufferMinutes: StateFlow<Long> = _globalBufferMinutes.asStateFlow()

    // ── Urlaubsmodus ──────────────────────────────────────────────────────────
    val vacationUntil: StateFlow<String?> = appSettings.vacationUntil

    fun setVacationUntil(date: String?) {
        val previousVac = appSettings.vacationUntil.value
        appSettings.setVacationUntil(date)
        recalculateSchedule()

        val currentFamilyId = familyId.value
        if (currentFamilyId.isNullOrBlank() || appSettings.isLocalOnlyFamily.value) return

        scope.launch {
            try {
                auth.currentUser?.uid?.let { repository.setUserActionMeta(it, currentFamilyId) }
                kotlinx.coroutines.withTimeoutOrNull(4000L) {
                    repository.updateVacationUntil(currentFamilyId, date)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                    Log.e("FamilyViewModel", "Failed to update vacationUntil: ${e.message}", e)
                }
                appSettings.setVacationUntil(previousVac)
                recalculateSchedule()
                _errorMessage.value = UiText.StringResource(R.string.error_sync_failed, e.localizedMessage ?: "")
            }
        }
    }

    fun clearVacation() {
        setVacationUntil(null)
    }

    fun setVacationPreset(daysToAdd: Long) {
        val target = java.time.LocalDate.now().plusDays(daysToAdd)
        setVacationUntil(target.toString())
    }

    fun setVacationPresetEndOfMonth() {
        val now = java.time.LocalDate.now()
        val target = now.withDayOfMonth(now.lengthOfMonth())
        setVacationUntil(target.toString())
    }

    fun formatVacationDate(dateStr: String?): String {
        if (dateStr.isNullOrBlank()) return ""
        return try {
            val date = java.time.LocalDate.parse(dateStr)
            val appLocale = java.util.Locale.getDefault()
            val pattern = android.text.format.DateFormat.getBestDateTimePattern(appLocale, "EEEdMMM")
            val formatter = java.time.format.DateTimeFormatter.ofPattern(pattern, appLocale)
            date.format(formatter)
        } catch (_: Exception) {
            dateStr
        }
    }

    fun getFirstAlarmDateAfterVacation(vacationUntilStr: String?): String? {
        if (vacationUntilStr.isNullOrBlank()) return null
        return try {
            val vacEndDate = java.time.LocalDate.parse(vacationUntilStr)
            val startSearchDate = vacEndDate.plusDays(1)
            val currentMembers = members.value
            val currentMyId = myMemberId.value
            val myMember = currentMembers.find { it.id == currentMyId }

            for (offset in 0L..6L) {
                val checkDate = startSearchDate.plusDays(offset)
                val dow = checkDate.dayOfWeek.value
                val hasAlarm = if (myMember != null) {
                    val profile = myMember.dayProfiles?.get(dow)
                    !myMember.isPaused && (profile?.isActive ?: false)
                } else {
                    currentMembers.any { m ->
                        val profile = m.dayProfiles?.get(dow)
                        !m.isPaused && (profile?.isActive ?: false)
                    }
                }
                if (hasAlarm) {
                    val appLocale = java.util.Locale.getDefault()
                    val pattern = android.text.format.DateFormat.getBestDateTimePattern(appLocale, "EEEdMMM")
                    val formatter = java.time.format.DateTimeFormatter.ofPattern(pattern, appLocale)
                    return checkDate.format(formatter)
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    // ── „Bad ist frei!“-Push ──────────────────────────────────────────────────
    private val _bathroomFreeSending = MutableStateFlow(false)
    val bathroomFreeSending: StateFlow<Boolean> = _bathroomFreeSending.asStateFlow()

    private val _bathroomFreeSent = MutableStateFlow(false)
    val bathroomFreeSent: StateFlow<Boolean> = _bathroomFreeSent.asStateFlow()

    fun notifyBathroomFree(onComplete: (Boolean) -> Unit = {}) {
        val fid = familyId.value ?: return
        val myId = myMemberId.value ?: return
        val myMember = members.value.find { it.id == myId } ?: return

        scope.launch {
            _bathroomFreeSending.value = true
            val result = repository.notifyBathroomFree(fid, myId)
            _bathroomFreeSending.value = false
            result.onSuccess {
                _bathroomFreeSent.value = true
                onComplete(true)
                delay(3000)
                _bathroomFreeSent.value = false
            }.onFailure { err ->
                _errorMessage.value = de.familienwecker.famwake.data.appErrorFromException(err).toUiText()
                onComplete(false)
            }
        }
    }

    // ── Tooltip-Flows ────────────────────────────────────────────────────────

    val tooltipsEnabled: StateFlow<Boolean> = appSettings.tooltipsEnabled
    private val _tooltipsSeen = appSettings.tooltipsSeen
    val tooltipAwakeSeen: StateFlow<Boolean>      = _tooltipsSeen.map { it[TooltipKeys.AWAKE]       ?: false }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val tooltipDragSeen: StateFlow<Boolean>       = _tooltipsSeen.map { it[TooltipKeys.DRAG]        ?: false }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val tooltipWakeWindowSeen: StateFlow<Boolean> = _tooltipsSeen.map { it[TooltipKeys.WAKE_WINDOW] ?: false }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val tooltipBathroomSeen: StateFlow<Boolean>   = _tooltipsSeen.map { it[TooltipKeys.BATHROOM]    ?: false }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val tooltipInviteSeen: StateFlow<Boolean>     = _tooltipsSeen.map { it[TooltipKeys.INVITE]      ?: false }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val tooltipSwitchSeen: StateFlow<Boolean>     = _tooltipsSeen.map { it[TooltipKeys.SWITCH]      ?: false }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val tooltipWeekdaysSeen: StateFlow<Boolean>   = _tooltipsSeen.map { it[TooltipKeys.WEEKDAYS]    ?: false }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val tooltipAlarmSoundSeen: StateFlow<Boolean> = _tooltipsSeen.map { it[TooltipKeys.ALARM_SOUND] ?: false }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val tooltipBufferSeen: StateFlow<Boolean>     = _tooltipsSeen.map { it[TooltipKeys.BUFFER]      ?: false }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setOnboardingCompleted(completed: Boolean) = appSettings.setOnboardingCompleted(completed)
    fun setTooltipsEnabled(enabled: Boolean)        = appSettings.setTooltipsEnabled(enabled)
    fun markTooltipSeen(key: String)                = appSettings.setTooltipSeen(key, true)
    fun resetAllTooltips() { TooltipKeys.ALL.forEach { appSettings.setTooltipSeen(it, false) } }

    // ── Push-Notifications ────────────────────────────────────────────────────

    val pushNotificationsEnabled: StateFlow<Boolean> = appSettings.pushNotificationsEnabled
    fun setPushNotificationsEnabled(enabled: Boolean) {
        appSettings.setPushNotificationsEnabled(enabled)
        // Dual-Write: synchrone SharedPreferences für den FCM-Service,
        // weil DataStore bei Kaltstart noch nicht geladen sein kann.
        getApplication<FamWakeApplication>().getSharedPreferences("famwake_push_prefs", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean("push_enabled", enabled).apply()
        if (enabled) {
            FamWakeMessagingService.refreshAndSaveToken(getApplication())
        } else {
            FamWakeMessagingService.deleteToken()
        }
    }

    val tooltipKeyAwake      get() = TooltipKeys.AWAKE
    val tooltipKeyDrag       get() = TooltipKeys.DRAG
    val tooltipKeyWakeWindow get() = TooltipKeys.WAKE_WINDOW
    val tooltipKeyBathroom   get() = TooltipKeys.BATHROOM
    val tooltipKeyInvite     get() = TooltipKeys.INVITE
    val tooltipKeySwitch     get() = TooltipKeys.SWITCH
    val tooltipKeyWeekdays   get() = TooltipKeys.WEEKDAYS
    val tooltipKeyAlarmSound get() = TooltipKeys.ALARM_SOUND
    val tooltipKeyBuffer     get() = TooltipKeys.BUFFER


    // ── UI-State ──────────────────────────────────────────────────────────────

    internal val _members = MutableStateFlow<PersistentList<FamilyMember>>(persistentListOf())
    val members: StateFlow<PersistentList<FamilyMember>> = _members.asStateFlow()
    internal val _schedule = MutableStateFlow<FamilySchedule?>(null)
    val schedule: StateFlow<FamilySchedule?> = _schedule.asStateFlow()

    internal val _deviceSchedule = MutableStateFlow<FamilySchedule?>(null)
    val deviceSchedule: StateFlow<FamilySchedule?> = _deviceSchedule.asStateFlow()
    internal val _errorMessage = MutableStateFlow<UiText?>(null)
    val errorMessage: StateFlow<UiText?> = if (de.familienwecker.famwake.FamWakeApplication.isScreenshotMode) {
        MutableStateFlow<UiText?>(null).asStateFlow()
    } else {
        _errorMessage.asStateFlow()
    }

    fun setError(message: UiText) { _errorMessage.value = message }
    fun clearError() { _errorMessage.value = null }

    internal val _infoMessage = MutableStateFlow<UiText?>(null)
    val infoMessage: StateFlow<UiText?> = _infoMessage.asStateFlow()
    fun showInfo(message: UiText) { _infoMessage.value = message }
    fun clearInfo() { _infoMessage.value = null }



    internal val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    internal val _syncStatus = MutableStateFlow(de.familienwecker.famwake.model.SyncStatus())
    val syncStatus: StateFlow<de.familienwecker.famwake.model.SyncStatus> = _syncStatus.asStateFlow()

    internal val _pendingJoinCode = MutableStateFlow<String?>(null)
    val pendingJoinCode: StateFlow<String?> = _pendingJoinCode.asStateFlow()

    internal val _pendingPlanImport = MutableStateFlow<de.familienwecker.famwake.model.ImportedPlan?>(null)
    val pendingPlanImport: StateFlow<de.familienwecker.famwake.model.ImportedPlan?> = _pendingPlanImport.asStateFlow()

    internal val _isJoiningFamily = MutableStateFlow(false)
    val isJoiningFamily: StateFlow<Boolean> = _isJoiningFamily.asStateFlow()

    internal val _isOffline = MutableStateFlow(false)
    val isOffline: StateFlow<Boolean> = _isOffline.asStateFlow()

    // ── Geräteintegrität (Play Integrity API) ─────────────────────────────────

    private val _deviceTrustLevel = MutableStateFlow(DeviceTrustLevel.UNKNOWN)
    val deviceTrustLevel: StateFlow<DeviceTrustLevel> = _deviceTrustLevel.asStateFlow()

    /** true = gerootetes/manipuliertes Gerät → Firebase-Sync deaktiviert. */
    val isSyncBlocked: StateFlow<Boolean> = _deviceTrustLevel
        .map { it == DeviceTrustLevel.UNTRUSTED }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    internal val _pendingPauseIds = MutableStateFlow<Set<String>>(emptySet())
    val pendingPauseIds: StateFlow<Set<String>> = _pendingPauseIds.asStateFlow()

    internal val _isSendingFeedback = MutableStateFlow(false)
    val isSendingFeedback = _isSendingFeedback.asStateFlow()

    // Verhindert den kurzen "Kein Profil"-Flash während der Auto-Claim läuft
    internal val _isAutoClaimInProgress = MutableStateFlow(false)
    val isAutoClaimInProgress: StateFlow<Boolean> = _isAutoClaimInProgress.asStateFlow()

    internal val _feedbackError = MutableStateFlow<UiText?>(null)
    val feedbackError = _feedbackError.asStateFlow()

    internal val _feedbackSubmitted = MutableStateFlow(false)
    val feedbackSubmitted = _feedbackSubmitted.asStateFlow()

    // ── Interne Jobs & Caches ─────────────────────────────────────────────────

    private var offlineDebounceJob: Job? = null
    private var membersJob: Job? = null
    private var syncStatusJob: Job? = null
    private var familyDataJob: Job? = null
    internal var lastScheduledAlarmMillis: Long? = null
    /** Letzte bekannte Weckzeit des eigenen Members – für Snooze-Shift-Notification. */
    internal var lastKnownWakeUpTime: kotlinx.datetime.LocalTime? = null
    internal val memberDebounceJobs = mutableMapOf<String, Job>()
    internal var alarmToggleJob: Job? = null
    internal var scheduleJob: Job? = null

    // ── Connectivity ──────────────────────────────────────────────────────────

    private val networkMonitor = de.familienwecker.famwake.util.createNetworkMonitor(application)

    // ── Admin-Status ──────────────────────────────────────────────────────────

    internal val _familyCreatorId = MutableStateFlow(appSettings.familyCreatorId.value)
    val familyCreatorId: StateFlow<String?> = _familyCreatorId.asStateFlow()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val isGlobalAdmin: StateFlow<Boolean> = repository.getAuthStateFlow()
        .flatMapLatest { user ->
            user?.uid?.let { uid ->
                repository.checkIsGlobalAdminFlow(uid)
                    .catch { e ->
                        if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                            android.util.Log.e("FamilyViewModel", "isGlobalAdmin Flow Error: ${e.message}")
                        }
                        emit(false)
                    }
            } ?: flowOf(false)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)


    val isAdmin: StateFlow<Boolean> = combine(isGlobalAdmin, _familyCreatorId) { isGlobal, creatorId ->
        isGlobal || (auth.currentUser?.uid != null && auth.currentUser?.uid == creatorId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    // ── Anonymous-Status (M12: aus Composable in ViewModel verschoben) ────────

    /** true wenn der aktuelle Firebase-User anonym eingeloggt ist. */
    val isAnonymous: StateFlow<Boolean> = repository.getAuthStateFlow()
        .map { user -> user?.isAnonymous == true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), auth.currentUser?.isAnonymous == true)

    // ── Snooze ────────────────────────────────────────────────────────────────

    val snoozeUntil: StateFlow<java.time.LocalDateTime?> = appSettings.snoozeUntil
        .map { it?.toJavaLocalDateTime() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val snoozeCount: StateFlow<Int> = appSettings.snoozeCount

    init {
        networkMonitor.startMonitoring()
        viewModelScope.launch(Dispatchers.IO) {
            var wasOffline = false
            var isFirstEmission = true
            networkMonitor.isOnline.collect { online ->
                val isNowOffline = !online
                _isOffline.value = isNowOffline
                // Cold-Start online oder Offline → Online Übergang: ausstehende lokale Familie synchronisieren
                if ((isFirstEmission || wasOffline) && online && appSettings.isLocalOnlyFamily.value) {
                    syncPendingFamily()
                }
                isFirstEmission = false
                wasOffline = isNowOffline
            }
        }

        // Cancel alarm for old member ID when myMemberId changes
        viewModelScope.launch(Dispatchers.IO) {
            var lastMemberId: String? = appSettings.myMemberId.value
            appSettings.myMemberId.collect { newId ->
                if (lastMemberId != null && lastMemberId != newId) {
                    lastMemberId?.let {
                        alarmScheduler.cancelWakeUp(it, isSnooze = false)
                        alarmScheduler.cancelWakeUp(it, isSnooze = true)
                    }
                }
                lastMemberId = newId
            }
        }

        // Integritätscheck beim Start – asynchron, blockiert den Init nicht.
        // Ergebnis wird in Aptabase geloggt ("integrity_check").
        // Im Monitoring-Modus (v1.7.7) ist isSyncBlocked immer false.
        viewModelScope.launch(Dispatchers.IO) {
            val trustManager = DeviceTrustManager(getApplication())
            _deviceTrustLevel.value = trustManager.checkTrust()
        }

        viewModelScope.launch(Dispatchers.IO) {
            memberRepository.members.collect { membersList ->
                if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                    android.util.Log.d("FamilyViewModel", "UI Source: Received ${membersList.size} members from Room")
                }
                val checkedMembers = checkAndResetMembers(membersList).toMutableList()
                // Lokalen State für eigenen Member beibehalten,
                // um Überschreibung durch Room/Firestore-Roundtrip zu verhindern.
                val myId = myMemberId.value
                val alarmsOn = isAlarmEnabled.value
                if (myId != null) {
                    val idx = checkedMembers.indexOfFirst { it.id == myId }
                    if (idx != -1) {
                        var overridden = checkedMembers[idx].copy(
                            deviceAlarmEnabled = alarmsOn,
                            // Lokales Flag hat am heutigen Tag Vorrang (z. B. nach Alarm-Dismissal in RingingActivity),
                            // damit ein verzögerter Room/Firestore-Write das Flag nicht wieder auf false setzt.
                            isAwakeToday = appSettings.isAwakeTodayEffective() || checkedMembers[idx].isAwakeToday
                        )
                        // Synchronisiere lokalen Wach-Status, wenn Room/Firestore den Member als wach führt
                        if (checkedMembers[idx].isAwakeToday && !appSettings.isAwakeTodayEffective()) {
                            appSettings.setAwakeToday(true)
                        }
                        // Snooze-State: Lokal gesetzten Snooze beibehalten, da der Firestore/Room-Write
                        // noch unterwegs sein kann und der Observer sonst den Snooze überschreibt
                        val localSnooze = appSettings.snoozeUntil.value
                        if (localSnooze != null) {
                            val nowDateTime = kotlinx.datetime.Clock.System.now()
                                .toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault())
                            if (localSnooze > nowDateTime) {
                                overridden = overridden.copy(
                                    snoozeUntil = localSnooze,
                                    snoozeCount = appSettings.snoozeCount.value
                                )
                            }
                        }
                        checkedMembers[idx] = overridden
                    }
                }
                _members.value = checkedMembers.toPersistentList()

                val uid = auth.currentUser?.uid
                if (uid != null) {
                    val rawRemoteMe = membersList.find { it.claimedByUserId == uid }
                    val memberForMe = checkedMembers.find { it.claimedByUserId == uid }
                    if (memberForMe != null) {
                        if (memberForMe.id != myMemberId.value) {
                            appSettings.setMyMemberId(memberForMe.id)
                            appSettings.setMyMemberName(memberForMe.name)
                        }
                        // Synchronisiere lokalen Wach-Status, wenn Firestore/Room den Member als nicht-wach führt
                        // (z. B. nach Cloud Function Reset um Mitternacht oder Reset durch anderes Gerät).
                        val todayStr = java.time.LocalDate.now().toString()
                        val remoteExplicitlyReset = rawRemoteMe != null && !rawRemoteMe.isAwakeToday && rawRemoteMe.lastResetDate == todayStr
                        if ((!memberForMe.isAwakeToday || remoteExplicitlyReset) && appSettings.isAwakeToday.value) {
                            appSettings.setAwakeToday(false)
                            if (remoteExplicitlyReset) {
                                checkedMembers[checkedMembers.indexOfFirst { it.id == memberForMe.id }] =
                                    memberForMe.copy(isAwakeToday = false)
                                _members.value = checkedMembers.toPersistentList()
                            }
                        }
                        // Selbstheilung: Falls die deviceId nach Reinstall/Preferences-Wipe fehlt,
                        // automatisch im Firestore nachtragen – nur wenn null/blank, um Ping-Pong-Schreibschleifen
                        // zwischen mehreren Geräten mit demselben Account zu verhindern.
                        if (memberForMe.claimedByDeviceId.isNullOrBlank()) {
                            addOrUpdateMemberDebounced(memberForMe.copy(claimedByDeviceId = appSettings.deviceId))
                        }
                        // Selbstheilung: Wenn der Nutzer einen aktiven Member hat und in der App
                        // isAlarmEnabled fälschlich aus ist (z.B. nach Update 2.1.21),
                        // den Wecker automatisch wieder aktivieren, sofern nicht explizit pausiert.
                        if (!isAlarmEnabled.value && memberForMe.deviceAlarmEnabled != false && !memberForMe.isPaused) {
                            setAlarmEnabled(true)
                        }
                    } else if (myMemberId.value != null && !_isAutoClaimInProgress.value) {
                        // Profil wurde aktiv von der Familie gelöscht oder freigegeben.
                        // WICHTIG: Niemals clearen wenn die Liste leer ist (z.B. während Sync/Cache-Laden)!
                        val myIdExistsInList = checkedMembers.any { it.id == myMemberId.value }
                        if (checkedMembers.isNotEmpty() && !myIdExistsInList) {
                            appSettings.setMyMemberId(null)
                            appSettings.setMyMemberName(null)
                            appSettings.setAlarmEnabled(false)
                        }
                    }
                }
                recalculateSchedule()
            }
        }

        // Sync-Datenfluss: Firestore → Room
        viewModelScope.launch(Dispatchers.IO) {
            try {
                var previousFamilyId: String? = null
                familyId.collect { currentFamilyId ->
                    membersJob?.cancel()
                    syncStatusJob?.cancel()
                    familyDataJob?.cancel()

                    // Cache nur leeren, wenn tatsächlich zu einer ANDEREN Familie gewechselt wurde.
                    // Verhindert, dass beim Kaltstart mit derselben Familie die Members kurz gelöscht werden.
                    if (previousFamilyId != null && previousFamilyId != currentFamilyId) {
                        if (!de.familienwecker.famwake.FamWakeApplication.isScreenshotMode) {
                            memberRepository.clearCache()
                        }
                        _schedule.value = null
                    }
                    previousFamilyId = currentFamilyId

                    if (!currentFamilyId.isNullOrBlank() && !appSettings.isLocalOnlyFamily.value && !de.familienwecker.famwake.FamWakeApplication.isScreenshotMode) {
                        if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                            android.util.Log.d("FamilyViewModel", "Start sync for family: $currentFamilyId")
                        }
                        refreshData()
                        familyDataJob = launch {
                            try {
                                repository.getFamilyDataFlow(currentFamilyId).collect { data ->
                                    if (data != null) {
                                        _familyCreatorId.value = data.createdByUserId
                                        appSettings.setFamilyCreatorId(data.createdByUserId)
                                        _globalBufferMinutes.value = data.globalBufferMinutes
                                        appSettings.setGlobalBufferMinutes(data.globalBufferMinutes)
                                        de.familienwecker.famwake.alarm.AlarmBackupPrefs.saveGlobalBufferMinutes(
                                            getApplication(),
                                            data.globalBufferMinutes
                                        )
                                        val oldVac = appSettings.vacationUntil.value
                                        val newVac = data.vacationUntil
                                        val todayStr = java.time.LocalDate.now().toString()

                                        // Zombie-Cleanup: wenn Urlaub in der Vergangenheit liegt, lokal entfernen und nur durch Creator/Admin remote löschen
                                        val isCreatorOrAdmin = auth.currentUser?.uid == data.createdByUserId || isGlobalAdmin.value
                                        val effectiveVac = if (newVac != null && newVac.compareTo(todayStr) < 0) {
                                            if (isCreatorOrAdmin) clearVacation()
                                            null
                                        } else {
                                            newVac
                                        }

                                        appSettings.setVacationUntil(effectiveVac)
                                        if (data.name.isNotBlank()) {
                                            appSettings.setFamilyName(data.name)
                                        }
                                        if (oldVac != effectiveVac) {
                                            recalculateSchedule()
                                        }
                                    } else if (!appSettings.isLocalOnlyFamily.value) {
                                        // Familie wurde serverseitig gelöscht → lokal sauber aufräumen
                                        stopSyncJobs()
                                        cancelAlarmForCurrentUser()
                                        memberRepository.clearCache()
                                        appSettings.clearAll()
                                        _members.value = kotlinx.collections.immutable.persistentListOf()
                                        _schedule.value = null
                                        _deviceSchedule.value = null
                                        _errorMessage.value = UiText.StringResource(R.string.error_family_not_found)
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                                    android.util.Log.e("FamilyViewModel", "FamilyData Flow Error: ${e.message}")
                                }
                            }
                        }
                        syncStatusJob = launch {
                            try {
                                repository.getSyncStatusFlow(currentFamilyId).collect { status ->
                                    _syncStatus.value = status
                                    // SyncStatus dient nur als Info-Quelle; isOffline wird
                                    // ausschließlich vom NetworkCallback gesteuert (P4: zentralisiert).
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                                    android.util.Log.e("FamilyViewModel", "SyncStatus Flow Error: ${e.message}", e)
                                }
                                _isSyncing.value = false
                            }
                        }
                        membersJob = launch {
                            try {
                                repository.getFamilyMembersFlow(currentFamilyId).collect { membersList ->
                                    if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                                        android.util.Log.d("FamilyViewModel", "Sync: Received ${membersList.size} members from Firestore -> Caching in Room")
                                    }
                                    memberRepository.cacheMembers(membersList)
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                                    android.util.Log.e("FamilyViewModel", "Members Flow Error: ${e.message}", e)
                                }
                                // PERMISSION_DENIED tritt auf, wenn eine Familie gelöscht wird
                                // oder man manuell wechselt. Tritt es auf, ohne dass wir den
                                // Wechsel initiiert haben (Admin hat Familie gelöscht), müssen wir
                                // lokal aufräumen, damit der Alarm aufhört und man nicht festhängt.
                                val isPermissionError =
                                    e.message?.contains("PERMISSION_DENIED", ignoreCase = true) == true ||
                                    e.message?.contains("permission-denied", ignoreCase = true) == true
                                if (!isPermissionError) {
                                    _errorMessage.value = UiText.StringResource(de.familienwecker.famwake.R.string.error_sync_failed, e.localizedMessage ?: "")
                                } else {
                                    if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                                        android.util.Log.w("FamilyViewModel", "Kicked out from family (PERMISSION_DENIED). Forcing local leave.")
                                    }
                                    cancelAlarmForCurrentUser()
                                    appSettings.setFamilyId(null)
                                    appSettings.setJoinCode(null)
                                    appSettings.setFamilyName(null)
                                    appSettings.setMyMemberId(null)
                                    appSettings.setMyMemberName(null)
                                    _errorMessage.value = UiText.StringResource(de.familienwecker.famwake.R.string.error_family_not_found)
                                }
                            }
                        }
                    } else {
                        // Cache bereits oben geleert – kein weiterer Action nötig
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                    android.util.Log.e("FamilyViewModel", "Outer Init Error: ${e.message}", e)
                }
                _errorMessage.value = UiText.StringResource(R.string.error_system, e.localizedMessage ?: getApplication<Application>().getString(R.string.add_member_unknown))
            }
        }

        // Observer MyMemberId – nur Schedule-Neuberechnung.
        // Alarm-State-Transitions (ein/aus) werden ausschließlich durch
        // explizite claim/unclaim-Aufrufe in FamilyViewModel+Member.kt gesteuert.
        viewModelScope.launch {
            try {
                myMemberId.collect { _ ->
                    recalculateSchedule()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                    android.util.Log.w("FamilyViewModel", "myMemberId observer error: ${e.message}")
                }
            }
        }

        // Observer Global Alarm Toggle
        viewModelScope.launch {
            try {
                isAlarmEnabled.collect { recalculateSchedule() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                    android.util.Log.w("FamilyViewModel", "isAlarmEnabled observer error: ${e.message}")
                }
            }
        }

        // Snooze-Cleanup
        viewModelScope.launch {
            val currentSnooze = appSettings.snoozeUntil.value
            if (currentSnooze != null && currentSnooze.toJavaLocalDateTime().isBefore(java.time.LocalDateTime.now().minusMinutes(30))) {
                appSettings.setSnoozeUntil(null)
            }
        }
    }

    fun applyAutoFix() {
        val currentSchedule = _schedule.value ?: return
        if (currentSchedule.isValid) return

        val family = familyId.value ?: return

        scope.launch {
            val updatedMembersMap = mutableMapOf<String, de.familienwecker.famwake.model.FamilyMember>()

            val todayKey = kotlinx.datetime.Clock.System.todayIn(kotlinx.datetime.TimeZone.currentSystemDefault()).dayOfWeek.value
            val targetKey = currentSchedule.targetDate?.dayOfWeek?.value ?: todayKey

            val currentMembers = _members.value
            currentSchedule.memberSchedules.forEach { s ->
                val originalMember = currentMembers.find { it.id == s.member.id } ?: return@forEach
                
                // Wir aktualisieren auch das DayProfile, da der Scheduler dieses bevorzugt
                val updatedProfiles = (originalMember.dayProfiles ?: mapOf()).toMutableMap()
                val currentProfile = updatedProfiles[targetKey]
                if (currentProfile != null) {
                    var newEarliest = currentProfile.earliestWakeUp
                    var newLatest = currentProfile.latestWakeUp
                    
                    if (s.wakeUpTime.isBefore(newEarliest)) {
                        newEarliest = s.wakeUpTime
                    }
                    if (newLatest.isBefore(s.wakeUpTime)) {
                        newLatest = s.wakeUpTime
                    }
                    if (newLatest.isBefore(newEarliest)) {
                        newLatest = newEarliest
                    }
                    
                    updatedProfiles[targetKey] = currentProfile.copy(
                        earliestWakeUp = newEarliest,
                        latestWakeUp = newLatest
                    )
                }

                var newTopEarliest = originalMember.earliestWakeUp
                var newTopLatest = originalMember.latestWakeUp
                if (s.wakeUpTime.isBefore(newTopEarliest)) {
                    newTopEarliest = s.wakeUpTime
                }
                if (newTopLatest.isBefore(s.wakeUpTime)) {
                    newTopLatest = s.wakeUpTime
                }
                if (newTopLatest.isBefore(newTopEarliest)) {
                    newTopLatest = newTopEarliest
                }

                val updatedMember = originalMember.copy(
                    latestWakeUp = newTopLatest,
                    earliestWakeUp = newTopEarliest,
                    dayProfiles = updatedProfiles
                )
                updatedMembersMap[originalMember.id] = updatedMember
            }

            // Lokales Update für sofortiges Feedback
            val currentList = _members.value
            val newList = currentList.map { m ->
                updatedMembersMap[m.id] ?: m
            }
            _members.value = newList.toPersistentList()
            recalculateSchedule()

            val isLocalOnly = appSettings.isLocalOnlyFamily.value
            val currentUid = auth.currentUser?.uid
            if (!isLocalOnly && currentUid != null) {
                // Non-blocking: lokale FIFO-Queue garantiert Reihenfolge vor den Member-Writes
                launch {
                    try {
                        withTimeoutOrNull(4000L) {
                            repository.setUserActionMeta(currentUid, family)
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) {}
                }
            }

            // Änderungen speichern
            updatedMembersMap.values.forEach { updatedMember ->
                try {
                    memberRepository.upsertMember(updatedMember)
                } catch (e: Exception) {
                    if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                        android.util.Log.e("FamilyViewModel", "Room AutoFix write failed: ${e.message}")
                    }
                    // L1: User-Feedback bei Room-Schreibfehler
                    _errorMessage.value = UiText.StringResource(de.familienwecker.famwake.R.string.error_sync_failed, e.localizedMessage ?: "")
                }
                if (!isLocalOnly) {
                    addOrUpdateMemberDebounced(updatedMember)
                }
            }
        }
    }

    fun setGlobalBufferMinutes(minutes: Long) {
        val familyIdValue = familyId.value ?: return
        val previousMinutes = _globalBufferMinutes.value
        _globalBufferMinutes.value = minutes
        appSettings.setGlobalBufferMinutes(minutes)
        de.familienwecker.famwake.alarm.AlarmBackupPrefs.saveGlobalBufferMinutes(getApplication(), minutes)
        recalculateSchedule()

        if (appSettings.isLocalOnlyFamily.value) return

        scope.launch {
            try {
                auth.currentUser?.uid?.let { repository.setUserActionMeta(it, familyIdValue) }
                withTimeoutOrNull(4000L) {
                    repository.updateGlobalBufferMinutes(familyIdValue, minutes)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                    android.util.Log.e("FamilyViewModel", "setGlobalBufferMinutes failed: ${e.message}")
                }
                _globalBufferMinutes.value = previousMinutes
                appSettings.setGlobalBufferMinutes(previousMinutes)
                de.familienwecker.famwake.alarm.AlarmBackupPrefs.saveGlobalBufferMinutes(getApplication(), previousMinutes)
                recalculateSchedule()
                _errorMessage.value = UiText.StringResource(de.familienwecker.famwake.R.string.error_sync_failed, e.localizedMessage ?: "")
            }
        }
    }

    // ── Sync Job Management ───────────────────────────────────────────────────────────

    /** Stoppt die aktiven Firestore-Listener (members + syncStatus).
     *  Muss VOR destruktiven Cloud-Functions (deleteFamily) aufgerufen werden,
     *  da die Listener sonst PERMISSION_DENIED sehen und fälschlicherweise
     *  error_sync_failed setzen, bevor familyId=null sie cancelt. */
    internal fun stopSyncJobs() {
        membersJob?.cancel()
        membersJob = null
        syncStatusJob?.cancel()
        syncStatusJob = null
        familyDataJob?.cancel()
        familyDataJob = null
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    override fun onCleared() {
        super.onCleared()
        try {
            networkMonitor.stopMonitoring()
        } catch (e: Exception) {
            if (de.familienwecker.famwake.BuildConfig.DEBUG) Log.w("FamilyViewModel", "Failed to stop network monitoring", e)
        }
        membersJob?.cancel()
        syncStatusJob?.cancel()
        familyDataJob?.cancel()
        offlineDebounceJob?.cancel()
        scheduleJob?.cancel()
    }
}
