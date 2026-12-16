import Foundation
import UserNotifications

// MARK: - FamilyViewModel Alarm & Schedule Calculation Extension

extension FamilyViewModel {

    // MARK: - Schedule Calculation
    func recalculateSchedule() {
        let currentMyMemberId = self.myMemberId
        let rawMembers: [FamilyMember]
        if isAlarmEnabled {
            rawMembers = members.filter { $0.deviceAlarmEnabled != false }
        } else {
            rawMembers = members.filter { $0.id != currentMyMemberId && $0.deviceAlarmEnabled != false }
        }

        if rawMembers.isEmpty {
            schedule = nil
            deviceSchedule = nil
            if let myId = currentMyMemberId {
                AlarmService.shared.cancelWakeUp(memberId: myId)
            }
            return
        }

        let cal = Calendar.current
        let now = Date()
        let today = cal.startOfDay(for: now)
        guard let tomorrow = cal.date(byAdding: .day, value: 1, to: today) else { return }

        // 1. UI Target Date & Calculation
        let uiTargetDate: Date
        if let selectedDay = selectedDayOfWeek {
            let targetWeekday = selectedDay == 7 ? 1 : selectedDay + 1
            var checkDate = today
            while cal.component(.weekday, from: checkDate) != targetWeekday {
                guard let next = cal.date(byAdding: .day, value: 1, to: checkDate) else { break }
                checkDate = next
            }
            if cal.isDate(checkDate, inSameDayAs: today) {
                let todayMembers = rawMembers.map { resolveEffectiveMember($0, forDate: today) }
                let todayHasActive = todayMembers.contains { !$0.isPaused }
                if todayHasActive {
                    let todaySchedule = Scheduler().calculateIdealSchedule(members: todayMembers, globalBufferMinutes: globalBufferMinutes)
                    let latestAlarm = todaySchedule.memberSchedules.compactMap { date(from: $0.wakeUpTime, on: today) }.max()
                    if let latest = latestAlarm, now < latest {
                        uiTargetDate = today
                    } else {
                        uiTargetDate = cal.date(byAdding: .day, value: 7, to: today) ?? today
                    }
                } else {
                    uiTargetDate = cal.date(byAdding: .day, value: 7, to: today) ?? today
                }
            } else {
                uiTargetDate = checkDate
            }
        } else {
            let todayMembers = rawMembers.map { resolveEffectiveMember($0, forDate: today) }
            let todayHasActive = todayMembers.contains { !$0.isPaused }
            if todayHasActive {
                let todaySchedule = Scheduler().calculateIdealSchedule(members: todayMembers, globalBufferMinutes: globalBufferMinutes)
                let latestAlarm = todaySchedule.memberSchedules.compactMap { date(from: $0.wakeUpTime, on: today) }.max()
                if let latest = latestAlarm, now < latest {
                    uiTargetDate = today
                } else {
                    let tomorrowMembers = rawMembers.map { resolveEffectiveMember($0, forDate: tomorrow) }
                    let tomorrowHasActive = tomorrowMembers.contains { !$0.isPaused }
                    uiTargetDate = tomorrowHasActive ? tomorrow : today
                }
            } else {
                let tomorrowMembers = rawMembers.map { resolveEffectiveMember($0, forDate: tomorrow) }
                let tomorrowHasActive = tomorrowMembers.contains { !$0.isPaused }
                uiTargetDate = tomorrowHasActive ? tomorrow : today
            }
        }

        let effectiveUiMembers = rawMembers
            .map { resolveEffectiveMember($0, forDate: uiTargetDate) }
            .sorted {
                let dow = cal.component(.weekday, from: uiTargetDate) == 1 ? 7 : cal.component(.weekday, from: uiTargetDate) - 1
                let o1 = $0.dayProfiles?[dow]?.sequenceOrder ?? $0.sequenceOrder
                let o2 = $1.dayProfiles?[dow]?.sequenceOrder ?? $1.sequenceOrder
                if o1 != o2 { return o1 < o2 }
                let c1 = $0.createdAt ?? 0
                let c2 = $1.createdAt ?? 0
                if c1 != c2 { return c1 < c2 }
                return $0.id < $1.id
            }
        var uiResult = Scheduler().calculateIdealSchedule(members: effectiveUiMembers, globalBufferMinutes: globalBufferMinutes)
        uiResult.targetDate = uiTargetDate
        self.schedule = uiResult

        // 2. Alarm Target Date & Calculation
        let isAwakeToday = isAwakeTodayEffective()
        let searchStartDate: Date
        if isVacationActive, let vacStr = vacationUntil {
            let f = DateFormatter()
            f.calendar = Calendar(identifier: .gregorian)
            f.locale = Locale(identifier: "en_US_POSIX")
            f.dateFormat = "yyyy-MM-dd"
            if let vacEnd = f.date(from: vacStr),
               let firstDayAfterVac = cal.date(byAdding: .day, value: 1, to: cal.startOfDay(for: vacEnd)) {
                searchStartDate = max(today, firstDayAfterVac)
            } else {
                searchStartDate = today
            }
        } else {
            searchStartDate = isAwakeToday ? tomorrow : today
        }

        // Heutige berechnete Weckzeit für Grace-Period-Prüfung über Tageswechsel merken
        let todayDow = cal.component(.weekday, from: today) == 1 ? 7 : cal.component(.weekday, from: today) - 1
        let todayResolved = rawMembers
            .map { resolveEffectiveMember($0, forDate: today) }
            .sorted {
                let o1 = $0.dayProfiles?[todayDow]?.sequenceOrder ?? $0.sequenceOrder
                let o2 = $1.dayProfiles?[todayDow]?.sequenceOrder ?? $1.sequenceOrder
                if o1 != o2 { return o1 < o2 }
                let c1 = $0.createdAt ?? 0
                let c2 = $1.createdAt ?? 0
                if c1 != c2 { return c1 < c2 }
                return $0.id < $1.id
            }
        let todayScheduleForGrace = Scheduler().calculateIdealSchedule(members: todayResolved, globalBufferMinutes: globalBufferMinutes)
        let myTodayWakeUpDate: Date? = currentMyMemberId.flatMap { myId in
            todayScheduleForGrace.memberSchedules
                .first(where: { $0.member.id == myId })
                .flatMap { date(from: $0.wakeUpTime, on: today) }
        }

        let alarmTargetDate: Date
        var nextAlarmDate: Date? = nil

        for offset in 0..<7 {
            guard let candidate = cal.date(byAdding: .day, value: offset, to: searchStartDate) else { continue }
            let candidateWeekday = cal.component(.weekday, from: candidate)
            let checkIsoDow = candidateWeekday == 1 ? 7 : candidateWeekday - 1

            let dayHasActiveAlarms = rawMembers.contains { m in
                if let myId = currentMyMemberId, m.id == myId {
                    return !m.isPaused && (m.dayProfiles?[checkIsoDow]?.isActive ?? false)
                }
                return currentMyMemberId == nil && !m.isPaused && (m.dayProfiles?[checkIsoDow]?.isActive ?? false)
            }

            guard dayHasActiveAlarms else { continue }

            if cal.isDate(candidate, inSameDayAs: today) {
                if let myId = currentMyMemberId,
                   let mySched = todayScheduleForGrace.memberSchedules.first(where: { $0.member.id == myId }),
                   let myAlarmTime = date(from: mySched.wakeUpTime, on: candidate) {
                    if now < myAlarmTime {
                        nextAlarmDate = candidate
                        break
                    }
                } else if currentMyMemberId == nil {
                    let latestAlarm = todayScheduleForGrace.memberSchedules.compactMap { date(from: $0.wakeUpTime, on: candidate) }.max()
                    if let latest = latestAlarm, now < latest {
                        nextAlarmDate = candidate
                        break
                    }
                }
            } else {
                nextAlarmDate = candidate
                break
            }
        }

        if let validNext = nextAlarmDate {
            alarmTargetDate = validNext
        } else {
            alarmTargetDate = tomorrow
        }

        let alarmDow = cal.component(.weekday, from: alarmTargetDate) == 1 ? 7 : cal.component(.weekday, from: alarmTargetDate) - 1
        let effectiveAlarmMembers = rawMembers
            .map { resolveEffectiveMember($0, forDate: alarmTargetDate) }
            .sorted {
                let o1 = $0.dayProfiles?[alarmDow]?.sequenceOrder ?? $0.sequenceOrder
                let o2 = $1.dayProfiles?[alarmDow]?.sequenceOrder ?? $1.sequenceOrder
                if o1 != o2 { return o1 < o2 }
                let c1 = $0.createdAt ?? 0
                let c2 = $1.createdAt ?? 0
                if c1 != c2 { return c1 < c2 }
                return $0.id < $1.id
            }
        var alarmResult = Scheduler().calculateIdealSchedule(members: effectiveAlarmMembers, globalBufferMinutes: globalBufferMinutes)
        alarmResult.targetDate = alarmTargetDate
        self.deviceSchedule = alarmResult

        // Snooze-Shift-Notification nur gegen deviceSchedule (unabhängig vom Wochentags-Tab)
        if let myId = currentMyMemberId,
           let mySchedule = alarmResult.memberSchedules.first(where: { $0.member.id == myId }) {
            let newWakeUpDate = date(from: mySchedule.wakeUpTime, on: alarmTargetDate)
            if let oldTime = lastKnownWakeUpTime, let newTime = newWakeUpDate, oldTime != newTime {
                let someoneElseSnoozed = members.contains { member in
                    member.id != myId && (member.snoozeUntil ?? .distantPast) > now
                }
                if someoneElseSnoozed {
                    let snoozingMemberName = members.first { $0.id != myId && ($0.snoozeUntil ?? .distantPast) > now }?.name ?? L.s("default_someone")
                    let formatter = DateFormatter()
                    formatter.locale = LanguageManager.shared.currentLocale
                    formatter.timeStyle = .short
                    let timeStr = formatter.string(from: newTime)
                    sendSnoozeShiftNotification(name: snoozingMemberName, time: timeStr)
                }
            }
            lastKnownWakeUpTime = newWakeUpDate
        }

        #if DEBUG
        print("[Schedule] UI Date: \(uiTargetDate), Alarm Date: \(alarmTargetDate)")
        #endif

        applyAlarms(alarmResult, myTodayWakeUpDate: myTodayWakeUpDate)
    }

