import Foundation
import Combine
import CryptoKit
import AVFoundation
import AlarmKit
import ActivityKit
import SwiftUI
import AppIntents
import FirebaseFirestore
import UserNotifications

struct OpenFamWakeIntent: LiveActivityIntent {
    static var title: LocalizedStringResource = "alarm_stop_button"
    static var openAppWhenRun: Bool = true
    static var isDiscoverable: Bool = false
    
    @Parameter(title: "accessibility_profile_picker")
    var memberId: String
    
    @Parameter(title: "accessibility_member_name")
    var memberName: String
    
    init() {}
    
    init(memberId: String, memberName: String) {
        self.memberId = memberId
        self.memberName = memberName
    }
    
    func perform() async throws -> some IntentResult {
        // Kein App-Group-Entitlement konfiguriert; Intent läuft im App-Prozess und teilt UserDefaults.standard.
        await AlarmService.shared.stopAlarm()
        
        // Geister-Alarm-Schutz: Wenn globaler Switch OFF → Alarm sofort canceln
        let isAlarmEnabled = UserDefaults.standard.bool(forKey: "alarm_enabled")
        if !isAlarmEnabled {
            await AlarmService.shared.cancelWakeUp(memberId: memberId)
            SnoozeController.shared.reset()
            return .result()
        }
        
        // Auch bei laufendem Snooze-Countdown muss ein Stopp alles abräumen und den Folgewecker planen
        await AlarmService.shared.cancelWakeUp(memberId: memberId)
        SnoozeController.shared.reset()
        let formatter = DateFormatter()
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd"
        UserDefaults.standard.set(true, forKey: "awake_today")
        UserDefaults.standard.set(formatter.string(from: Date()), forKey: "awake_today_date")

        // Folgewecker sofort im Hintergrund planen (auch wenn App noch nicht/nicht mehr aktiv ist)
        await AlarmService.rescheduleFromLocalCache()

        DispatchQueue.main.async {
            NotificationCenter.default.post(name: .showGreetingView, object: nil, userInfo: ["memberId": memberId, "memberName": memberName])
        }
        
        return .result()
    }
}

// MARK: - Global Alarm Quick Toggle Intent (iOS Control Center / Shortcuts / Lock Screen)
struct ToggleGlobalAlarmIntent: AppIntent {
    static var title: LocalizedStringResource = LocalizedStringResource("intent_toggle_alarm_title", defaultValue: "Toggle FamWake Alarm")
    static var description = IntentDescription(LocalizedStringResource("intent_toggle_alarm_desc", defaultValue: "Toggles the global FamWake alarm on or off"))
    static var openAppWhenRun: Bool = false
    static var authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication

    func perform() async throws -> some IntentResult {
        let currentEnabled = UserDefaults.standard.object(forKey: "alarm_enabled") as? Bool ?? false
        let newEnabled = !currentEnabled
        UserDefaults.standard.set(newEnabled, forKey: "alarm_enabled")

        if !newEnabled {
            await AlarmService.shared.cancelAll()
        } else {
            await AlarmService.rescheduleFromLocalCache()
        }

        DispatchQueue.main.async {
            NotificationCenter.default.post(name: Notification.Name("recalculateScheduleFromIntent"), object: nil)
        }

        return .result()
    }
}

// MARK: - Snooze Intent (REAKTIVIERT)
// Führt Weckwiederholung im Hintergrund ohne Vordergrund-Erzwingung durch.
struct SnoozeNotifyIntent: LiveActivityIntent {
    static var title: LocalizedStringResource = LocalizedStringResource("ringing_snooze", defaultValue: "Snooze")
    static var openAppWhenRun: Bool = false
    static var isDiscoverable: Bool = false

    @Parameter(title: "accessibility_profile_picker")
    var memberId: String

    @Parameter(title: "accessibility_member_name")
    var memberName: String

    init() {}

    init(memberId: String, memberName: String) {
        self.memberId = memberId
        self.memberName = memberName
    }

