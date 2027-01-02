package de.familienwecker.famwake.ui.viewmodel

import com.aptabase.Aptabase
import de.familienwecker.famwake.R
import de.familienwecker.famwake.data.AppError
import de.familienwecker.famwake.data.appErrorFromException
import de.familienwecker.famwake.data.toUiText
import de.familienwecker.famwake.ui.util.UiText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// ─── Family-Logik ─────────────────────────────────────────────────────────────

fun FamilyViewModel.createFamily(familyName: String, onComplete: (Boolean) -> Unit) {
    _errorMessage.value = null
    val uid = auth.currentUser?.uid
    if (uid == null) {
        _errorMessage.value = UiText.StringResource(R.string.error_not_logged_in)
        onComplete(false)
        return
    }
    if (familyName.isBlank()) {
        _errorMessage.value = UiText.StringResource(R.string.error_create_family, "")
        onComplete(false)
        return
    }
    scope.launch {
        if (isOffline.value) {
            // Offline-First: Familie lokal erstellen mit temporärer ID
            val tempFamilyId = java.util.UUID.randomUUID().toString()
            appSettings.setFamilyId(tempFamilyId)
            appSettings.setFamilyName(familyName)
            appSettings.setJoinCode(null) // Kein Join-Code ohne Cloud
            appSettings.setLocalOnlyFamily(true)
            _errorMessage.value = null
            Aptabase.instance.trackEvent("family_created", mapOf("offline" to true))
            onComplete(true)
            return@launch
        }
        if (isSyncBlocked.value) {
            _errorMessage.value = UiText.StringResource(R.string.error_sync_blocked_device)
            onComplete(false)
            return@launch
        }
        val result = repository.createFamily(familyName, uid)
        result.onSuccess { pair ->
            appSettings.setFamilyId(pair.first)
            appSettings.setJoinCode(pair.second)
            appSettings.setFamilyName(familyName)
            // Etwaige Race-Condition-Fehlermeldung aus dem Snapshot-Listener clearen.
            // Der familyId-Change startet sofort einen Listener, der u.U. scheitert weil
            // die Security Rules den frischen users/{uid}.familyId noch nicht sehen.
            _errorMessage.value = null
            // Tracking: Nutzer hat erfolgreich eine neue Familie angelegt
            Aptabase.instance.trackEvent("family_created", mapOf("offline" to false))
            onComplete(true)
        }.onFailure { error ->
            when (appErrorFromException(error)) {
                is AppError.CodeGenerationFailed ->
                    _errorMessage.value = AppError.CodeGenerationFailed.toUiText()
                is AppError.TooManyRequests ->
                    _errorMessage.value = UiText.StringResource(R.string.error_create_family_rate_limit)
                else ->
                    _errorMessage.value = UiText.StringResource(R.string.error_create_family, error.localizedMessage ?: "")
            }
            onComplete(false)
        }
    }
}

fun FamilyViewModel.joinFamily(code: String, onComplete: (Boolean) -> Unit) {
    _errorMessage.value = null
    if (code.equals(joinCode.value, ignoreCase = true)) { onComplete(true); return }
    if (code.length != 6) {
        _errorMessage.value = UiText.StringResource(R.string.error_invalid_code, code)
        onComplete(false)
        return
    }
    scope.launch {
        _isJoiningFamily.value = true
        if (isOffline.value) {
            _errorMessage.value = UiText.StringResource(R.string.error_sync_failed, getApplication<android.app.Application>().getString(R.string.error_offline))
            _isJoiningFamily.value = false
            onComplete(false)
            return@launch
        }
        if (isSyncBlocked.value) {
            _errorMessage.value = UiText.StringResource(R.string.error_sync_blocked_device)
            _isJoiningFamily.value = false
            onComplete(false)
            return@launch
        }
        val result = repository.joinFamilyByCode(code)
        result.onSuccess { pair ->
            val fetchedName = repository.getFamilyName(pair.first)
            appSettings.setFamilyId(pair.first)
            appSettings.setJoinCode(pair.second)
            appSettings.setFamilyName(fetchedName)
            if (_pendingJoinCode.value == code) _pendingJoinCode.value = null
            _isJoiningFamily.value = false
            // Tracking: Nutzer ist erfolgreich einer bestehenden Familie beigetreten
            Aptabase.instance.trackEvent("family_joined")
            onComplete(true)
        }.onFailure { error ->
            when (appErrorFromException(error)) {
                is AppError.FamilyNotFound ->
                    _errorMessage.value = AppError.FamilyNotFound.toUiText()
                is AppError.TooManyRequests ->
                    _errorMessage.value = UiText.StringResource(R.string.error_join_family_rate_limit)
                else ->
                    _errorMessage.value = UiText.StringResource(R.string.error_invalid_code, code)
            }
            _pendingJoinCode.value = null
            _isJoiningFamily.value = false
            onComplete(false)
        }
    }
}