    func applyAlarms(_ schedule: FamilySchedule, myTodayWakeUpDate: Date? = nil) {
        guard isAlarmEnabled else {
            if let myId = myMemberId {
                AlarmService.shared.cancelWakeUp(memberId: myId)
            }
            return
        }

        let cal = Calendar.current
        let now = Date()
        let today = cal.startOfDay(for: now)
        guard let tomorrow = cal.date(byAdding: .day, value: 1, to: today) else { return }

        let targetDate: Date
        if let target = schedule.targetDate {
            targetDate = target
        } else if let myId = myMemberId,
                  let mySched = schedule.memberSchedules.first(where: { $0.member.id == myId }) {
            let wakeUpTime = mySched.wakeUpTime
            let todayAlarmDate = date(from: wakeUpTime, on: today) ?? now
            targetDate = now > todayAlarmDate ? tomorrow : today
        } else {
            targetDate = today
        }

        let isAwakeToday = isAwakeTodayEffective()
        if isAwakeToday && cal.isDate(targetDate, inSameDayAs: today) {
            if let myId = myMemberId {
                AlarmService.shared.cancelWakeUp(memberId: myId)
            }
            return
        }

        let dateFormatter = DateFormatter()
        dateFormatter.calendar = Calendar(identifier: .gregorian)
        dateFormatter.locale = Locale(identifier: "en_US_POSIX")
        dateFormatter.dateFormat = "yyyy-MM-dd"
        let targetDateStr = dateFormatter.string(from: targetDate)
        if let vacUntil = vacationUntil, !vacUntil.isEmpty, targetDateStr <= vacUntil {
            if let myId = myMemberId {
                AlarmService.shared.cancelWakeUp(memberId: myId)
            }
            return
        }

        if !isAwakeToday, let snoozeUntil = snoozeUntil, snoozeUntil > Date() {
            if let myId = myMemberId,
               let mySched = schedule.memberSchedules.first(where: { $0.member.id == myId }) {
                AlarmService.shared.scheduleWakeUp(
                    wakeUpTime: snoozeUntil,
                    memberId: myId,
                    memberName: mySched.member.name,
                    soundUri: alarmSoundUri,
                    isSnooze: true
                )
            }
            return
        }

        guard let currentMyMemberId = myMemberId else { return }

        // Schutz gegen Abwürgen eines gerade klingelnden Snooze-Alarms durch den 60s-Timer
        if let activeSnooze = SnoozeController.shared.activeSnoozeUntil ?? snoozeUntil,
           now.timeIntervalSince(activeSnooze) >= 0,
           now.timeIntervalSince(activeSnooze) <= 300,
           !isAwakeToday {
            return
        }

        // Grace-Period gegen die tatsächlich geplante heutige Weckzeit (vor NOT_FOUND-Cancel prüfen!)
        if !cal.isDate(targetDate, inSameDayAs: today) && !isAwakeToday {
            if let todayAlarm = myTodayWakeUpDate {
                let millisSince = now.timeIntervalSince(todayAlarm) * 1000
                if millisSince >= 0 && millisSince <= 300_000 { return }
            }
        }

        guard let memberSchedule = schedule.memberSchedules.first(where: { $0.member.id == currentMyMemberId }) else {
            AlarmService.shared.cancelWakeUp(memberId: currentMyMemberId)
            return
        }

        let wakeUpTime = memberSchedule.wakeUpTime

        let dayOfWeek = cal.component(.weekday, from: targetDate)
        let isoDow = dayOfWeek == 1 ? 7 : dayOfWeek - 1
        let dayProfile = memberSchedule.member.dayProfiles?[isoDow]

        if dayProfile?.isActive == false {
            AlarmService.shared.cancelWakeUp(memberId: currentMyMemberId)
            self.schedule = FamilySchedule(memberSchedules: [], breakfastTime: nil, isValid: true, scheduleMessage: .noActiveSchedule)
            return
        }

        guard let targetDateTime = date(from: wakeUpTime, on: targetDate) else { return }

        AlarmService.shared.scheduleWakeUp(
            wakeUpTime: targetDateTime,
            memberId: memberSchedule.member.id,
            memberName: memberSchedule.member.name,
            soundUri: alarmSoundUri,
            isSnooze: false,
            onPermissionDenied: { [weak self] in
                if ProcessInfo.processInfo.arguments.contains("-screenshotMode") {
                    return
                }
                self?.errorMessage = L.errorAlarmPermission
            },
            onError: { [weak self] _ in
                if ProcessInfo.processInfo.arguments.contains("-screenshotMode") {
                    return
                }
                if self?.errorMessage == nil {
                    self?.errorMessage = L.errorGeneric
                }
            },
            onSuccess: { [weak self] in
                if self?.errorMessage == L.errorAlarmPermission {
                    self?.errorMessage = nil
                }
            }
        )
    }

