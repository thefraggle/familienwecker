import Foundation

// MARK: - Scheduler
// 1:1 Port von shared/src/commonMain/.../algorithm/Scheduler.kt

struct Scheduler {

    func calculateIdealSchedule(
        members: [FamilyMember],
        breakfastDurationMinutes: Int = 30,
        globalBufferMinutes: Int = 0
    ) -> FamilySchedule {

        let allActiveMembers = members.filter { !$0.isPaused }
        let activeMembers = Array(allActiveMembers.prefix(6))
        let memberLimitExceeded = allActiveMembers.count > 6

        if activeMembers.isEmpty {
            return FamilySchedule(memberSchedules: [], breakfastTime: nil, isValid: true, scheduleMessage: .noActiveMembers)
        }

        // 1. Versuche die exakte Reihung ohne Zeit-Verschiebung, mit vollem Puffer
        let initialResult = evaluatePermutation(activeMembers, breakfastDurationMinutes: breakfastDurationMinutes, shiftMinutes: 0, globalBufferMinutes: globalBufferMinutes, includeInvalid: true)
        if initialResult.isValid {
            if memberLimitExceeded {
                var limitedResult = initialResult
                limitedResult.scheduleMessage = .memberLimitExceeded(allActiveMembers.count, 6)
                return limitedResult
            }
            return initialResult
        }

        // 2. Puffer schrittweise reduzieren (5er-Schritte)
        if globalBufferMinutes > 0 {
            var reducedBuffer = globalBufferMinutes - 5
            while reducedBuffer >= 0 {
                let bufferResult = evaluatePermutation(activeMembers, breakfastDurationMinutes: breakfastDurationMinutes, shiftMinutes: 0, globalBufferMinutes: reducedBuffer)
                if bufferResult.isValid {
                    var finalRes = bufferResult
                    finalRes.scheduleMessage = .bufferReduced(globalBufferMinutes, reducedBuffer)
                    return finalRes
                }
                reducedBuffer -= 5
            }
        }

        // 3. Fallback: Erlaube moderate Zeit-Verschiebungen (5-15 Min) bei festgehaltener Reihung, ohne Puffer
        for shift in stride(from: 5, through: 15, by: 5) {
            let flexibleSchedule = evaluatePermutation(activeMembers, breakfastDurationMinutes: breakfastDurationMinutes, shiftMinutes: shift, globalBufferMinutes: 0)
            if flexibleSchedule.isValid {
                var finalRes = flexibleSchedule
                finalRes.scheduleMessage = .timeAdjusted(shift)
                return finalRes
            }
        }

        // 4. Fallback: Frühstück leicht verkürzen und mit Verschiebungen erneut probieren
        if breakfastDurationMinutes >= 15 {
            for reduceBreakfast in stride(from: 5, through: 10, by: 5) {
                let reducedDuration = breakfastDurationMinutes - reduceBreakfast
                let reductionSchedule = evaluatePermutation(activeMembers, breakfastDurationMinutes: reducedDuration, shiftMinutes: 0, globalBufferMinutes: 0)

                if reductionSchedule.isValid {
                    var finalRes = reductionSchedule
                    finalRes.scheduleMessage = .breakfastReduced(reduceBreakfast)
                    return finalRes
                }

                // Kombiniere Frühstücksverkürzung mit Zeit-Verschiebung
                for shift in stride(from: 5, through: 15, by: 5) {
                    let flexibleReductionSchedule = evaluatePermutation(activeMembers, breakfastDurationMinutes: reducedDuration, shiftMinutes: shift, globalBufferMinutes: 0)
                    if flexibleReductionSchedule.isValid {
                        var finalRes = flexibleReductionSchedule
                        finalRes.scheduleMessage = .breakfastAndTimeAdjusted(reduceBreakfast, shift)
                        return finalRes
                    }
                }
            }
        }

        // 5. Endgültiger Fehlschlag: Best-Effort Plan zurückgeben (vom ersten Versuch)
        var failedResult = initialResult
        failedResult.isValid = false
        failedResult.scheduleMessage = extractConflictMessage(initialResult)
        return failedResult
    }

    // MARK: - Private

