import Foundation

// MARK: - FamilyMember
/// Mirror of shared/commonMain/.../model/FamilyModels.kt – FamilyMember
/// Firestore fields use "HH:mm" strings for times (e.g. "06:00"), matching the KMP/Android format.
struct FamilyMember: Identifiable, Codable, Equatable {
    var id: String
    var name: String
    var earliestWakeUp: DateComponents  // hour + minute
    var latestWakeUp: DateComponents
    var bathroomDurationMinutes: Int
    var wantsBreakfast: Bool
    var leaveHomeTime: DateComponents?
    var isPaused: Bool
    var isAwakeToday: Bool
    var lastResetDate: String
    var claimedByUserId: String?
    var claimedByUserName: String?
    var claimedByDeviceId: String?
    var sequenceOrder: Int
    var createdAt: Double?
    var lastUpdatedAt: Double?
    var deviceAlarmEnabled: Bool?
    var dayProfiles: [Int: DayProfile]?  // 1=Mo...7=So, nil = not configured
    var isSimpleMode: Bool
    var snoozeUntil: Date?
    var snoozeCount: Int
    var breakfastDurationMinutes: Int?

    init(
        id: String = UUID().uuidString,
        name: String,
        earliestWakeUp: DateComponents = DateComponents(hour: 6, minute: 0),
        latestWakeUp: DateComponents = DateComponents(hour: 7, minute: 30),
        bathroomDurationMinutes: Int = 20,
        wantsBreakfast: Bool = true,
        leaveHomeTime: DateComponents? = nil,
        isPaused: Bool = false,
        isAwakeToday: Bool = false,
        lastResetDate: String = "",
        claimedByUserId: String? = nil,
        claimedByUserName: String? = nil,
        claimedByDeviceId: String? = nil,
        sequenceOrder: Int = 0,
        createdAt: Double? = nil,
        lastUpdatedAt: Double? = nil,
        deviceAlarmEnabled: Bool? = nil,
        dayProfiles: [Int: DayProfile]? = nil,
        isSimpleMode: Bool = false,
        snoozeUntil: Date? = nil,
        snoozeCount: Int = 0,
        breakfastDurationMinutes: Int? = nil
    ) {
        self.id = id
        self.name = name
        self.earliestWakeUp = earliestWakeUp
        self.latestWakeUp = latestWakeUp
        self.bathroomDurationMinutes = bathroomDurationMinutes
        self.wantsBreakfast = wantsBreakfast
        self.leaveHomeTime = leaveHomeTime
        self.isPaused = isPaused
        self.isAwakeToday = isAwakeToday
        self.lastResetDate = lastResetDate
        self.claimedByUserId = claimedByUserId
        self.claimedByUserName = claimedByUserName
        self.claimedByDeviceId = claimedByDeviceId
        self.sequenceOrder = sequenceOrder
        self.createdAt = createdAt
        self.lastUpdatedAt = lastUpdatedAt
        self.deviceAlarmEnabled = deviceAlarmEnabled
        self.dayProfiles = dayProfiles
        self.isSimpleMode = isSimpleMode
        self.snoozeUntil = snoozeUntil
        self.snoozeCount = snoozeCount
        self.breakfastDurationMinutes = breakfastDurationMinutes
    }
}

// MARK: - DayProfile
/// Mirror of shared/commonMain/.../model/FamilyModels.kt – DayProfile
struct DayProfile: Codable, Equatable {
    var isActive: Bool
    var earliestWakeUp: DateComponents
    var latestWakeUp: DateComponents
    var bathroomDurationMinutes: Int
    var wantsBreakfast: Bool
    var leaveHomeTime: DateComponents?
    var bufferMinutes: Int?
    var isSimpleMode: Bool
    var sequenceOrder: Int?
    var breakfastDurationMinutes: Int?
    var shiftName: String?