    func date(from comps: DateComponents, on date: Date) -> Date? {
        let cal = Calendar.current
        let startOfDay = cal.startOfDay(for: date)
        var targetComps = DateComponents()
        targetComps.hour = comps.hour ?? 0
        targetComps.minute = comps.minute ?? 0
        targetComps.second = 0
        // DST-sichere Datumskonstruktion (fällt bei Sommerzeit-Lücke 02:00 auf 03:00 statt nil)
        return cal.date(bySettingHour: targetComps.hour ?? 0, minute: targetComps.minute ?? 0, second: 0, of: date)
            ?? cal.nextDate(after: startOfDay.addingTimeInterval(-1), matching: targetComps, matchingPolicy: .nextTimePreservingSmallerComponents)
    }

    func applyAutoFix() {
        guard let currentSchedule = schedule, !currentSchedule.isValid else { return }

        Task {
            var updatedMembersMap = [String: FamilyMember]()

            let cal = Calendar.current
            let now = Date()
            let todayDow = cal.component(.weekday, from: now)
            let todayIso = todayDow == 1 ? 7 : todayDow - 1

            let targetDow: Int
            if let targetDate = currentSchedule.targetDate {
                let tDow = cal.component(.weekday, from: targetDate)
                targetDow = tDow == 1 ? 7 : tDow - 1
            } else {
                targetDow = todayIso
            }

            for s in currentSchedule.memberSchedules {
                guard let originalMember = self.members.first(where: { $0.id == s.member.id }) else { continue }
                var member = originalMember

                var updatedProfiles = member.dayProfiles ?? [:]
                if let currentProfile = updatedProfiles[targetDow] {
                    var newEarliest = currentProfile.earliestWakeUp
                    var newLatest = currentProfile.latestWakeUp

                    if s.wakeUpTime < newEarliest {
                        newEarliest = s.wakeUpTime
                    }
                    if newLatest < s.wakeUpTime {
                        newLatest = s.wakeUpTime
                    }
                    if newLatest < newEarliest {
                        newLatest = newEarliest
                    }

                    var newProfile = currentProfile
                    newProfile.earliestWakeUp = newEarliest
                    newProfile.latestWakeUp = newLatest
                    updatedProfiles[targetDow] = newProfile
                }

                var newTopEarliest = member.earliestWakeUp
                var newTopLatest = member.latestWakeUp

                if s.wakeUpTime < newTopEarliest {
                    newTopEarliest = s.wakeUpTime
                }
                if newTopLatest < s.wakeUpTime {
                    newTopLatest = s.wakeUpTime
                }
                if newTopLatest < newTopEarliest {
                    newTopLatest = newTopEarliest
                }

                member.earliestWakeUp = newTopEarliest
                member.latestWakeUp = newTopLatest
                member.dayProfiles = updatedProfiles

                updatedMembersMap[member.id] = member
            }

            var newMembers = self.members
            for i in 0..<newMembers.count {
                if let updated = updatedMembersMap[newMembers[i].id] {
                    newMembers[i] = updated
                }
            }

            await MainActor.run {
                self.members = newMembers
                self.recalculateSchedule()
            }

            for (_, updatedMember) in updatedMembersMap {
                self.addOrUpdateMember(updatedMember)
            }
        }
    }