    func perform() async throws -> some IntentResult {
        await MainActor.run {
            AlarmService.shared.stopAlarm()
        }

        if !SnoozeController.shared.canSnooze {
            // Max erreicht – AlarmKit-Alarm canceln damit Lock-Screen sich dismissed
            if let uuid = AlarmService.readUUID(for: memberId) {
                try? await AlarmManager.shared.cancel(id: uuid)
            }
            
            SnoozeController.shared.reset()
            
            // Lokale Notification als Hinweis auf dem Lock-Screen
            let content = UNMutableNotificationContent()
            content.title = NSLocalizedString("snooze_not_possible_title", comment: "")
            content.body = NSLocalizedString("snooze_max_reached", comment: "")
            content.sound = .default
            let request = UNNotificationRequest(identifier: "max_snooze", content: content, trigger: nil)
            try? await UNUserNotificationCenter.current().add(request)
            
            // Begrüßungsansicht öffnen (wie Stop-Button) – greift wenn User entsperrt
            DispatchQueue.main.async {
                NotificationCenter.default.post(name: .showGreetingView, object: nil, userInfo: [
                    "memberId": self.memberId,
                    "memberName": self.memberName
                ])
            }
            return .result()
        }

        guard let snoozeDate = SnoozeController.shared.triggerSnooze(durationMinutes: SnoozeController.snoozeDurationMinutes) else {
            return .result()
        }
        let newCount = SnoozeController.shared.snoozeCount
        
        let alarmSoundUri = UserDefaults.standard.string(forKey: "alarm_sound_uri")
        do {
            try await AlarmService.scheduleWakeUpDirect(
                wakeUpTime: snoozeDate,
                memberId: memberId,
                memberName: memberName,
                soundUri: alarmSoundUri,
                isSnooze: true
            )
        } catch {
            #if DEBUG
            print("[SnoozeNotifyIntent] scheduleWakeUpDirect failed: \(error.localizedDescription)")
            #endif
            // Fallback: UNNotification als Ersatz planen
            let content = UNMutableNotificationContent()
            content.title = memberName
            content.body = "Snooze \(newCount)/\(SnoozeController.maxSnoozeCount)"
            content.sound = .default
            content.userInfo = ["memberId": memberId, "memberName": memberName, "isSnooze": true]
            let trigger = UNTimeIntervalNotificationTrigger(timeInterval: TimeInterval(SnoozeController.snoozeDurationMinutes * 60), repeats: false)
            let request = UNNotificationRequest(identifier: "snooze_fallback_\(memberId)", content: content, trigger: trigger)
            try? await UNUserNotificationCenter.current().add(request)
        }

        // UI-State aktualisieren wenn App im Vordergrund
        DispatchQueue.main.async {
            NotificationCenter.default.post(name: .snoozeAlarmFromNotification, object: nil, userInfo: [
                "memberId": self.memberId,
                "memberName": self.memberName,
                "snoozeTime": snoozeDate
            ])
        }

        // Snooze-State nach Firestore synchronisieren
        let targetMemberId = !memberId.isEmpty ? memberId : (UserDefaults.standard.string(forKey: "my_member_id") ?? "")
        if let familyId = UserDefaults.standard.string(forKey: "family_id"), !targetMemberId.isEmpty {
            try? await FamilyFirestoreService.shared.updateSnoozeState(
                familyId: familyId,
                memberId: targetMemberId,
                snoozeUntil: snoozeDate,
                snoozeCount: newCount
            )
        }
        
        
        
        try? await Task.sleep(nanoseconds: 1_000_000_000)
        
        return .result()
    }
}

struct FamWakeAlarmMetadata: AlarmMetadata {
    var memberId: String
}

/// Alarm-Service – Wrapper um AlarmKit
@MainActor
final class AlarmService: ObservableObject {
    static let shared = AlarmService()
    private var audioPlayer: AVAudioPlayer?

    private init() {}

    private var schedulingTasks: [String: Task<Void, Never>] = [:]

    // MARK: - UUID Management (Deterministisch & BFU-sicher, überlebt Reinstall + Lock Screen)