    init(
        isActive: Bool = true,
        earliestWakeUp: DateComponents = DateComponents(hour: 6, minute: 0),
        latestWakeUp: DateComponents = DateComponents(hour: 7, minute: 30),
        bathroomDurationMinutes: Int = 20,
        wantsBreakfast: Bool = true,
        leaveHomeTime: DateComponents? = nil,
        bufferMinutes: Int? = nil,
        isSimpleMode: Bool = false,
        sequenceOrder: Int? = nil,
        breakfastDurationMinutes: Int? = nil,
        shiftName: String? = nil
    ) {
        self.isActive = isActive
        self.earliestWakeUp = earliestWakeUp
        self.latestWakeUp = latestWakeUp
        self.bathroomDurationMinutes = bathroomDurationMinutes
        self.wantsBreakfast = wantsBreakfast
        self.leaveHomeTime = leaveHomeTime
        self.bufferMinutes = bufferMinutes
        self.isSimpleMode = isSimpleMode
        self.sequenceOrder = sequenceOrder
        self.breakfastDurationMinutes = breakfastDurationMinutes
        self.shiftName = shiftName
    }

    /// Alle Tage standardmäßig inaktiv (Legacy-Fallback)
    static func defaults() -> [Int: DayProfile] {
        Dictionary(uniqueKeysWithValues: (1...7).map { day in
            (day, DayProfile(isActive: false))
        })
    }

    /// Standard-Wochenplan beim Neuanlegen eines Mitglieds: Mo–Fr aktiv, Sa–So inaktiv
    static func newMemberDefaults(
        earliestWakeUp: DateComponents = DateComponents(hour: 6, minute: 0),
        latestWakeUp: DateComponents = DateComponents(hour: 7, minute: 30),
        bathroomDurationMinutes: Int = 20,
        wantsBreakfast: Bool = true,
        leaveHomeTime: DateComponents? = nil,
        breakfastDurationMinutes: Int? = nil,
        isSimpleMode: Bool = false
    ) -> [Int: DayProfile] {
        Dictionary(uniqueKeysWithValues: (1...7).map { day in
            (day, DayProfile(
                isActive: day <= 5,
                earliestWakeUp: earliestWakeUp,
                latestWakeUp: latestWakeUp,
                bathroomDurationMinutes: bathroomDurationMinutes,
                wantsBreakfast: wantsBreakfast,
                leaveHomeTime: leaveHomeTime,
                isSimpleMode: isSimpleMode,
                breakfastDurationMinutes: breakfastDurationMinutes
            ))
        })
    }

    /// Fallback für bestehende Legacy-Mitglieder ohne dayProfiles (alle 7 Tage aktiv)
    static func legacyFallbackDefaults(from member: FamilyMember) -> [Int: DayProfile] {
        Dictionary(uniqueKeysWithValues: (1...7).map { day in
            (day, DayProfile(
                isActive: true,
                earliestWakeUp: member.earliestWakeUp,
                latestWakeUp: member.latestWakeUp,
                bathroomDurationMinutes: member.bathroomDurationMinutes,
                wantsBreakfast: member.wantsBreakfast,
                leaveHomeTime: member.leaveHomeTime,
                isSimpleMode: member.isSimpleMode,
                breakfastDurationMinutes: member.breakfastDurationMinutes
            ))
        })
    }

    static func togglePresetDays(profiles: [Int: DayProfile], targetDays: Set<Int>) -> [Int: DayProfile] {
        let allActive = !targetDays.isEmpty && targetDays.allSatisfy { profiles[$0]?.isActive == true }
        let nextState = !allActive
        var result: [Int: DayProfile] = [:]
        for day in 1...7 {
            var existing = profiles[day] ?? DayProfile(isActive: false)
            if targetDays.contains(day) {
                existing.isActive = nextState
            }
            result[day] = existing
        }
        return result
    }

    static func formatActiveDaysSummary(_ dayProfiles: [Int: DayProfile]?, shortDayLabel: (Int) -> String) -> String? {
        let activeDays: [Int]
        if let dayProfiles {
            activeDays = (1...7).filter { dayProfiles[$0]?.isActive == true }
        } else {
            activeDays = Array(1...7)
        }
        guard !activeDays.isEmpty else { return nil }
        if activeDays.count == 7 { return "\(shortDayLabel(1))–\(shortDayLabel(7))" }
        if activeDays == [6, 7] { return "\(shortDayLabel(6))–\(shortDayLabel(7))" }

        let isContiguous = zip(activeDays, activeDays.dropFirst()).allSatisfy { $1 == $0 + 1 }
        if isContiguous && activeDays.count >= 3, let first = activeDays.first, let last = activeDays.last {
            return "\(shortDayLabel(first))–\(shortDayLabel(last))"
        }
        return activeDays.map(shortDayLabel).joined(separator: ", ")
    }
}