fun FamilyViewModel.setPendingJoinCode(code: String?) {
    if (code != null && code.equals(joinCode.value, ignoreCase = true)) {
        _pendingJoinCode.value = null
        return
    }
    _pendingJoinCode.value = code
}

fun FamilyViewModel.clearPendingJoinCode() {
    _pendingJoinCode.value = null
    _errorMessage.value = null
}

fun FamilyViewModel.setPendingPlanImport(plan: de.familienwecker.famwake.model.ImportedPlan?) {
    _pendingPlanImport.value = plan
}

fun FamilyViewModel.clearPendingPlanImport() {
    _pendingPlanImport.value = null
}

fun FamilyViewModel.importWebPlan(
    familyName: String,
    plan: de.familienwecker.famwake.model.ImportedPlan,
    claimIndex: Int?,
    onComplete: (Boolean) -> Unit
) {
    _errorMessage.value = null
    val uid = auth.currentUser?.uid
    if (uid == null) {
        _errorMessage.value = UiText.StringResource(R.string.error_not_logged_in)
        onComplete(false)
        return
    }
    val cleanName = familyName.trim()
    if (cleanName.isEmpty()) {
        _errorMessage.value = UiText.StringResource(R.string.error_create_family, "")
        onComplete(false)
        return
    }

    scope.launch {
        try {
            val isOfflineNow = isOffline.value
            val targetFamilyId: String
            if (isOfflineNow) {
                targetFamilyId = java.util.UUID.randomUUID().toString()
                appSettings.setFamilyId(targetFamilyId)
                appSettings.setFamilyName(cleanName)
                appSettings.setJoinCode(null)
                appSettings.setLocalOnlyFamily(true)
            } else {
                if (isSyncBlocked.value) {
                    _errorMessage.value = UiText.StringResource(R.string.error_sync_blocked_device)
                    onComplete(false)
                    return@launch
                }
                val createRes = repository.createFamily(cleanName, uid)
                val pair = createRes.getOrElse { error ->
                    when (appErrorFromException(error)) {
                        is AppError.CodeGenerationFailed -> _errorMessage.value = AppError.CodeGenerationFailed.toUiText()
                        is AppError.TooManyRequests -> _errorMessage.value = UiText.StringResource(R.string.error_create_family_rate_limit)
                        else -> _errorMessage.value = UiText.StringResource(R.string.error_create_family, error.localizedMessage ?: "")
                    }
                    onComplete(false)
                    return@launch
                }
                targetFamilyId = pair.first
                appSettings.setFamilyId(targetFamilyId)
                appSettings.setJoinCode(pair.second)
                appSettings.setFamilyName(cleanName)
                appSettings.setLocalOnlyFamily(false)
            }

            val buf = plan.globalBufferMinutes.toLong()
            _globalBufferMinutes.value = buf
            appSettings.setGlobalBufferMinutes(buf)
            de.familienwecker.famwake.alarm.AlarmBackupPrefs.saveGlobalBufferMinutes(getApplication(), buf)
            if (!isOfflineNow) {
                runCatching { repository.updateGlobalBufferMinutes(targetFamilyId, buf) }
            }

            val claimUserName = auth.currentUser?.displayName
                ?: getApplication<android.app.Application>().getString(R.string.settings_fallback_username)
            val baseMembers = plan.toFamilyMembers { java.util.UUID.randomUUID().toString() }
            val nowMs = System.currentTimeMillis()
            val finalMembers = baseMembers.mapIndexed { idx, member ->
                if (claimIndex == idx) {
                    member.copy(
                        claimedByUserId = uid,
                        claimedByUserName = claimUserName,
                        claimedByDeviceId = appSettings.deviceId,
                        deviceAlarmEnabled = true,
                        createdAt = nowMs + idx,
                        lastUpdatedAt = nowMs + idx
                    )
                } else {
                    member.copy(createdAt = nowMs + idx, lastUpdatedAt = nowMs + idx)
                }
            }

            memberRepository.cacheMembers(finalMembers)
            if (!isOfflineNow) {
                for (member in finalMembers) {
                    repository.addOrUpdateMember(targetFamilyId, member)
                }
            }

            if (claimIndex != null && claimIndex in finalMembers.indices) {
                val claimed = finalMembers[claimIndex]
                appSettings.setMyMemberId(claimed.id)
                appSettings.setMyMemberName(claimed.name)
            }
            appSettings.setOnboardingCompleted(true)
            _pendingPlanImport.value = null
            _errorMessage.value = null
            recalculateSchedule()
            Aptabase.instance.trackEvent("web_plan_imported", mapOf("members" to finalMembers.size, "offline" to isOfflineNow))
            onComplete(true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            _errorMessage.value = UiText.StringResource(R.string.error_create_family, e.localizedMessage ?: "")
            onComplete(false)
        }
    }
}

fun FamilyViewModel.handlePendingJoin(onComplete: (Boolean) -> Unit) {
    val code = _pendingJoinCode.value ?: return
    if (code.equals(joinCode.value, ignoreCase = true)) {
        _pendingJoinCode.value = null
        onComplete(true)
        return
    }
    joinFamily(code) { success ->
        _pendingJoinCode.value = null
        onComplete(success)
    }
}

fun FamilyViewModel.leaveAndJoinPendingCode(onComplete: (Boolean) -> Unit) {
    val code = _pendingJoinCode.value ?: return
    if (code.equals(joinCode.value, ignoreCase = true)) {
        _pendingJoinCode.value = null
        onComplete(false)
        return
    }
    scope.launch {
        _isSyncing.value = true
        _isJoiningFamily.value = true
        try {
            if (isOffline.value) {
                _errorMessage.value = UiText.StringResource(R.string.error_sync_failed, getApplication<android.app.Application>().getString(R.string.error_offline))
                _pendingJoinCode.value = null
                onComplete(false)
                return@launch
            }
            // Snapshot-Listener VOR dem Join stoppen – joinFamilyByCode ändert
            // users/{uid}.familyId serverseitig auf die neue Familie, wodurch die
            // Security Rules den alten Listener mit PERMISSION_DENIED abweisen.
            stopSyncJobs()
            val result = repository.joinFamilyByCode(code)
            result.onSuccess { pair ->
                cancelAlarmForCurrentUser()
                val fetchedName = repository.getFamilyName(pair.first)
                _pendingJoinCode.value = null
                _errorMessage.value = null
                appSettings.setFamilyId(pair.first)
                appSettings.setJoinCode(pair.second)
                appSettings.setFamilyName(fetchedName)
                appSettings.setMyMemberId(null)
                appSettings.setMyMemberName(null)
                // Alarm deaktivieren: kein Member mehr geclaimt – Switch würde sonst ON zeigen
                // obwohl kein Alarm gesetzt werden kann (myMemberId == null).
                appSettings.setAlarmEnabled(false)
                onComplete(true)
            }.onFailure { error ->
                when (appErrorFromException(error)) {
                    is AppError.FamilyNotFound ->
                        _errorMessage.value = AppError.FamilyNotFound.toUiText()
                    is AppError.TooManyRequests ->
                        _errorMessage.value = UiText.StringResource(R.string.error_join_family_rate_limit)
                    else ->
                        _errorMessage.value = UiText.StringResource(R.string.error_invalid_code, error.localizedMessage ?: getApplication<android.app.Application>().getString(R.string.add_member_unknown))
                }
                _pendingJoinCode.value = null
                onComplete(false)
            }
        } catch (e: Exception) {
            _errorMessage.value = UiText.StringResource(R.string.error_system, e.localizedMessage ?: getApplication<android.app.Application>().getString(R.string.add_member_unknown))
            _pendingJoinCode.value = null
            onComplete(false)
        } finally {
            _isSyncing.value = false
            // Ensure loader is always reset – even on unexpected exceptions
            _isJoiningFamily.value = false
        }
    }
}

fun FamilyViewModel.leaveFamily(onComplete: (Boolean) -> Unit = {}) {
    checkOfflineAndHint()
    _errorMessage.value = null
    val uid = auth.currentUser?.uid ?: return
    val currentFamilyId = familyId.value
    val currentMemberId = myMemberId.value
    cancelAlarmForCurrentUser()
    scope.launch {
        _isSyncing.value = true
        // Leaving requires a Cloud Function call – not possible while offline
        if (isOffline.value) {
            _errorMessage.value = UiText.StringResource(R.string.error_sync_failed, getApplication<android.app.Application>().getString(R.string.error_offline))
            _isSyncing.value = false
            onComplete(false)
            return@launch
        }
        try {
            // Snapshot-Listener VOR dem Leave stoppen – die Cloud Function entfernt
            // den User serverseitig, was PERMISSION_DENIED im Listener auslöst.
            stopSyncJobs()
            val result = if (currentFamilyId != null) {
                repository.leaveFamilyBatch(uid, currentFamilyId, currentMemberId)
            } else {
                Result.success(Unit)
            }
            if (result.isSuccess) {
                appSettings.setFamilyId(null)
                appSettings.setJoinCode(null)
                appSettings.setFamilyName(null)
                appSettings.setMyMemberId(null)
                appSettings.setMyMemberName(null)
                // Etwaige Race-Condition-Fehlermeldung clearen
                _errorMessage.value = null
                Aptabase.instance.trackEvent("family_left")
                onComplete(true)
            } else {
                val errorMsg = result.exceptionOrNull()?.message ?: ""
                // Server sagt: User gehört nicht (mehr) zur Familie → lokal aufräumen
                val isGone = errorMsg.contains("NOT_A_MEMBER", ignoreCase = true)
                        || errorMsg.contains("PERMISSION", ignoreCase = true)
                        || errorMsg.contains("NOT_FOUND", ignoreCase = true)
                if (isGone) {
                    appSettings.setFamilyId(null)
                    appSettings.setJoinCode(null)
                    appSettings.setFamilyName(null)
                    appSettings.setMyMemberId(null)
                    appSettings.setMyMemberName(null)
                    _errorMessage.value = null
                    onComplete(true)
                } else {
                    _errorMessage.value = UiText.StringResource(R.string.error_sync_failed, errorMsg)
                    onComplete(false)
                }
            }
        } catch (e: Exception) {
            _errorMessage.value = UiText.StringResource(R.string.error_system, e.localizedMessage ?: getApplication<android.app.Application>().getString(R.string.add_member_unknown))
            onComplete(false)
        } finally {
            _isSyncing.value = false
        }
    }
}

fun FamilyViewModel.deleteFamily(onComplete: (Boolean) -> Unit) {
    _errorMessage.value = null
    val currentFamilyId = familyId.value ?: return
    scope.launch {
        if (isOffline.value) {
            _errorMessage.value = UiText.StringResource(R.string.error_sync_failed,
                getApplication<android.app.Application>().getString(R.string.error_offline))
            onComplete(false)
            return@launch
        }
        val uid = auth.currentUser?.uid ?: return@launch
        // Snapshot-Listener VOR dem Delete stoppen – sonst crashen sie mit PERMISSION_DENIED
        // sobald die Cloud Function die Docs löscht und die Error-Message wird gesetzt
        // bevor familyId=null den Job cancelt (Race Condition).
        stopSyncJobs()
        val result = repository.deleteFamily(currentFamilyId, uid)
        if (result.isSuccess) {
            appSettings.setFamilyId(null)
            appSettings.setJoinCode(null)
            appSettings.setFamilyName(null)
            appSettings.setMyMemberId(null)
            appSettings.setMyMemberName(null)
            // Etwaige Race-Condition-Fehlermeldung aus dem Listener clearen
            _errorMessage.value = null
            Aptabase.instance.trackEvent("family_deleted")
            onComplete(true)
        } else {
            _errorMessage.value = UiText.StringResource(R.string.error_delete_family, result.exceptionOrNull()?.localizedMessage ?: getApplication<android.app.Application>().getString(R.string.add_member_unknown))
            onComplete(false)
        }
    }
}

fun FamilyViewModel.refreshData() {
    val uid = auth.currentUser?.uid ?: return
    _isSyncing.value = true
    scope.launch {
        if (isOffline.value) {
            _isSyncing.value = false
            return@launch
        }
        try {
            val result = withTimeoutOrNull(3000) {
                repository.getUserFamily(uid, cachedJoinCode = appSettings.joinCode.value)
            }
            if (result == null) {
                _isSyncing.value = false
                return@launch
            }
            result.onSuccess { pair ->
                if (pair != null) {
                    appSettings.setFamilyId(pair.first)
                    appSettings.setJoinCode(pair.second)
                    val fetchedFamilyName = repository.getFamilyName(pair.first)
                    appSettings.setFamilyName(fetchedFamilyName)
                    val claimedMember = repository.getClaimedMember(pair.first, uid)
                    if (claimedMember != null && (claimedMember.claimedByDeviceId == appSettings.deviceId || claimedMember.claimedByDeviceId == null)) {
                        appSettings.setMyMemberId(claimedMember.id)
                        appSettings.setMyMemberName(claimedMember.name)
                    }
                } else {
                    if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                        android.util.Log.w("FamilyViewModel", "refreshData: getUserFamily returned null, keeping local state")
                    }
                }
            }
        } catch (e: Exception) {
            // Für neue Accounts ohne users/{uid}-Dokument ist ein Fehler hier kein echter Fehler.
            // Fehlermeldung nur anzeigen wenn User tatsächlich eine Familie hatte.
            if (appSettings.familyId.value != null) {
                _errorMessage.value = UiText.StringResource(R.string.error_sync_failed, e.localizedMessage ?: getApplication<android.app.Application>().getString(R.string.add_member_unknown))
            }
        } finally {
            _isSyncing.value = false
        }
    }
}