    nonisolated static func deterministicUUID(for memberId: String) -> UUID {
        if let direct = UUID(uuidString: memberId) {
            return direct
        }
        let digest = SHA256.hash(data: Data("famwake-alarm:\(memberId)".utf8))
        var bytes = Array(digest.prefix(16))
        bytes[6] = (bytes[6] & 0x0F) | 0x50 // Version 5
        bytes[8] = (bytes[8] & 0x3F) | 0x80 // RFC 4122 Variant
        let tuple: uuid_t = (
            bytes[0], bytes[1], bytes[2], bytes[3],
            bytes[4], bytes[5], bytes[6], bytes[7],
            bytes[8], bytes[9], bytes[10], bytes[11],
            bytes[12], bytes[13], bytes[14], bytes[15]
        )
        return UUID(uuid: tuple)
    }

    nonisolated static func getUUID(for memberId: String) -> UUID {
        let canonical = deterministicUUID(for: memberId)
        let key = "alarm_uuid_\(memberId)"
        if KeychainHelper.read(key: key) != canonical.uuidString {
            KeychainHelper.save(key: key, value: canonical.uuidString)
        }
        return canonical
    }

    private func getUUID(for memberId: String) -> UUID {
        return Self.getUUID(for: memberId)
    }

    func scheduleWakeUpAsync(wakeUpTime: Date, memberId: String, memberName: String, soundUri: String?, isSnooze: Bool) async throws {
        try await Self.scheduleWakeUpDirect(
            wakeUpTime: wakeUpTime,
            memberId: memberId,
            memberName: memberName,
            soundUri: soundUri,
            isSnooze: isSnooze
        )
    }

    static func scheduleWakeUpDirect(wakeUpTime: Date, memberId: String, memberName: String, soundUri: String?, isSnooze: Bool, allowInteractiveAuthRequest: Bool = true) async throws {
        // Legacy-UUID bereinigen, falls früher eine Zufalls-UUID gespeichert war
        let key = "alarm_uuid_\(memberId)"
        let canonical = deterministicUUID(for: memberId)
        if let legacyStr = KeychainHelper.read(key: key), let legacyUUID = UUID(uuidString: legacyStr), legacyUUID != canonical {
            try? await AlarmManager.shared.cancel(id: legacyUUID)
            KeychainHelper.delete(key: key)
        }
        if let legacyUdStr = UserDefaults.standard.string(forKey: key), let legacyUdUUID = UUID(uuidString: legacyUdStr), legacyUdUUID != canonical {
            try? await AlarmManager.shared.cancel(id: legacyUdUUID)
            UserDefaults.standard.removeObject(forKey: key)
        }

        let status: AlarmManager.AuthorizationState
        if allowInteractiveAuthRequest {
            status = try await AlarmManager.shared.requestAuthorization()
        } else {
            status = AlarmManager.shared.authorizationState
        }
        if status != .authorized {
            throw NSError(domain: "AlarmKit", code: 1, userInfo: [NSLocalizedDescriptionKey: "Not authorized"])
        }
        
        var finalSoundNameToUse: String? = nil
        if let soundUri = soundUri {
            let lowerUri = soundUri.lowercased()
            var soundName = "alarm_sound_v3.caf"
            if soundUri == "default" || soundUri == "system" || soundUri.isEmpty {
                soundName = ""
            } else if lowerUri.hasSuffix(".caf") || lowerUri.hasSuffix(".mp3") || lowerUri.hasSuffix(".wav") {
                soundName = soundUri
            } else if let url = URL(string: soundUri) {
                soundName = url.lastPathComponent
            }
            if !soundName.isEmpty {
                if Bundle.main.path(forResource: (soundName as NSString).deletingPathExtension, ofType: (soundName as NSString).pathExtension) != nil {
                    #if targetEnvironment(simulator)
                    finalSoundNameToUse = (soundName as NSString).deletingPathExtension
                    #else
                    finalSoundNameToUse = soundName
                    #endif
                }
            }
        }
        
        let alert = AlarmPresentation.Alert(
            title: LocalizedStringResource(stringLiteral: memberName),
            stopButton: AlarmButton(text: LocalizedStringResource(stringLiteral: L.ringingStop), textColor: .white, systemImageName: "stop.circle"),
            secondaryButton: AlarmButton(text: LocalizedStringResource(stringLiteral: L.ringingSnooze), textColor: .white, systemImageName: "zzz"),
            secondaryButtonBehavior: .custom
        )
        let presentation = AlarmPresentation(alert: alert)

        let attributes = AlarmAttributes<FamWakeAlarmMetadata>(
            presentation: presentation,
            metadata: FamWakeAlarmMetadata(memberId: memberId),
            tintColor: .sunriseOrange500
        )

        let config = AlarmManager.AlarmConfiguration.alarm(
            schedule: Alarm.Schedule.fixed(wakeUpTime),
            attributes: attributes,
            stopIntent: OpenFamWakeIntent(memberId: memberId, memberName: memberName),
            secondaryIntent: SnoozeNotifyIntent(memberId: memberId, memberName: memberName),
            sound: finalSoundNameToUse.map { .named($0) } ?? .default
        )
        
        let uuid = Self.getUUID(for: memberId)
        try Task.checkCancellation()
        try? await AlarmManager.shared.cancel(id: uuid)
        try Task.checkCancellation()
        try await AlarmManager.shared.schedule(id: uuid, configuration: config)
    }