    private func toMinutes(_ dc: DateComponents) -> Int {
        (dc.hour ?? 0) * 60 + (dc.minute ?? 0)
    }

    private func fromLinearMinutes(_ minutes: Int) -> DateComponents {
        let wrapped = ((minutes % 1440) + 1440) % 1440
        return DateComponents(hour: wrapped / 60, minute: wrapped % 60)
    }

    private func extractConflictMessage(_ schedule: FamilySchedule) -> ScheduleMessage {
        for s in schedule.memberSchedules {
            let earliestMin = toMinutes(s.member.earliestWakeUp)
            var wakeMin = toMinutes(s.wakeUpTime)
            let latestRaw = toMinutes(s.member.latestWakeUp)
            if latestRaw < earliestMin && wakeMin <= latestRaw {
                wakeMin += 1440
            }
            if wakeMin < earliestMin {
                return .memberConflict(s.member.name)
            }
        }
        return .noValidScheduleFound
    }

    private func evaluatePermutation(
        _ orderedMembers: [FamilyMember],
        breakfastDurationMinutes: Int,
        shiftMinutes: Int,
        globalBufferMinutes: Int,
        includeInvalid: Bool = false
    ) -> FamilySchedule {

        func memberLinearTimes(_ m: FamilyMember) -> (earliest: Int, latest: Int, leave: Int?) {
            let earliest = toMinutes(m.earliestWakeUp)
            let rawLatest = toMinutes(m.latestWakeUp)
            let latest = rawLatest < earliest ? rawLatest + 1440 : rawLatest
            let leave = m.leaveHomeTime.map { l -> Int in
                let lm = toMinutes(l)
                return lm < earliest ? lm + 1440 : lm
            }
            return (earliest, latest, leave)
        }

        let breakfastEaters = orderedMembers.filter { $0.wantsBreakfast && !$0.isSimpleMode }
        var breakfastStartMin: Int? = nil
        var minLeaveForBreakfastEatersMin = 2880

        if !breakfastEaters.isEmpty {
            for m in breakfastEaters {
                let (_, latest, leave) = memberLinearTimes(m)
                let naturalBathEnd = latest + max(0, m.bathroomDurationMinutes)
                let effectiveLeave = leave ?? naturalBathEnd
                if effectiveLeave < minLeaveForBreakfastEatersMin {
                    minLeaveForBreakfastEatersMin = effectiveLeave
                }
            }
            breakfastStartMin = max(0, minLeaveForBreakfastEatersMin - breakfastDurationMinutes)
        }

        struct LinearSchedule {
            let member: FamilyMember
            var wakeUpMin: Int
            var bathroomStartMin: Int
            var bathroomEndMin: Int
            let bufferAfter: Int
            let earliestMin: Int
            let latestMin: Int
            let leaveMin: Int?
        }

        var linearSchedules: [LinearSchedule] = []
        var currentLatestBathroomEndMin = 2880
        var isValid = true

        for index in stride(from: orderedMembers.count - 1, through: 0, by: -1) {
            let member = orderedMembers[index]
            let (earliestMin, latestMin, leaveMin) = memberLinearTimes(member)

            if member.isSimpleMode {
                linearSchedules.append(LinearSchedule(
                    member: member,
                    wakeUpMin: latestMin,
                    bathroomStartMin: latestMin,
                    bathroomEndMin: latestMin,
                    bufferAfter: 0,
                    earliestMin: earliestMin,
                    latestMin: latestMin,
                    leaveMin: leaveMin
                ))
                continue
            }

            let allowedLatestMin = min(2880, latestMin + shiftMinutes)
            let allowedEarliestMin = max(0, earliestMin - shiftMinutes)

            let isFixed = member.earliestWakeUp == member.latestWakeUp
            let isMemberSnoozed = member.snoozeUntil != nil

            let bathDuration = max(0, member.bathroomDurationMinutes)
            var maxBathroomEndMin = min(currentLatestBathroomEndMin, allowedLatestMin + bathDuration)

            if member.wantsBreakfast, let bStart = breakfastStartMin {
                let effectiveDuration = member.breakfastDurationMinutes ?? breakfastDurationMinutes
                let memberBreakfastStart: Int
                if effectiveDuration == breakfastDurationMinutes {
                    memberBreakfastStart = bStart
                } else {
                    let mStart = !breakfastEaters.isEmpty ? minLeaveForBreakfastEatersMin : 8 * 60
                    memberBreakfastStart = max(0, mStart - effectiveDuration)
                }
                if memberBreakfastStart <= maxBathroomEndMin {
                    maxBathroomEndMin = memberBreakfastStart
                }
            }

            if let leaveMin = leaveMin, leaveMin < maxBathroomEndMin {
                maxBathroomEndMin = leaveMin
            }

            let wakeUpMin: Int
            let bathroomEndMin: Int
            if isFixed {
                wakeUpMin = latestMin
                bathroomEndMin = wakeUpMin + bathDuration
                if !isMemberSnoozed && bathroomEndMin > maxBathroomEndMin {
                    if !includeInvalid {
                        return FamilySchedule(memberSchedules: [], breakfastTime: nil, isValid: false, scheduleMessage: .noValidScheduleFound)
                    }
                    isValid = false
                }
            } else {
                wakeUpMin = max(0, maxBathroomEndMin - bathDuration)
                bathroomEndMin = maxBathroomEndMin
            }

            if !isFixed && wakeUpMin < allowedEarliestMin {
                if !includeInvalid {
                    return FamilySchedule(memberSchedules: [], breakfastTime: nil, isValid: false, scheduleMessage: .noValidScheduleFound)
                }
                isValid = false
            }

            var effectiveBuffer = 0
            if index < orderedMembers.count - 1 {
                let activeProfile = member.dayProfiles?.sorted(by: { $0.key < $1.key }).first?.value
                effectiveBuffer = activeProfile?.bufferMinutes ?? globalBufferMinutes
            }

            var prevBuffer = 0
            if index > 0 {
                for p in stride(from: index - 1, through: 0, by: -1) {
                    let prev = orderedMembers[p]
                    if !prev.isSimpleMode {
                        let activeProfile = prev.dayProfiles?.sorted(by: { $0.key < $1.key }).first?.value
                        prevBuffer = activeProfile?.bufferMinutes ?? globalBufferMinutes
                        break
                    }
                }
            }

            linearSchedules.append(LinearSchedule(
                member: member,
                wakeUpMin: wakeUpMin,
                bathroomStartMin: wakeUpMin,
                bathroomEndMin: bathroomEndMin,
                bufferAfter: effectiveBuffer,
                earliestMin: earliestMin,
                latestMin: latestMin,
                leaveMin: leaveMin
            ))

            currentLatestBathroomEndMin = max(0, wakeUpMin - prevBuffer)
        }

        let hasSnoozeActive = orderedMembers.contains { !$0.isSimpleMode && $0.snoozeUntil != nil }

        // Vorwärts-Korrektur-Pass
        var forwardLinear = Array(linearSchedules.reversed())
        var lastBathIndex = -1
        for i in 0..<forwardLinear.count {
            var next = forwardLinear[i]
            if next.member.isSimpleMode { continue }

            if lastBathIndex >= 0 {
                let current = forwardLinear[lastBathIndex]
                let requiredNextStart = current.bathroomEndMin + current.bufferAfter
                if next.wakeUpMin < requiredNextStart {
                    let shiftedWakeUp = requiredNextStart
                    let nextBathDuration = max(0, next.member.bathroomDurationMinutes)
                    let shiftedBathroomEnd = shiftedWakeUp + nextBathDuration

                    if !hasSnoozeActive {
                        let nextAllowedLatest = min(2880, next.latestMin + shiftMinutes)
                        if shiftedWakeUp > nextAllowedLatest || (next.leaveMin != nil && shiftedBathroomEnd > next.leaveMin!) {
                            isValid = false
                            if !includeInvalid {
                                return FamilySchedule(memberSchedules: [], breakfastTime: nil, isValid: false, scheduleMessage: .noValidScheduleFound)
                            }
                        }
                    }

                    next.wakeUpMin = shiftedWakeUp
                    next.bathroomStartMin = shiftedWakeUp
                    next.bathroomEndMin = shiftedBathroomEnd
                    forwardLinear[i] = next
                }
            }
            lastBathIndex = i
        }

        // Post-Validation Frühstück
        if let bStart = breakfastStartMin, isValid, !hasSnoozeActive {
            for s in forwardLinear {
                if s.member.wantsBreakfast && !s.member.isSimpleMode {
                    let cutoff: Int
                    if let dur = s.member.breakfastDurationMinutes, dur != breakfastDurationMinutes {
                        let mStart = !breakfastEaters.isEmpty ? minLeaveForBreakfastEatersMin : 8 * 60
                        cutoff = max(0, mStart - dur)
                    } else {
                        cutoff = bStart
                    }
                    if s.bathroomEndMin > cutoff {
                        isValid = false
                        if !includeInvalid {
                            return FamilySchedule(memberSchedules: [], breakfastTime: nil, isValid: false, scheduleMessage: .noValidScheduleFound)
                        }
                    }
                }
            }
        }

        if hasSnoozeActive && !isValid {
            isValid = true
        }

        let forwardSchedules = forwardLinear.map {
            MemberSchedule(
                member: $0.member,
                wakeUpTime: fromLinearMinutes($0.wakeUpMin),
                bathroomStart: fromLinearMinutes($0.bathroomStartMin),
                bathroomEnd: fromLinearMinutes($0.bathroomEndMin),
                bufferAfter: $0.bufferAfter
            )
        }

        return FamilySchedule(
            memberSchedules: forwardSchedules,
            breakfastTime: breakfastStartMin.map { fromLinearMinutes($0) },
            isValid: isValid,
            scheduleMessage: isValid ? .optimal : .noValidScheduleFound
        )
    }