fun FamilyViewModel.triggerRefresh() {
    // StateFlow mit datumsgebundenem Wach-Status synchronisieren.
    // Nötig wenn der App-Prozess über Nacht im Hintergrund läuft:
    // der Flow-Wert könnte noch "true" sein, obwohl das Datum gewechselt hat.
    if (!appSettings.isAwakeTodayEffective()) {
        appSettings.setAwakeToday(false)
    }
    refreshData()
    triggerMemberReset()
    recalculateSchedule()
}

fun FamilyViewModel.logout() {
    _errorMessage.value = null
    // Tracking: Logout
    Aptabase.instance.trackEvent("auth_logout")
    stopSyncJobs()
    cancelAlarmForCurrentUser()
    de.familienwecker.famwake.alarm.AlarmBackupPrefs.clearAll(app)
    _members.value = kotlinx.collections.immutable.persistentListOf()
    _schedule.value = null
    _deviceSchedule.value = null
    _globalBufferMinutes.value = 0L
    _familyCreatorId.value = null
    appSettings.clearAll()
    scope.launch {
        de.familienwecker.famwake.FamWakeMessagingService.deleteTokenOnLogoutAsync()
        memberRepository.clearCache()
        auth.signOut()
    }
}

/**
 * Synchronisiert eine lokal erstellte Familie zur Cloud.
 * Wird automatisch getriggert wenn das Netzwerk zurückkehrt.
 */