    func scheduleWakeUp(
        wakeUpTime: Date,
        memberId: String,
        memberName: String,
        soundUri: String?,
        isSnooze: Bool,
        onPermissionDenied: (() -> Void)? = nil,
        onError: ((String) -> Void)? = nil,
        onSuccess: (() -> Void)? = nil
    ) {
        schedulingTasks[memberId]?.cancel()
        
        let task = Task {
            do {
                if Task.isCancelled { return }
                try await scheduleWakeUpAsync(wakeUpTime: wakeUpTime, memberId: memberId, memberName: memberName, soundUri: soundUri, isSnooze: isSnooze)
                if Task.isCancelled { return }
                DispatchQueue.main.async { onSuccess?() }
            } catch is CancellationError {
                return
            } catch {
                let errStr = String(describing: error)
                #if DEBUG
                print("AlarmKit Error: \(errStr)")
                #endif
                let nsError = error as NSError
                let isPermissionError = nsError.domain == "AlarmKit" && nsError.code == 1
                DispatchQueue.main.async {
                    UserDefaults.standard.set(errStr, forKey: "last_alarm_error")
                    if isPermissionError {
                        onPermissionDenied?()
                    } else {
                        onError?(errStr)
                    }
                }
            }
        }
        schedulingTasks[memberId] = task
    }