    /// Ermittelt den aktuell relevanten DayProfile-Slot für einen Member.
    func resolveEffectiveMember(_ member: FamilyMember, forDate: Date? = nil) -> FamilyMember {
        guard let dayProfiles = member.dayProfiles else {
            return member
        }

        let cal = Calendar.current
        let now = Date()
        let today = cal.startOfDay(for: now)
        let nowMinutes = cal.component(.hour, from: now) * 60 + cal.component(.minute, from: now)

        let targetDate: Date
        if let fd = forDate {
            targetDate = fd
        } else {
            let todayDow = cal.component(.weekday, from: today)
            let todayIso = todayDow == 1 ? 7 : todayDow - 1
            let todayProfile = dayProfiles[todayIso]
            let latestMinutes = (todayProfile?.latestWakeUp.hour ?? 0) * 60 + (todayProfile?.latestWakeUp.minute ?? 0)

            if todayProfile?.isActive == true && nowMinutes < latestMinutes {
                targetDate = today
            } else {
                targetDate = cal.date(byAdding: .day, value: 1, to: today) ?? today
            }
        }

        let targetDowRaw = cal.component(.weekday, from: targetDate)
        let targetDow = targetDowRaw == 1 ? 7 : targetDowRaw - 1

        guard let profile = dayProfiles[targetDow], profile.isActive else {
            var paused = member
            paused.isPaused = true
            return paused
        }

        var resolved = member
        resolved.earliestWakeUp = profile.earliestWakeUp
        resolved.latestWakeUp = profile.latestWakeUp
        resolved.bathroomDurationMinutes = profile.bathroomDurationMinutes
        resolved.wantsBreakfast = profile.wantsBreakfast
        resolved.leaveHomeTime = profile.leaveHomeTime
        resolved.breakfastDurationMinutes = profile.breakfastDurationMinutes ?? member.breakfastDurationMinutes
        resolved.sequenceOrder = profile.sequenceOrder ?? member.sequenceOrder
        resolved.dayProfiles = [targetDow: profile]
        resolved.isSimpleMode = profile.isSimpleMode

        let isToday = cal.isDate(targetDate, inSameDayAs: today)
        if !isToday {
            resolved.snoozeUntil = nil
            resolved.snoozeCount = 0
        }

        if isToday, let snoozeEnd = resolved.snoozeUntil, snoozeEnd > now, cal.isDate(snoozeEnd, inSameDayAs: targetDate) {
            let snoozeComps = cal.dateComponents([.hour, .minute], from: snoozeEnd)

            resolved.earliestWakeUp = DateComponents.from(
                hour: snoozeComps.hour ?? 0,
                minute: snoozeComps.minute ?? 0
            )
            resolved.latestWakeUp = resolved.earliestWakeUp

            let absorbableMinutes: Int
            if resolved.snoozeCount <= 1 {
                absorbableMinutes = min(
                    SnoozeController.snoozeDurationMinutes,
                    max(0, resolved.bathroomDurationMinutes - Int(SnoozeController.minBathroomMinutes))
                )
            } else {
                absorbableMinutes = 0
            }
            resolved.bathroomDurationMinutes = resolved.bathroomDurationMinutes - absorbableMinutes
            #if DEBUG
            print("[Snooze] \(member.name): count=\(resolved.snoozeCount), absorbed=\(absorbableMinutes), bath=\(resolved.bathroomDurationMinutes)")
            #endif
        } else {
            resolved.snoozeUntil = nil
            resolved.snoozeCount = 0
        }

        return resolved
    }

    func sendSnoozeShiftNotification(name: String, time: String) {
        let content = UNMutableNotificationContent()
        content.title = L.notifSnoozeShiftTitle
        content.body = L.notifSnoozeShiftBody(name, time)
        content.sound = .default

        let request = UNNotificationRequest(
            identifier: "snooze_shift",
            content: content,
            trigger: nil
        )
        UNUserNotificationCenter.current().add(request) { error in
            if let error {
                #if DEBUG
                print("Snooze-Shift Notification Fehler: \(error.localizedDescription)")
                #endif
            }
        }
    }
}