    /// Bestimmt das nächste aktive Ziel-Datum für das Geräte-Alarm-Scheduling (7-Tage-Lookahead).
    static func resolveAlarmTargetDate(
        rawMembers: [FamilyMember],
        myMemberId: String?,
        todayScheduleForGrace: FamilySchedule,
        searchStartDate: Date,
        today: Date,
        tomorrow: Date,
        now: Date,
        calendar: Calendar = .current,
        resolveAlarmDate: (DateComponents, Date) -> Date?
    ) -> Date {
        for offset in 0..<7 {
            guard let candidate = calendar.date(byAdding: .day, value: offset, to: searchStartDate) else { continue }
            let candidateWeekday = calendar.component(.weekday, from: candidate)
            let checkIsoDow = candidateWeekday == 1 ? 7 : candidateWeekday - 1

            let dayHasActiveAlarms = rawMembers.contains { m in
                let isDayActive = m.isDayProfileActive(isoDow: checkIsoDow)
                if let myId = myMemberId, m.id == myId {
                    return !m.isPaused && isDayActive
                }
                return myMemberId == nil && !m.isPaused && isDayActive
            }

            guard dayHasActiveAlarms else { continue }

            if calendar.isDate(candidate, inSameDayAs: today) {
                if let myId = myMemberId,
                   let mySched = todayScheduleForGrace.memberSchedules.first(where: { $0.member.id == myId }),
                   let myAlarmTime = resolveAlarmDate(mySched.wakeUpTime, candidate) {
                    if now < myAlarmTime {
                        return candidate
                    }
                } else if myMemberId == nil {
                    let latestAlarm = todayScheduleForGrace.memberSchedules
                        .compactMap { resolveAlarmDate($0.wakeUpTime, candidate) }
                        .max()
                    if let latest = latestAlarm, now < latest {
                        return candidate
                    }
                }
            } else {
                return candidate
            }
        }
        return tomorrow
    }
}

// MARK: - DateComponents Arithmetic Helpers (Scheduler)
private extension DateComponents {
    func adding(minutes: Int) -> DateComponents {
        var total = (self.totalMinutes + minutes) % (24 * 60)
        if total < 0 { total += 24 * 60 }
        return DateComponents(hour: total / 60, minute: total % 60)
    }

    func subtracting(minutes: Int) -> DateComponents {
        return adding(minutes: -minutes)
    }
}