    /// Berechnet und plant den nächsten Wecker direkt aus dem lokalen Cache (BFU-/Intent-fähig bei geschlossener App).
    static func rescheduleFromLocalCache() async {
        let isAlarmEnabled = UserDefaults.standard.object(forKey: "alarm_enabled") as? Bool ?? false
        guard isAlarmEnabled else {
            await AlarmService.shared.cancelAll()
            return
        }
        guard let fid = UserDefaults.standard.string(forKey: "family_id"),
              let myId = UserDefaults.standard.string(forKey: "my_member_id"),
              !fid.isEmpty, !myId.isEmpty else {
            return
        }
        let cachedMembers = LocalMemberStore.shared.load(familyId: fid)
        guard !cachedMembers.isEmpty else { return }

        let cal = Calendar.current
        let now = Date()
        let gregorian = Calendar(identifier: .gregorian)
        let formatter = DateFormatter()
        formatter.calendar = gregorian
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd"
        let todayStr = formatter.string(from: now)

        let isAwakeToday = UserDefaults.standard.bool(forKey: "awake_today")
            && UserDefaults.standard.string(forKey: "awake_today_date") == todayStr
        let vacationUntil = UserDefaults.standard.string(forKey: "vacation_until")
        let globalBuffer = UserDefaults.standard.integer(forKey: "global_buffer_minutes")
        let soundUri = UserDefaults.standard.string(forKey: "alarm_sound_uri")
        let scheduler = Scheduler()

        func resolveMembers(for date: Date) -> [FamilyMember] {
            let isoDow = ((cal.component(.weekday, from: date) + 5) % 7) + 1
            return cachedMembers.map { m -> FamilyMember in
                var resolved = m
                if let dayProfiles = m.dayProfiles {
                    if let profile = dayProfiles[isoDow], profile.isActive {
                        resolved.earliestWakeUp = profile.earliestWakeUp
                        resolved.latestWakeUp = profile.latestWakeUp
                        resolved.bathroomDurationMinutes = profile.bathroomDurationMinutes
                        resolved.wantsBreakfast = profile.wantsBreakfast
                        resolved.leaveHomeTime = profile.leaveHomeTime
                        resolved.isSimpleMode = profile.isSimpleMode
                        if let bDur = profile.breakfastDurationMinutes {
                            resolved.breakfastDurationMinutes = bDur
                        }
                        resolved.dayProfiles = [isoDow: profile]
                    } else {
                        resolved.isPaused = true
                    }
                }
                if m.deviceAlarmEnabled == false {
                    resolved.isPaused = true
                }
                return resolved
            }.sorted {
                let dow = isoDow
                let o1 = $0.dayProfiles?[dow]?.sequenceOrder ?? $0.sequenceOrder
                let o2 = $1.dayProfiles?[dow]?.sequenceOrder ?? $1.sequenceOrder
                if o1 != o2 { return o1 < o2 }
                let c1 = $0.createdAt ?? 0
                let c2 = $1.createdAt ?? 0
                if c1 != c2 { return c1 < c2 }
                return $0.id < $1.id
            }
        }

        let startOffset = isAwakeToday ? 1 : 0
        for offset in startOffset...7 {
            guard let candidateDate = cal.date(byAdding: .day, value: offset, to: now) else { continue }
            let candidateStr = formatter.string(from: candidateDate)
            if let vac = vacationUntil, !vac.isEmpty, candidateStr <= vac {
                continue
            }
            let resolved = resolveMembers(for: candidateDate)
            let schedule = scheduler.calculateIdealSchedule(members: resolved, globalBufferMinutes: globalBuffer)
            guard let mySched = schedule.memberSchedules.first(where: { $0.member.id == myId }) else { continue }

            let startOfDay = cal.startOfDay(for: candidateDate)
            var wakeComp = DateComponents()
            wakeComp.hour = mySched.wakeUpTime.hour
            wakeComp.minute = mySched.wakeUpTime.minute
            wakeComp.second = 0
            guard let wakeDate = cal.nextDate(
                after: startOfDay.addingTimeInterval(-1),
                matching: wakeComp,
                matchingPolicy: .nextTimePreservingSmallerComponents
            ) else { continue }

            if offset == 0 && wakeDate <= now {
                continue
            }
            try? await scheduleWakeUpDirect(
                wakeUpTime: wakeDate,
                memberId: myId,
                memberName: mySched.member.name,
                soundUri: soundUri,
                isSnooze: false,
                allowInteractiveAuthRequest: false
            )
            return
        }
        await AlarmService.shared.cancelWakeUp(memberId: myId)
    }

    func cancelAll() async {
        // 1. Aus Keychain lesen (überlebt Reinstall!)
        for uuid in KeychainHelper.readAllAlarmUUIDs() {
            try? await AlarmManager.shared.cancel(id: uuid)
        }
        // 2. Legacy: Auch UserDefaults prüfen (Keys NICHT löschen – werden bei
        //    generateNewUUID() überschrieben; Löschen verursacht Inkonsistenz mit Keychain)
        for key in UserDefaults.standard.dictionaryRepresentation().keys where key.hasPrefix("alarm_uuid_") {
            if let uuidStr = UserDefaults.standard.string(forKey: key), let uuid = UUID(uuidString: uuidStr) {
                try? await AlarmManager.shared.cancel(id: uuid)
            }
        }
    }

