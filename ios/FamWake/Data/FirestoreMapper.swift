import Foundation
import FirebaseFirestore

// MARK: - Firestore ↔ FamilyMember Mapping
// Mirrors shared/androidMain/.../data/FamilyMemberMapper.kt
// Firestore stores times as "HH:mm" strings (e.g. "06:00") via KMP LocalTime.toString()

extension FamilyMember {

    /// Parse a Firestore document into a FamilyMember
    static func fromFirestore(_ data: [String: Any], id: String) -> FamilyMember {
        let name = data["name"] as? String ?? ""

        let earliest = DateComponents.fromTimeString(data["earliestWakeUp"] as? String ?? "06:00")
            ?? .from(hour: 6, minute: 0)
        let latest = DateComponents.fromTimeString(data["latestWakeUp"] as? String ?? "07:30")
            ?? .from(hour: 7, minute: 30)

        let bathroom = (data["bathroomDurationMinutes"] as? NSNumber)?.intValue ?? 20
        let breakfast = data["wantsBreakfast"] as? Bool ?? true
        let breakfastDuration = (data["breakfastDurationMinutes"] as? NSNumber)?.intValue
        let paused = data["isPaused"] as? Bool ?? false
        let awake = data["isAwakeToday"] as? Bool ?? false
        let resetDate = data["lastResetDate"] as? String ?? ""
        let seqOrder = (data["sequenceOrder"] as? NSNumber)?.intValue ?? 0

        let claimedUid = data["claimedByUserId"] as? String
        let claimedName = data["claimedByUserName"] as? String
        let claimedDevice = data["claimedByDeviceId"] as? String
        let alarmEnabled = data["deviceAlarmEnabled"] as? Bool

        // Leave home time
        let leaveHome = (data["leaveHomeTime"] as? String).flatMap { DateComponents.fromTimeString($0) }

        // Timestamps – can be Timestamp or Number
        let createdAt: Double? = parseTimestamp(data["createdAt"])
        let lastUpdated: Double? = parseTimestamp(data["lastUpdatedAt"])

        let dayProfiles = parseDayProfiles(data["dayProfiles"])
        let isSimple = data["isSimpleMode"] as? Bool ?? false

        // Snooze-State (Firestore Timestamp → Date)
        let snoozeUntil: Date? = (data["snoozeUntil"] as? Timestamp)?.dateValue()
        let snoozeCount = (data["snoozeCount"] as? NSNumber)?.intValue ?? 0

        return FamilyMember(
            id: id,
            name: name,
            earliestWakeUp: earliest,
            latestWakeUp: latest,
            bathroomDurationMinutes: bathroom,
            wantsBreakfast: breakfast,
            leaveHomeTime: leaveHome,
            isPaused: paused,
            isAwakeToday: awake,
            lastResetDate: resetDate,
            claimedByUserId: claimedUid,
            claimedByUserName: claimedName,
            claimedByDeviceId: claimedDevice,
            sequenceOrder: seqOrder,
            createdAt: createdAt,
            lastUpdatedAt: lastUpdated,
            deviceAlarmEnabled: alarmEnabled,
            dayProfiles: dayProfiles,
            isSimpleMode: isSimple,
            snoozeUntil: snoozeUntil,
            snoozeCount: snoozeCount,
            breakfastDurationMinutes: breakfastDuration
        )
    }

