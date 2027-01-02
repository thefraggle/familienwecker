import Foundation

struct ImportedPlanMember: Equatable {
    let name: String
    let leaveHomeTime: DateComponents
    let bathroomDurationMinutes: Int
    let wantsBreakfast: Bool
    let earliestWakeUp: DateComponents
    let latestWakeUp: DateComponents
}

struct ImportedPlan: Equatable {
    let version: Int
    let globalBufferMinutes: Int
    let breakfastDurationMinutes: Int
    let members: [ImportedPlanMember]

    func toFamilyMembers(idGenerator: (Int) -> String = { _ in UUID().uuidString }) -> [FamilyMember] {
        members.enumerated().map { index, m in
            let profile = DayProfile(
                isActive: true,
                earliestWakeUp: m.earliestWakeUp,
                latestWakeUp: m.latestWakeUp,
                bathroomDurationMinutes: m.bathroomDurationMinutes,
                wantsBreakfast: m.wantsBreakfast,
                leaveHomeTime: m.leaveHomeTime,
                isSimpleMode: false,
                breakfastDurationMinutes: breakfastDurationMinutes
            )
            // Mo–Fr aktiv, Wochenende nicht in Map (= pausiert)
            var dayProfiles: [Int: DayProfile] = [:]
            for day in 1...5 {
                dayProfiles[day] = profile
            }
            return FamilyMember(
                id: idGenerator(index),
                name: m.name,
                earliestWakeUp: m.earliestWakeUp,
                latestWakeUp: m.latestWakeUp,
                bathroomDurationMinutes: m.bathroomDurationMinutes,
                wantsBreakfast: m.wantsBreakfast,
                leaveHomeTime: m.leaveHomeTime,
                isPaused: false,
                isAwakeToday: false,
                sequenceOrder: index,
                dayProfiles: dayProfiles,
                isSimpleMode: false,
                breakfastDurationMinutes: breakfastDurationMinutes
            )
        }
    }
}

/// Zustandsloser Codec für den 1-Klick-Plan-Import aus dem Web-Rechner (#97).
enum PlanImportCodec {
    static let clipboardPrefix = "FWPLAN1:"
    private static let maxPayloadLength = 1024
    private static let allowedBuffers: Set<Int> = [0, 5, 10, 15]

    static func parseClipboardText(_ raw: String?) -> ImportedPlan? {
        guard let trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
            return nil
        }
        if trimmed.uppercased().hasPrefix(clipboardPrefix) {
            let payload = String(trimmed.dropFirst(clipboardPrefix.count)).trimmingCharacters(in: .whitespacesAndNewlines)
            return parsePayload(payload)
        }
        if let queryPayload = extractQueryPayload(from: trimmed) {
            return parsePayload(queryPayload)
        }
        return nil
    }

    static func parse(_ raw: String?) -> ImportedPlan? {
        guard let trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
            return nil
        }
        if trimmed.uppercased().hasPrefix(clipboardPrefix) {
            let payload = String(trimmed.dropFirst(clipboardPrefix.count)).trimmingCharacters(in: .whitespacesAndNewlines)
            return parsePayload(payload)
        }
        if let queryPayload = extractQueryPayload(from: trimmed) {
            return parsePayload(queryPayload)
        }
        return parsePayload(trimmed)
    }

    private static func extractQueryPayload(from raw: String) -> String? {
        guard let url = URL(string: raw),
              let host = url.host?.lowercased(),
              host == "familienwecker.de" || host == "www.familienwecker.de",
              url.path == "/import" || url.path == "/import/",
              let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems,
              let p = items.first(where: { $0.name == "p" })?.value else {
            return nil
        }
        return p
    }

    private static func parsePayload(_ payload: String) -> ImportedPlan? {
        guard !payload.isEmpty, payload.count <= maxPayloadLength else { return nil }
        guard let data = decodeBase64Url(payload) else { return nil }
        guard let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }

        guard let v = strictInt(root["v"]), v == 1 else { return nil }
        guard let buf = strictInt(root["buf"]), allowedBuffers.contains(buf) else { return nil }
        guard let bf = strictInt(root["bf"]), (15...45).contains(bf) else { return nil }
        guard let rawMembers = root["m"] as? [Any], !rawMembers.isEmpty, rawMembers.count <= 6 else { return nil }

        var members: [ImportedPlanMember] = []
        members.reserveCapacity(rawMembers.count)

        for entry in rawMembers {
            guard let arr = entry as? [Any], arr.count == 4 else { return nil }
            guard let rawName = arr[0] as? String else { return nil }
            let name = rawName.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !name.isEmpty, name.count <= 50 else { return nil }

            guard let timeStr = arr[1] as? String else { return nil }
            let timeParts = timeStr.trimmingCharacters(in: .whitespacesAndNewlines).split(separator: ":", omittingEmptySubsequences: false)
            guard timeParts.count == 2,
                  timeParts[0].count == 2, timeParts[1].count == 2,
                  let leaveH = Int(timeParts[0]), let leaveM = Int(timeParts[1]),
                  (0...23).contains(leaveH), (0...59).contains(leaveM) else {
                return nil
            }

            guard let bathMin = strictInt(arr[2]), (0...180).contains(bathMin) else { return nil }
            guard let wantsBf = strictBoolOrFlag(arr[3]) else { return nil }

            let leaveTotalMin = leaveH * 60 + leaveM
            let bDur = wantsBf ? bf : 0
            let latestMin = ((leaveTotalMin - bathMin - bDur) % 1440 + 1440) % 1440
            let earliestMin = max(0, latestMin - 90)

            members.append(
                ImportedPlanMember(
                    name: name,
                    leaveHomeTime: DateComponents(hour: leaveH, minute: leaveM),
                    bathroomDurationMinutes: bathMin,
                    wantsBreakfast: wantsBf,
                    earliestWakeUp: DateComponents(hour: earliestMin / 60, minute: earliestMin % 60),
                    latestWakeUp: DateComponents(hour: latestMin / 60, minute: latestMin % 60)
                )
            )
        }

        return ImportedPlan(version: 1, globalBufferMinutes: buf, breakfastDurationMinutes: bf, members: members)
    }

    private static func strictInt(_ value: Any?) -> Int? {
        guard let num = value as? NSNumber,
              CFGetTypeID(num) != CFBooleanGetTypeID(),
              !CFNumberIsFloatType(num) else {
            return nil
        }
        return num.intValue
    }

    private static func strictBoolOrFlag(_ value: Any?) -> Bool? {
        if let num = value as? NSNumber, CFGetTypeID(num) == CFBooleanGetTypeID() {
            return num.boolValue
        }
        if let flag = strictInt(value), flag == 0 || flag == 1 {
            return flag == 1
        }
        return nil
    }

    private static func decodeBase64Url(_ input: String) -> Data? {
        guard input.allSatisfy({ $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-" || $0 == "_") }) else {
            return nil
        }
        var base64 = input
            .replacingOccurrences(of: "-", with: "+")
            .replacingOccurrences(of: "_", with: "/")
        let rem = base64.count % 4
        if rem == 1 { return nil }
        if rem > 0 {
            base64 += String(repeating: "=", count: 4 - rem)
        }
        return Data(base64Encoded: base64)
    }
}