    /// Liest die UUID ohne zu generieren – gibt nil zurück wenn nicht vorhanden.
    /// Für Cancel-Pfade: verhindert, dass eine nie geplante UUID gecancelt wird.
    nonisolated static func readUUID(for memberId: String) -> UUID? {
        return deterministicUUID(for: memberId)
    }

    func cancelWakeUp(memberId: String) async {
        schedulingTasks[memberId]?.cancel()
        let previousTask = schedulingTasks[memberId]
        _ = await previousTask?.result
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: ["snooze_fallback_\(memberId)"])
        let uuid = Self.deterministicUUID(for: memberId)
        try? await AlarmManager.shared.cancel(id: uuid)
        let key = "alarm_uuid_\(memberId)"
        if let legacyStr = KeychainHelper.read(key: key), let legacyUUID = UUID(uuidString: legacyStr), legacyUUID != uuid {
            try? await AlarmManager.shared.cancel(id: legacyUUID)
        }
    }

    func cancelWakeUp(memberId: String) {
        schedulingTasks[memberId]?.cancel()
        let previousTask = schedulingTasks[memberId]
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: ["snooze_fallback_\(memberId)"])
        schedulingTasks[memberId] = Task {
            _ = await previousTask?.result
            let uuid = Self.deterministicUUID(for: memberId)
            try? await AlarmManager.shared.cancel(id: uuid)
        }
    }

    func requestPermission() {
        Task {
            try? await AlarmManager.shared.requestAuthorization()
        }
    }

    private var systemSoundTimer: Timer?

    // MARK: - Klingeln (im Vordergrund)
    func playAlarm(soundUri: String?) {
        stopAlarm() // Ensure any existing alarm is stopped
        
        var url: URL?
        if let uri = soundUri, !uri.isEmpty {
            if uri == "default" || uri == "system" {
                // Keep url nil to trigger system sound fallback below
            } else if uri.hasSuffix(".caf") || uri.hasSuffix(".wav") || uri.hasSuffix(".mp3") {
                let filename = (uri as NSString).deletingPathExtension
                let ext = (uri as NSString).pathExtension
                url = Bundle.main.url(forResource: filename, withExtension: ext)
            } else if let localUrl = URL(string: uri), localUrl.scheme == "file" {
                url = localUrl
            } else {
                let filename = (uri as NSString).deletingPathExtension
                let ext = (uri as NSString).pathExtension
                url = Bundle.main.url(forResource: filename, withExtension: ext)
            }
        }
        
        if url == nil && (soundUri == nil || soundUri == "alarm_sound_v3.caf" || soundUri == "") {
            url = Bundle.main.url(forResource: "alarm_sound_v3", withExtension: "caf")
        }

        if let soundUrl = url, let player = try? AVAudioPlayer(contentsOf: soundUrl) {
            try? AVAudioSession.sharedInstance().setCategory(.playback, options: [.mixWithOthers])
            try? AVAudioSession.sharedInstance().setActive(true)
            audioPlayer = player
            audioPlayer?.numberOfLoops = -1

            let isGentleWake = UserDefaults.standard.object(forKey: "gentle_wake_enabled") as? Bool ?? true
            if isGentleWake {
                audioPlayer?.volume = 0.05
                audioPlayer?.play()
                audioPlayer?.setVolume(1.0, fadeDuration: 30.0)
            } else {
                audioPlayer?.volume = 1.0
                audioPlayer?.play()
            }
        } else {
            // Fallback auf System Sound Dauerschleife via AudioServices
            AudioServicesPlaySystemSound(1005)
            AudioServicesPlaySystemSound(SystemSoundID(kSystemSoundID_Vibrate))
            
            systemSoundTimer = Timer.scheduledTimer(withTimeInterval: 2.0, repeats: true) { _ in
                AudioServicesPlaySystemSound(1005)
                AudioServicesPlaySystemSound(SystemSoundID(kSystemSoundID_Vibrate))
            }
        }
    }

    func stopAlarm() {
        audioPlayer?.stop()
        audioPlayer = nil
        try? AVAudioSession.sharedInstance().setActive(false)
        
        systemSoundTimer?.invalidate()
        systemSoundTimer = nil
    }

    // MARK: - Evening Check-In Reminder (20:30 Uhr)
    func scheduleEveningReminder() {
        let onboardingDone = UserDefaults.standard.bool(forKey: "onboarding_completed")
        let familyId = UserDefaults.standard.string(forKey: "family_id") ?? ""
        let isEnabled = UserDefaults.standard.object(forKey: "evening_reminder_enabled") as? Bool ?? true
        guard onboardingDone, !familyId.isEmpty, isEnabled else {
            cancelEveningReminder()
            return
        }

        let center = UNUserNotificationCenter.current()
        let identifier = "evening_checkin_reminder"
        cancelEveningReminder()

        let content = UNMutableNotificationContent()
        content.title = L.notifEveningReminderTitle
        content.body = L.notifEveningReminderDesc
        content.sound = .default

        let vacationUntil = UserDefaults.standard.string(forKey: "vacation_until")
        let cal = Calendar.current
        let now = Date()

        if let vacStr = vacationUntil, !vacStr.isEmpty {
            // Urlaubsmodus aktiv: Erinnerung erst am Vorabend des ersten Tags nach dem Urlaub planen
            let f = DateFormatter()
            f.calendar = Calendar(identifier: .gregorian)
            f.locale = Locale(identifier: "en_US_POSIX")
            f.dateFormat = "yyyy-MM-dd"
            if let vacDate = f.date(from: vacStr) {
                // vacDate ist der letzte Urlaubstag. Der erste Schultag/Arbeitstag ist vacDate + 1 Tag.
                // Der Vorabend dazu ist vacDate um 20:30 Uhr!
                var eveComponents = cal.dateComponents([.year, .month, .day], from: vacDate)
                eveComponents.hour = 20
                eveComponents.minute = 30
                if let eveDate = cal.date(from: eveComponents), eveDate > now {
                    let trigger = UNCalendarNotificationTrigger(dateMatching: eveComponents, repeats: false)
                    let request = UNNotificationRequest(identifier: identifier, content: content, trigger: trigger)
                    center.add(request) { error in
                        #if DEBUG
                        if let error = error {
                            debugPrint("FamWake/Alarm: Failed to schedule vacation eve reminder: \(error)")
                        }
                        #endif
                    }
                    // Folge-Tage nach Urlaubsende vorplanen (falls App am Vorabend nicht geöffnet wird)
                    for dayOffset in 1...14 {
                        if let nextDay = cal.date(byAdding: .day, value: dayOffset, to: vacDate) {
                            var postComp = cal.dateComponents([.year, .month, .day], from: nextDay)
                            postComp.hour = 20
                            postComp.minute = 30
                            let postTrigger = UNCalendarNotificationTrigger(dateMatching: postComp, repeats: false)
                            let postReq = UNNotificationRequest(
                                identifier: "\(identifier)_post_\(dayOffset)",
                                content: content,
                                trigger: postTrigger
                            )
                            center.add(postReq, withCompletionHandler: nil)
                        }
                    }
                    return
                }
                // Urlaub ist vorbei, heute ist Vorabend oder Datumsberechnung fehlgeschlagen -> täglicher Reminder
            }
        }

        var dateComponents = DateComponents()
        dateComponents.hour = 20
        dateComponents.minute = 30

        let trigger = UNCalendarNotificationTrigger(dateMatching: dateComponents, repeats: true)
        let request = UNNotificationRequest(identifier: identifier, content: content, trigger: trigger)

        center.add(request) { error in
            #if DEBUG
            if let error = error {
                debugPrint("FamWake/Alarm: Failed to schedule evening reminder: \(error)")
            }
            #endif
        }
    }

    func cancelEveningReminder() {
        var ids = ["evening_checkin_reminder"]
        for dayOffset in 1...14 {
            ids.append("evening_checkin_reminder_post_\(dayOffset)")
        }
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: ids)
    }
}