    /// Convert FamilyMember to Firestore-compatible dictionary
    func toFirestoreMap() -> [String: Any] {
        var data: [String: Any] = [
            "name": name,
            "earliestWakeUp": earliestWakeUp.toTimeString(),
            "latestWakeUp": latestWakeUp.toTimeString(),
            "bathroomDurationMinutes": bathroomDurationMinutes,
            "wantsBreakfast": wantsBreakfast,
            "isPaused": isPaused,
            "isAwakeToday": isAwakeToday,
            "lastResetDate": lastResetDate,
            "sequenceOrder": sequenceOrder,
            "createdAt": createdAt.map { Timestamp(date: Date(timeIntervalSince1970: $0 / 1000.0)) } ?? FieldValue.serverTimestamp(),
            "lastUpdatedAt": FieldValue.serverTimestamp(),
            "isSimpleMode": isSimpleMode,
            "snoozeCount": snoozeCount
        ]

        if let leave = leaveHomeTime {
            data["leaveHomeTime"] = leave.toTimeString()
        }

        if let bDur = breakfastDurationMinutes {
            data["breakfastDurationMinutes"] = bDur
        }

        if let uid = claimedByUserId { data["claimedByUserId"] = uid }
        if let uname = claimedByUserName { data["claimedByUserName"] = uname }
        if let deviceId = claimedByDeviceId { data["claimedByDeviceId"] = deviceId }
        if let alarmEnabled = deviceAlarmEnabled { data["deviceAlarmEnabled"] = alarmEnabled }

        if let snooze = snoozeUntil {
            data["snoozeUntil"] = Timestamp(date: snooze)
        }

        // Day profiles
        if let profiles = dayProfiles {
            var dpData: [String: Any] = [:]
            for (day, profile) in profiles {
                var profileDict: [String: Any] = [
                    "isActive": profile.isActive,
                    "earliestWakeUp": profile.earliestWakeUp.toTimeString(),
                    "latestWakeUp": profile.latestWakeUp.toTimeString(),
                    "bathroomDurationMinutes": profile.bathroomDurationMinutes,
                    "wantsBreakfast": profile.wantsBreakfast,
                    "isSimpleMode": profile.isSimpleMode
                ]
                if let leaveHome = profile.leaveHomeTime {
                    profileDict["leaveHomeTime"] = leaveHome.toTimeString()
                }
                if let buffer = profile.bufferMinutes {
                    profileDict["bufferMinutes"] = buffer
                }
                if let bDur = profile.breakfastDurationMinutes {
                    profileDict["breakfastDurationMinutes"] = bDur
                }
                if let seq = profile.sequenceOrder {
                    profileDict["sequenceOrder"] = seq
                }
                if let shift = profile.shiftName {
                    profileDict["shiftName"] = shift
                }
                dpData["\(day)"] = profileDict
            }
            data["dayProfiles"] = dpData
        }

        return data
    }

    /// Teil-Update für fremd-geclaimte Profile (ohne Identitäts-, Claim-, deviceAlarmEnabled- oder Server-Felder)
    func toCoordinativeUpdateData() -> [String: Any] {
        var data = toFirestoreMap()
        data.removeValue(forKey: "name")
        data.removeValue(forKey: "claimedByUserId")
        data.removeValue(forKey: "claimedByUserName")
        data.removeValue(forKey: "claimedByDeviceId")
        data.removeValue(forKey: "deviceAlarmEnabled")
        data.removeValue(forKey: "createdAt")
        return data
    }

    /// Teil-Update für eigene oder ungeclaimte Profile (bewahrt createdAt, soundUri, systemResetAt)
    func toOwnerOrUnclaimedUpdateData() -> [String: Any] {
        var data = toFirestoreMap()
        data.removeValue(forKey: "createdAt")
        return data
    }
}

// MARK: - Private Helpers

private func parseTimestamp(_ raw: Any?) -> Double? {
    switch raw {
    case let ts as Timestamp:
        return Double(ts.seconds) * 1000.0
    case let num as NSNumber:
        return num.doubleValue
    default:
        return nil
    }
}

private func parseDayProfiles(_ raw: Any?) -> [Int: DayProfile]? {
    guard let dpData = raw as? [String: Any] else { return nil }
    var result: [Int: DayProfile] = [:]
    for (key, val) in dpData {
        guard let day = Int(key), let dp = val as? [String: Any] else { continue }
        let active = dp["isActive"] as? Bool ?? true
        let earliest = DateComponents.fromTimeString(dp["earliestWakeUp"] as? String ?? "06:00")
            ?? .from(hour: 6, minute: 0)
        let latest = DateComponents.fromTimeString(dp["latestWakeUp"] as? String ?? "07:30")
            ?? .from(hour: 7, minute: 30)
        let bathroom = (dp["bathroomDurationMinutes"] as? NSNumber)?.intValue ?? 20
        let breakfast = dp["wantsBreakfast"] as? Bool ?? true
        let leave = (dp["leaveHomeTime"] as? String).flatMap { DateComponents.fromTimeString($0) }
        let buffer = (dp["bufferMinutes"] as? NSNumber)?.intValue
        let simpleMode = dp["isSimpleMode"] as? Bool ?? false
        let seq = (dp["sequenceOrder"] as? NSNumber)?.intValue
        let breakfastDuration = (dp["breakfastDurationMinutes"] as? NSNumber)?.intValue
        let shiftName = dp["shiftName"] as? String

        result[day] = DayProfile(
            isActive: active,
            earliestWakeUp: earliest,
            latestWakeUp: latest,
            bathroomDurationMinutes: bathroom,
            wantsBreakfast: breakfast,
            leaveHomeTime: leave,
            bufferMinutes: buffer,
            isSimpleMode: simpleMode,
            sequenceOrder: seq,
            breakfastDurationMinutes: breakfastDuration,
            shiftName: shiftName
        )
    }
    return result.isEmpty ? nil : result
}
