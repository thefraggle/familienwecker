package de.familienwecker.famwake.ui.viewmodel

import android.util.Log
import com.aptabase.Aptabase
import de.familienwecker.famwake.BuildConfig
import de.familienwecker.famwake.alarm.AlarmBackupPrefs
import de.familienwecker.famwake.R
import de.familienwecker.famwake.data.appErrorFromException
import de.familienwecker.famwake.data.toUiText
import de.familienwecker.famwake.model.DayProfile
import de.familienwecker.famwake.model.FamilyMember
import de.familienwecker.famwake.model.toJavaLocalTime
import de.familienwecker.famwake.ui.util.UiText
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlinx.datetime.toLocalDateTime

// ─── Member-Logik ─────────────────────────────────────────────────────────────

fun FamilyViewModel.addOrUpdateMember(member: FamilyMember) {
    checkOfflineAndHint()
    _errorMessage.value = null
    val currentFamilyId = familyId.value ?: return
    if (member.name.isBlank()) {
        if (de.familienwecker.famwake.BuildConfig.DEBUG) {
            android.util.Log.e("FamilyViewModel", "Abbruch: Member Name ist leer")
        }
        return
    }
    val isNewMember = _members.value.none { it.id == member.id }

    // Flag SYNCHRON setzen, bevor der Coroutine startet – verhindert den "Kein Profil"-Flash,
    // da Firestore-Listener schneller feuern können als der Coroutine-Scheduler.
    val willAutoClaim = isNewMember && myMemberId.value == null && member.claimedByUserId == null && auth.currentUser?.uid != null
    if (willAutoClaim) _isAutoClaimInProgress.value = true

    scope.launch {
        try {
            val finalMember = if (willAutoClaim) {
                val userId = auth.currentUser?.uid
                val userName = auth.currentUser?.displayName
                    ?: app.getString(de.familienwecker.famwake.R.string.settings_fallback_username)
                if (userId != null) {
                    member.copy(
                        claimedByUserId = userId,
                        claimedByUserName = userName,
                        claimedByDeviceId = appSettings.deviceId
                    )
                } else member
            } else member

            val currentUid = auth.currentUser?.uid
            val todayStr = java.time.LocalDate.now().toString()

            // Eigenen Member's deviceAlarmEnabled immer mit lokalem Switch-State überschreiben,
            // damit die Edit-UI keinen stale null-Wert nach Firestore schreibt.
            val currentDao = Clock.System.todayIn(TimeZone.currentSystemDefault())
            val todayDow = currentDao.dayOfWeek.value
            val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).time

            val oldMember = _members.value.find { it.id == member.id }
            val shouldResetAwake = de.familienwecker.famwake.algorithm.NextAlarmCalculator.shouldResetAwakeToday(
                oldMember = oldMember,
                newMember = finalMember,
                todayDow = todayDow,
                currentTime = now
            )
            val isMyMember = finalMember.id == myMemberId.value || willAutoClaim
            if (shouldResetAwake && isMyMember) {
                appSettings.setAwakeToday(false)
            }

            val finalIsAwakeToday = if (shouldResetAwake) false else finalMember.isAwakeToday
            val finalLastResetDate = if (shouldResetAwake) todayStr else finalMember.lastResetDate
            val safeMember = if (finalMember.id == myMemberId.value) {
                finalMember.copy(
                    deviceAlarmEnabled = isAlarmEnabled.value,
                    isAwakeToday = finalIsAwakeToday,
                    lastResetDate = finalLastResetDate
                )
            } else {
                finalMember.copy(
                    isAwakeToday = finalIsAwakeToday,
                    lastResetDate = finalLastResetDate
                )
            }

            // Optimistisches lokales Update für sofortiges Feedback (Offline-First)
            val previousList = _members.value
            val currentList = previousList.toMutableList()
            val idx = currentList.indexOfFirst { it.id == safeMember.id }
            if (idx != -1) currentList[idx] = safeMember else currentList.add(safeMember)
            _members.value = currentList.toPersistentList()
            recalculateSchedule()

            memberRepository.upsertMember(safeMember)

            if (willAutoClaim && finalMember.claimedByUserId != null) {
                appSettings.setMyMemberId(finalMember.id)
                appSettings.setMyMemberName(finalMember.name)
                appSettings.setAlarmEnabled(true)
                showInfo(de.familienwecker.famwake.ui.util.UiText.StringResource(de.familienwecker.famwake.R.string.main_alarm_enabled_desc))
                if (de.familienwecker.famwake.BuildConfig.DEBUG) {
                    android.util.Log.i("FamilyViewModel", "Auto-Claim: ${finalMember.name} (${finalMember.id}) automatisch geclaimt")
                }
                _isAutoClaimInProgress.value = false
            } else if (isNewMember) {
                Aptabase.instance.trackEvent("member_created")
            }

            if (appSettings.isLocalOnlyFamily.value) return@launch

            // Non-blocking: pushMeta in lokale FIFO-Queue einreihen, dann Member-Write mit kurzem Timeout abwarten
            if (currentUid != null) {
                launch {
                    try {
                        kotlinx.coroutines.withTimeoutOrNull(4000L) {
                            repository.setUserActionMeta(currentUid, currentFamilyId)
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) {}
                }
            }
            try {
                kotlinx.coroutines.withTimeoutOrNull(4000L) {
                    repository.addOrUpdateMember(currentFamilyId, safeMember, isNewMember = isNewMember)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Echter Serverfehler (z.B. PERMISSION_DENIED) → Rollback auf vorherigen Zustand
                _members.value = previousList
                if (willAutoClaim) {
                    appSettings.setMyMemberId(null)
                    appSettings.setMyMemberName(null)
                    appSettings.setAlarmEnabled(false)
                }
                if (oldMember != null) {
                    runCatching { memberRepository.upsertMember(oldMember) }
                } else {
                    runCatching { memberRepository.deleteMember(safeMember.id) }
                }
                recalculateSchedule()
                throw e
            }
        } catch (e: CancellationException) {
            _isAutoClaimInProgress.value = false
            throw e
        } catch (e: Exception) {
            _isAutoClaimInProgress.value = false
            if (BuildConfig.DEBUG) {
                Log.e("FamilyViewModel", "Fehler beim Speichern von Member ${member.id}: ${e.message}")
            }
            _errorMessage.value = appErrorFromException(e).toUiText()
        }
    }
}

/**
 * Schreibt ein Mitglied mit 2s Debounce nach Firebase.
 * Jedes Mitglied hat einen eigenen Debounce-Job – kein gegenseitiges Cancel (#4).
 */
internal fun FamilyViewModel.addOrUpdateMemberDebounced(member: FamilyMember, onComplete: (() -> Unit)? = null) {
    val currentFamilyId = familyId.value ?: return
    memberDebounceJobs[member.id]?.cancel()
    memberDebounceJobs[member.id] = scope.launch {
        delay(2000)
        try {
            // pushMeta wird NICHT mehr hier geschrieben – Caller müssen es
            // VORHER synchron setzen, damit die CF den Sender beim ersten
            // Member-Write bereits kennt (kein Self-Push).
            // Eigenen Member's deviceAlarmEnabled mit lokalem Switch-State absichern
            val safeMember = if (member.id == myMemberId.value) {
                member.copy(deviceAlarmEnabled = isAlarmEnabled.value)
            } else member
            memberRepository.upsertMember(safeMember)
            repository.addOrUpdateMember(currentFamilyId, safeMember)
            onComplete?.invoke()
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Debounce-Cancel: neuer Aufruf hat diesen Job abgelöst – kein Fehler
            throw e
        } catch (e: Exception) {
            // Debounced write failed – surface error so the user knows the change wasn't saved
            if (BuildConfig.DEBUG) {
                Log.e("FamilyViewModel", "addOrUpdateMemberDebounced failed for ${member.id}: ${e.message}")
            }
            _errorMessage.value = appErrorFromException(e).toUiText()
        } finally {
            memberDebounceJobs.remove(member.id)
        }
    }
}

fun FamilyViewModel.removeMember(id: String) {
    // M8: Offline-Guard – Löschen ist destruktiv und darf nicht offline gepuffert werden,
    // da der lokale Zustand sonst inkonsistent mit Firestore wird.
    if (_isOffline.value) {
        _errorMessage.value = UiText.StringResource(R.string.error_offline)
        return
    }
    val currentFamilyId = familyId.value ?: return
    alarmScheduler.cancelWakeUp(id)
    Aptabase.instance.trackEvent("member_deleted")
    val wasMyMember = myMemberId.value == id
    scope.launch {
        auth.currentUser?.uid?.let { repository.setUserActionMeta(it, currentFamilyId) }
        val result = repository.removeMember(currentFamilyId, id)
        if (result.isSuccess) {
            memberRepository.deleteMember(id)
            // Eigenes Profil erst NACH erfolgreicher Firestore-Löschung zurücksetzen,
            // damit der lokale State bei einem Netzwerkfehler nicht inkonsistent wird.
            if (wasMyMember) {
                setMyMemberId(null)
            }
        } else {
            _errorMessage.value = UiText.StringResource(R.string.error_delete_member, result.exceptionOrNull()?.localizedMessage ?: app.getString(R.string.add_member_unknown))
        }
    }
}

fun FamilyViewModel.setMyMemberId(id: String?, force: Boolean = false, onComplete: (Boolean) -> Unit = {}) {
    val currentFamilyId = familyId.value ?: return
    val currentMyMemberId = myMemberId.value
    val userId = auth.currentUser?.uid ?: return
    val userName = auth.currentUser?.displayName
        ?: app.getString(R.string.settings_fallback_username)

    if (_isOffline.value) {
        onComplete(false)
        return
    }

    scope.launch {
        _isAutoClaimInProgress.value = true
        try {
            if (currentMyMemberId != null && currentMyMemberId != id) {
                repository.unclaimMember(currentFamilyId, currentMyMemberId, userId, appSettings.deviceId)
            }
            if (id != null) {
                val fallbackMember = _members.value.find { it.id == id }
                val success = repository.claimMember(currentFamilyId, id, userId, userName, appSettings.deviceId, force, fallbackMember)
                if (success) {
                    // Sofortiges lokales Update in Room, um Race-Conditions mit langsamen Snapshots zu verhindern.
                    val currentMember = _members.value.find { it.id == id }
                    if (currentMember != null) {
                        val updatedMember = currentMember.copy(
                            claimedByDeviceId = appSettings.deviceId,
                            claimedByUserId = userId,
                            claimedByUserName = userName,
                            deviceAlarmEnabled = true,
                            isPaused = false
                        )
                        memberRepository.upsertMember(updatedMember)
                    }

                    appSettings.setMyMemberId(id)
                    val memberName = currentMember?.name ?: _members.value.find { it.id == id }?.name
                    appSettings.setMyMemberName(memberName)
                    appSettings.setAlarmEnabled(true)
                    Aptabase.instance.trackEvent("member_claimed", mapOf("offline" to false))
                    onComplete(true)
                } else {
                    onComplete(false)
                }
            } else {
                appSettings.setMyMemberId(null)
                appSettings.setMyMemberName(null)
                appSettings.setAlarmEnabled(false)
                onComplete(true)
            }
        } finally {
            // Ein minimaler Delay, falls Flow-Emissions sich überschneiden.
            kotlinx.coroutines.delay(500)
            _isAutoClaimInProgress.value = false
        }
    }
}

fun FamilyViewModel.togglePauseMember(memberId: String) {
    val member = _members.value.find { it.id == memberId } ?: return
    // Nur unclaimed Member dürfen pausiert werden.
    // Geclaimte Member (auch das eigene Profil) sind nicht pausierbar.
    if (member.claimedByUserId != null) return
    val currentFamilyId = familyId.value ?: return
    val newPausedState = !member.isPaused
    val updatedMember = member.copy(isPaused = newPausedState)
    _pendingPauseIds.value = _pendingPauseIds.value + memberId
    
    // Optimistisches lokales Update (Offline-First)
    val previousList = _members.value
    val currentList = previousList.toMutableList()
    val idx = currentList.indexOfFirst { it.id == memberId }
    if (idx != -1) currentList[idx] = updatedMember
    _members.value = currentList.toPersistentList()
    recalculateSchedule()

    Aptabase.instance.trackEvent(if (newPausedState) "member_paused" else "member_resumed")
    scope.launch {
        try {
            memberRepository.upsertMember(updatedMember)
            if (appSettings.isLocalOnlyFamily.value) return@launch

            val currentUid = auth.currentUser?.uid
            if (currentUid != null) {
                launch {
                    try {
                        kotlinx.coroutines.withTimeoutOrNull(4000L) {
                            repository.setUserActionMeta(currentUid, currentFamilyId)
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) {}
                }
            }
            kotlinx.coroutines.withTimeoutOrNull(4000L) {
                repository.updateMemberPauseState(currentFamilyId, memberId, newPausedState)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.e("FamilyViewModel", "togglePauseMember failed for $memberId: ${e.message}")
            }
            // Rollback bei echtem Server-/Schreibfehler
            _members.value = previousList
            runCatching { memberRepository.upsertMember(member) }
            recalculateSchedule()
            _errorMessage.value = appErrorFromException(e).toUiText()
        } finally {
            _pendingPauseIds.value = _pendingPauseIds.value - memberId
        }
    }
}

fun FamilyViewModel.toggleAwakeMember(memberId: String) {
    if (memberId != myMemberId.value) return
    val member = _members.value.find { it.id == memberId } ?: return
    // O3: Offline-Hinweis – lokale Änderung wird gespeichert, nach Reconnect sync'd
    checkOfflineAndHint()
    val newAwakeState = !isAwakeTodayLocal.value

    appSettings.setAwakeToday(newAwakeState)
    Aptabase.instance.trackEvent(if (newAwakeState) "awake_marked" else "awake_reset")
    val todayStr = java.time.LocalDate.now().toString()
    val updatedMember = member.copy(
        isAwakeToday = newAwakeState,
        lastResetDate = if (newAwakeState || member.lastResetDate.isEmpty()) todayStr else member.lastResetDate,
        snoozeUntil = if (newAwakeState) null else member.snoozeUntil,
        snoozeCount = if (newAwakeState) 0 else member.snoozeCount
    )
    val currentList = _members.value.toMutableList()
    val idx = currentList.indexOfFirst { it.id == memberId }
    if (idx != -1) {
        currentList[idx] = updatedMember
        _members.value = currentList.toPersistentList()
    }
    // pushMeta VOR dem debounced Member-Write, damit die CF den Sender erkennt
    val currentFamilyId = familyId.value
    val currentUid = auth.currentUser?.uid
    if (currentFamilyId != null && !appSettings.isLocalOnlyFamily.value) {
        if (currentUid != null) {
            scope.launch {
                try {
                    kotlinx.coroutines.withTimeoutOrNull(4000L) {
                        repository.setUserActionMeta(currentUid, currentFamilyId)
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {}
            }
        }
        memberDebounceJobs[member.id]?.cancel()
        memberDebounceJobs[member.id] = scope.launch {
            delay(2000)
            try {
                // Gezieltes Update nur für koordinative Felder – verhindert, dass ein volles .set()
                // serverseitige Felder wie systemResetAt löscht und Rules verletzt.
                kotlinx.coroutines.withTimeoutOrNull(4000L) {
                    repository.updateMembersBatch(currentFamilyId, listOf(updatedMember))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (BuildConfig.DEBUG) {
                    Log.e("FamilyViewModel", "toggleAwakeMember sync failed for ${member.id}: ${e.message}")
                }
                _errorMessage.value = appErrorFromException(e).toUiText()
            } finally {
                memberDebounceJobs.remove(member.id)
            }
        }
    }

    if (newAwakeState) {
        appSettings.setSnoozeUntil(null)
        appSettings.setSnoozeCount(0)
        AlarmBackupPrefs.clearSnooze(app)
        alarmScheduler.cancelWakeUp(memberId, isSnooze = true)
        cancelAlarmForCurrentUser()
        lastScheduledAlarmMillis = null
    }
    recalculateSchedule()
}

fun FamilyViewModel.moveMemberOrder(fromIndex: Int, toIndex: Int, wholeWeek: Boolean = false) {
    val sched = _schedule.value ?: return
    val targetDate = sched.targetDate ?: Clock.System.todayIn(TimeZone.currentSystemDefault())
    val dayOfWeek = selectedDayOfWeek.value ?: targetDate.dayOfWeek.value
    
    val visibleIds = sched.memberSchedules.map { it.member.id }
    if (fromIndex !in visibleIds.indices || toIndex !in visibleIds.indices) return
    val targetIds = visibleIds.toMutableList()
    val movedId = targetIds.removeAt(fromIndex)
    targetIds.add(toIndex, movedId)
    
    val updatedMembers = _members.value.map { m ->
        val indexInTarget = targetIds.indexOf(m.id)
        if (indexInTarget != -1) {
            if (wholeWeek) {
                // L7: Warnung wenn tagesspezifische Reihenfolge-Unterschiede verloren gehen
                val currentProfiles = m.dayProfiles ?: emptyMap()
                val daySpecificOrders = currentProfiles.values.mapNotNull { it.sequenceOrder }.toSet()
                if (daySpecificOrders.size > 1) {
                    _errorMessage.value = UiText.StringResource(R.string.warning_whole_week_reorder)
                }
                val updatedProfiles = currentProfiles.mapValues { (_, profile) ->
                    profile.copy(sequenceOrder = null)
                }
                m.copy(
                    sequenceOrder = indexInTarget,
                    dayProfiles = updatedProfiles
                )
            } else {
                val currentProfiles = m.dayProfiles ?: emptyMap()
                val profile = currentProfiles[dayOfWeek] ?: de.familienwecker.famwake.model.DayProfile(
                    isActive = !m.isPaused,
                    earliestWakeUp = m.earliestWakeUp,
                    latestWakeUp = m.latestWakeUp,
                    bathroomDurationMinutes = m.bathroomDurationMinutes,
                    wantsBreakfast = m.wantsBreakfast,
                    leaveHomeTime = m.leaveHomeTime,
                    breakfastDurationMinutes = m.breakfastDurationMinutes,
                    isSimpleMode = m.isSimpleMode
                )
                val updatedProfile = profile.copy(sequenceOrder = indexInTarget)
                m.copy(dayProfiles = currentProfiles + (dayOfWeek to updatedProfile))
            }
        } else {
            m
        }
    }
    _members.value = updatedMembers.toPersistentList()
    recalculateSchedule()
}

fun FamilyViewModel.saveMemberOrder() {
    checkOfflineAndHint()
    val currentFamilyId = familyId.value ?: return
    val sched = _schedule.value ?: return
    val targetDate = sched.targetDate ?: Clock.System.todayIn(TimeZone.currentSystemDefault())
    val dayOfWeek = selectedDayOfWeek.value ?: targetDate.dayOfWeek.value
    
    val currentUid = auth.currentUser?.uid
    
    scope.launch {
        try {
            val snapshot = _members.value
            snapshot.forEach { m ->
                memberRepository.upsertMember(m)
            }
            if (appSettings.isLocalOnlyFamily.value) return@launch

            if (currentUid != null) {
                launch {
                    try {
                        kotlinx.coroutines.withTimeoutOrNull(4000L) {
                            repository.setReorderMeta(currentUid, currentFamilyId)
                            repository.setUserActionMeta(currentUid, currentFamilyId)
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) {}
                }
            }
            kotlinx.coroutines.withTimeoutOrNull(4000L) {
                repository.updateMemberOrderAndProfiles(currentFamilyId, snapshot)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.e("FamilyViewModel", "saveMemberOrder failed: ${e.message}")
            }
            _errorMessage.value = appErrorFromException(e).toUiText()
        }
    }
}

/**
 * Prüft, ob das tägliche Reset-Datum für jeden Member abgelaufen ist und setzt
 * isAwakeToday / isPaused zurück. Schreibt Änderungen als Batch nach Firestore.
 */
internal fun FamilyViewModel.checkAndResetMembers(members: List<FamilyMember>): List<FamilyMember> {
    val todayDate = java.time.LocalDate.now()
    val today = todayDate.toString()
    val todayDow = todayDate.dayOfWeek.value
    val now = java.time.LocalTime.now()
    val nowMinutes = now.hour * 60 + now.minute
    val toUpdate = mutableListOf<FamilyMember>()

    val result = members.map { member ->
        val effectiveLatest = (member.dayProfiles?.get(todayDow)?.latestWakeUp ?: member.latestWakeUp).toJavaLocalTime()
        val latestMinutes = effectiveLatest.hour * 60 + effectiveLatest.minute
        // Mitternachts-sichere Schwelle (max 23:59), verhindert Wraparound bei latestWakeUp >= 22:00
        val thresholdMinutes = minOf(23 * 60 + 59, latestMinutes + 120)
        val isPastTodayThreshold = nowMinutes >= thresholdMinutes
        // Falls lastResetDate auf einem Vortag steht oder bei einem neuen Mitglied leer blieb,
        // am neuen Morgen vor dem Weckfenster sauber zurücksetzen.
        val isOwnFreshAwake = member.id == myMemberId.value && appSettings.isAwakeTodayEffective()
        val isStaleFromPreviousDay = (
            (member.lastResetDate.isNotEmpty() && member.lastResetDate < today) ||
            (member.lastResetDate.isEmpty() && member.isAwakeToday && !isOwnFreshAwake)
        ) && nowMinutes < latestMinutes
        val needsReset = (member.lastResetDate != today) && (isPastTodayThreshold || isStaleFromPreviousDay)

        if (needsReset) {
            val isUnclaimed = member.claimedByUserId == null
            val newIsPaused = if (isUnclaimed) false else member.isPaused
            // Snooze-State zurücksetzen: neuer Tag = neue Snooze-Kontingente
            val updated = member.copy(
                isPaused = newIsPaused,
                isAwakeToday = false,
                lastResetDate = today,
                snoozeUntil = null,
                snoozeCount = 0
            )
            AlarmBackupPrefs.clearSnooze(app, member.id)
            if (member.id == myMemberId.value) {
                appSettings.setAwakeToday(false)
                appSettings.setSnoozeUntil(null)
                appSettings.setSnoozeCount(0)
            }
            toUpdate.add(updated)
            updated
        } else {
            member
        }
    }

    val familyIdVal = familyId.value
    if (toUpdate.isNotEmpty()) {
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                toUpdate.forEach { memberRepository.upsertMember(it) }
                if (familyIdVal != null && !appSettings.isLocalOnlyFamily.value) {
                    repository.updateMembersBatch(familyIdVal, toUpdate)
                }
            } catch (e: Exception) {
                if (BuildConfig.DEBUG) {
                    Log.e("FamilyViewModel", "Failed to reset member status batch: ${e.message}")
                }
                _errorMessage.value = appErrorFromException(e).toUiText()
            }
        }
    }
    return result
}

/**
 * Admin-Hilfsfunktion: Löscht ALLE Member, legt "Daniel" an, claimt ihn und setzt 2-Min-Weckzeit.
 */
fun FamilyViewModel.setupTestAlarmAndMembers(onStatus: (String) -> Unit) {
    if (!de.familienwecker.famwake.BuildConfig.DEBUG) return
    val currentFamilyId = familyId.value ?: run { onStatus("Fehler: keine FamilyId"); return }
    val userId = auth.currentUser?.uid ?: run { onStatus("Fehler: nicht eingeloggt"); return }
    val userName = auth.currentUser?.displayName ?: "Test User"

    scope.launch {
        val members = _members.value
        members.forEach { m ->
            alarmScheduler.cancelWakeUp(m.id)
            repository.removeMember(currentFamilyId, m.id)
            memberRepository.deleteMember(m.id)
        }

        val newId = java.util.UUID.randomUUID().toString()
        val newMember = FamilyMember(
            id = newId,
            name = userName,
            earliestWakeUp = kotlinx.datetime.LocalTime(6, 0),
            latestWakeUp = kotlinx.datetime.LocalTime(7, 0),
            bathroomDurationMinutes = 10L,
            wantsBreakfast = false,
            isPaused = false,
            claimedByUserId = userId,
            claimedByUserName = userName,
            claimedByDeviceId = appSettings.deviceId,
            sequenceOrder = 0,
            createdAt = System.currentTimeMillis()
        )
        repository.addOrUpdateMember(currentFamilyId, newMember)
        appSettings.setMyMemberId(newId)
        appSettings.setMyMemberName(userName)

        delay(500)
        setDebugAlarmIn5Minutes()
        onStatus("Reset & Test User angelegt")
    }
}

fun FamilyViewModel.triggerMemberReset() {
    val currentMembers = _members.value
    if (currentMembers.isNotEmpty()) {
        val checkedMembers = checkAndResetMembers(currentMembers)
        if (checkedMembers != currentMembers) {
            _members.value = checkedMembers.toPersistentList()
            recalculateSchedule()
        }
    }
}

/**
 * Validiert ein DayProfile auf sinnvolle Zeitkombinationen.
 * Gibt eine Liste von Fehlermeldungs-Ressourcen-IDs zurück (leer = gültig).
 */
fun validateDayProfile(profile: DayProfile): List<Int> {
    if (profile.isSimpleMode) return emptyList()
    val errors = mutableListOf<Int>()
    // 1. latestWakeUp muss NACH earliestWakeUp liegen
    if (profile.latestWakeUp < profile.earliestWakeUp) {
        errors.add(R.string.validation_latest_before_earliest)
    }
    // 2. leaveHomeTime muss NACH latestWakeUp + Baddauer liegen.
    //    Mitternachts-Wraparound: Wenn leaveTime numerisch VOR der Aufstehzeit liegt,
    //    wird sie als nächster Tag interpretiert (z.B. Wake 22:00, Leave 00:15 = nächster Tag).
    val effectiveLeaveTime = profile.leaveHomeTime?.toJavaLocalTime() ?: java.time.LocalTime.of(8, 0)
    val latestBathroomEnd = profile.latestWakeUp.toJavaLocalTime().plusMinutes(profile.bathroomDurationMinutes)
    val earliestWakeUpTime = profile.earliestWakeUp.toJavaLocalTime()

    var leaveMinutes = effectiveLeaveTime.hour * 60 + effectiveLeaveTime.minute
    val earliestMinutes = earliestWakeUpTime.hour * 60 + earliestWakeUpTime.minute
    val bathroomEndMinutes = latestBathroomEnd.hour * 60 + latestBathroomEnd.minute

    // Wenn die Leave-Zeit vor der frühesten Weckzeit liegt → nächster Tag
    if (leaveMinutes < earliestMinutes) {
        leaveMinutes += 24 * 60
    }
    // Auch bathroomEnd kann über Mitternacht gehen (z.B. 23:30 + 40min = 00:10)
    var adjustedBathroomEnd = bathroomEndMinutes
    if (adjustedBathroomEnd < earliestMinutes) {
        adjustedBathroomEnd += 24 * 60
    }

    if (leaveMinutes < adjustedBathroomEnd) {
        errors.add(R.string.validation_leave_too_early)
    }
    return errors
}