extension FamilyMember {
    /// Analog zu NextAlarmCalculator.kt:47-55:
    /// dayProfiles == nil -> aktiv (true); vorhandenes Dictionary ohne Key für isoDow -> pausiert (false).
    func isDayProfileActive(isoDow: Int) -> Bool {
        dayProfiles.map { $0[isoDow]?.isActive ?? false } ?? true
    }

    func referenceWakeProfile(preferredDay: Int) -> DayProfile? {
        guard let profiles = dayProfiles else {
            return DayProfile(
                isActive: true,
                earliestWakeUp: earliestWakeUp,
                latestWakeUp: latestWakeUp,
                bathroomDurationMinutes: bathroomDurationMinutes,
                wantsBreakfast: wantsBreakfast,
                leaveHomeTime: leaveHomeTime,
                isSimpleMode: isSimpleMode,
                breakfastDurationMinutes: breakfastDurationMinutes
            )
        }
        if let preferred = profiles[preferredDay], preferred.isActive {
            return preferred
        }
        return (1...7).compactMap { profiles[$0] }.first { $0.isActive }
    }
}

enum TooltipGate {
    static func activeKey(tooltipsEnabled: Bool, candidates: [(String, Bool)]) -> String? {
        guard tooltipsEnabled else { return nil }
        return candidates.first { !$0.1 }?.0
    }
}

// MARK: - MemberSchedule
struct MemberSchedule: Identifiable {
    var id: String { member.id }
    var member: FamilyMember
    var wakeUpTime: DateComponents
    var bathroomStart: DateComponents
    var bathroomEnd: DateComponents
    var bufferAfter: Int = 0
}

// MARK: - FamilySchedule
struct FamilySchedule {
    var memberSchedules: [MemberSchedule]
    var breakfastTime: DateComponents?
    var isValid: Bool
    var scheduleMessage: ScheduleMessage
    var targetDate: Date?  // Datum für das der Schedule berechnet wurde (nil = heute)
}

// MARK: - ScheduleMessage
enum ScheduleMessage: Equatable {
    case optimal
    case noActiveSchedule
    case noActiveMembers
    case noValidScheduleFound
    case memberConflict(String)
    case timeAdjusted(Int)
    case breakfastReduced(Int)
    case breakfastAndTimeAdjusted(Int, Int)
    case bufferReduced(Int, Int)
    case memberLimitExceeded(Int, Int)
}

// MARK: - DateComponents Helpers
extension DateComponents {
    var asDate: Date? {
        Calendar.current.date(from: self)
    }

    func formatted(_ format: String? = nil) -> String {
        var cal = Calendar.current
        cal.timeZone = TimeZone.current
        guard let date = cal.date(from: self) else { return "--:--" }
        let f = DateFormatter()
        f.locale = LanguageManager.shared.currentLocale
        if let format = format {
            f.dateFormat = format
        } else {
            f.timeStyle = .short
        }
        return f.string(from: date)
    }

    static func from(hour: Int, minute: Int) -> DateComponents {
        DateComponents(hour: hour, minute: minute)
    }

    var totalMinutes: Int {
        (hour ?? 0) * 60 + (minute ?? 0)
    }

    static func < (lhs: DateComponents, rhs: DateComponents) -> Bool {
        lhs.totalMinutes < rhs.totalMinutes
    }

    /// Parse "HH:mm" string to DateComponents (matches KMP LocalTime.toString() format)
    static func fromTimeString(_ str: String) -> DateComponents? {
        let parts = str.split(separator: ":")
        guard parts.count >= 2,
              let h = Int(parts[0]),
              let m = Int(parts[1]) else { return nil }
        return DateComponents(hour: h, minute: m)
    }

    /// Convert to "HH:mm" string (matches KMP LocalTime.toString() format)
    func toTimeString() -> String {
        let h = hour ?? 0
        let m = minute ?? 0
        return String(format: "%02d:%02d", h, m)
    }
}