fun FamilyViewModel.syncPendingFamily() {
    if (!appSettings.isLocalOnlyFamily.value) return
    if (_isSyncing.value) return
    val localFamilyId = familyId.value ?: return
    val name = familyName.value ?: return
    val uid = auth.currentUser?.uid ?: return
    if (isOffline.value) return

    scope.launch {
        if (_isSyncing.value) return@launch
        _isSyncing.value = true
        try {
            val currentMembers = _members.value.toList()
            val pendingVacation = appSettings.vacationUntil.value
            val pendingBuffer = _globalBufferMinutes.value
            val result = repository.syncLocalFamilyToCloud(localFamilyId, name, currentMembers, uid)
            result.onSuccess { (newFamilyId, joinCode) ->
                // Lokale IDs auf echte Cloud-IDs migrieren (Room-Sync übernimmt der neue Listener)
                appSettings.setFamilyId(newFamilyId)
                appSettings.setJoinCode(joinCode)
                appSettings.setLocalOnlyFamily(false)
                // Lokal gesetzten Urlaub & globalen Puffer in die neue Cloud-Familie übernehmen
                if (!pendingVacation.isNullOrBlank()) {
                    runCatching { repository.updateVacationUntil(newFamilyId, pendingVacation) }
                }
                if (pendingBuffer > 0L) {
                    runCatching { repository.updateGlobalBufferMinutes(newFamilyId, pendingBuffer) }
                }
                if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                    android.util.Log.d("FamilyViewModel", "Local family synced to cloud: $newFamilyId")
                }
            }.onFailure { error ->
                if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                    android.util.Log.e("FamilyViewModel", "syncPendingFamily failed: ${error.message}")
                }
                // Nicht kritisch – wird beim nächsten Online-Event erneut versucht
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                android.util.Log.e("FamilyViewModel", "syncPendingFamily exception: ${e.message}")
            }
        } finally {
            _isSyncing.value = false
        }
    }
}
