import XCTest
@testable import FamWake

final class SchedulerTests: XCTestCase {

    private let scheduler = Scheduler()

    private func makeMember(
        id: String = "m1",
        name: String = "Test",
        earliest: (Int, Int) = (6, 0),
        latest: (Int, Int) = (7, 30),
        duration: Int = 20,
        breakfast: Bool = true,
        leave: (Int, Int)? = nil,
        isPaused: Bool = false,
        breakfastDuration: Int? = nil
    ) -> FamilyMember {
        FamilyMember(
            id: id,
            name: name,
            earliestWakeUp: DateComponents(hour: earliest.0, minute: earliest.1),
            latestWakeUp: DateComponents(hour: latest.0, minute: latest.1),
            bathroomDurationMinutes: duration,
            wantsBreakfast: breakfast,
            leaveHomeTime: leave.map { DateComponents(hour: $0.0, minute: $0.1) },
            isPaused: isPaused,
            breakfastDurationMinutes: breakfastDuration
        )
    }

    func testEmptyMembers_returnsNoActiveMembers() {
        let result = scheduler.calculateIdealSchedule(members: [])
        XCTAssertTrue(result.memberSchedules.isEmpty)
        XCTAssertEqual(result.scheduleMessage, .noActiveMembers)
    }

    func testAllPaused_returnsNoActiveMembers() {
        let members = [
            makeMember(id: "m1", isPaused: true),
            makeMember(id: "m2", isPaused: true)
        ]
        let result = scheduler.calculateIdealSchedule(members: members)
        XCTAssertEqual(result.scheduleMessage, .noActiveMembers)
    }

    func testSingleMember_producesOptimalSchedule() {
        let member = makeMember(id: "m1")
        let result = scheduler.calculateIdealSchedule(members: [member])
        XCTAssertTrue(result.isValid)
        XCTAssertEqual(result.scheduleMessage, .optimal)
        XCTAssertEqual(result.memberSchedules.count, 1)
    }

    func testTwoMembers_noConflict_producesOptimalSchedule() {
        let members = [
            makeMember(id: "m1", earliest: (6, 0), latest: (7, 0), duration: 20, breakfast: false),
            makeMember(id: "m2", earliest: (7, 0), latest: (8, 0), duration: 20, breakfast: false)
        ]
        let result = scheduler.calculateIdealSchedule(members: members, breakfastDurationMinutes: 0)
        XCTAssertTrue(result.isValid)
        XCTAssertEqual(result.scheduleMessage, .optimal)
        XCTAssertEqual(result.memberSchedules.count, 2)
    }

    func testPausedMembers_areIgnored() {
        let members = [
            makeMember(id: "m1", isPaused: false),
            makeMember(id: "m2", isPaused: true)
        ]
        let result = scheduler.calculateIdealSchedule(members: members)
        XCTAssertTrue(result.isValid)
        XCTAssertEqual(result.memberSchedules.count, 1)
        XCTAssertEqual(result.memberSchedules.first?.member.id, "m1")
    }

    func testMemberLimit_max6Active() {
        let members = (1...8).map { i in
            makeMember(id: "m\(i)", name: "M\(i)", earliest: (5, 0), latest: (8, 0), duration: 10, breakfast: false)
        }
        let result = scheduler.calculateIdealSchedule(members: members, breakfastDurationMinutes: 0)
        XCTAssertLessThanOrEqual(result.memberSchedules.count, 6)
    }

    func testBuffer_appliesGapBetweenMembers() {
        let members = [
            makeMember(id: "m1", earliest: (6, 0), latest: (7, 0), duration: 15, breakfast: false),
            makeMember(id: "m2", earliest: (7, 0), latest: (8, 0), duration: 15, breakfast: false)
        ]
        let result = scheduler.calculateIdealSchedule(members: members, breakfastDurationMinutes: 0, globalBufferMinutes: 5)
        XCTAssertTrue(result.isValid)
        XCTAssertEqual(result.memberSchedules.count, 2)

        let m1End = result.memberSchedules[0].bathroomEnd
        let m2Start = result.memberSchedules[1].wakeUpTime

        let m1EndMin = (m1End.hour ?? 0) * 60 + (m1End.minute ?? 0)
        let m2StartMin = (m2Start.hour ?? 0) * 60 + (m2Start.minute ?? 0)
        XCTAssertGreaterThanOrEqual(m2StartMin - m1EndMin, 5, "m2 must start at least 5 minutes after m1 bathroom end")
    }

    func testIndividualBreakfastDuration_respectedInSchedule() {
        let m1 = makeMember(
            id: "m1",
            earliest: (6, 0),
            latest: (7, 30),
            duration: 20,
            breakfast: true,
            leave: (7, 30),
            breakfastDuration: 15
        )
        let result = scheduler.calculateIdealSchedule(members: [m1], breakfastDurationMinutes: 30)
        XCTAssertTrue(result.isValid)
        XCTAssertEqual(result.memberSchedules[0].wakeUpTime.hour, 6)
        XCTAssertEqual(result.memberSchedules[0].wakeUpTime.minute, 55)
        XCTAssertEqual(result.memberSchedules[0].bathroomEnd.hour, 7)
        XCTAssertEqual(result.memberSchedules[0].bathroomEnd.minute, 15)
    }

    func testLateEveningShift_calculatesWithoutHourOverflow() {
        let m1 = makeMember(
            id: "m1",
            earliest: (23, 0),
            latest: (23, 45),
            duration: 30,
            breakfast: false,
            leave: nil
        )
        let result = scheduler.calculateIdealSchedule(members: [m1], breakfastDurationMinutes: 0)
        XCTAssertTrue(result.isValid)
        XCTAssertEqual(result.memberSchedules.count, 1)
        let bathEnd = result.memberSchedules[0].bathroomEnd
        XCTAssertLessThan(bathEnd.hour ?? 0, 24, "Hour must always be < 24")
    }

    func testSimpleModeMember_doesNotMaskConflictBetweenBathroomUsers() {
        let m1 = makeMember(id: "m1", name: "Anna", earliest: (6, 55), latest: (7, 0), duration: 40, breakfast: false)
        var mSimple = makeMember(id: "m2", name: "Kind", earliest: (7, 0), latest: (7, 0), duration: 0, breakfast: false)
        mSimple.isSimpleMode = true
        let m3 = makeMember(id: "m3", name: "Ben", earliest: (6, 55), latest: (7, 0), duration: 40, breakfast: false)

        let result = scheduler.calculateIdealSchedule(members: [m1, mSimple, m3], breakfastDurationMinutes: 0)
        XCTAssertFalse(result.isValid, "Conflict between bathroom users must not be masked by a SimpleMode member")
    }

    func testActiveSnooze_allowsTemporaryForwardShiftAcrossSimpleModeMember() {
        var m1 = makeMember(id: "m1", name: "Snoozer", earliest: (6, 50), latest: (6, 50), duration: 20, breakfast: false)
        m1.snoozeUntil = Date().addingTimeInterval(300)
        m1.snoozeCount = 2
        var mSimple = makeMember(id: "m2", name: "Simple", earliest: (7, 0), latest: (7, 0), duration: 0, breakfast: false)
        mSimple.isSimpleMode = true
        let m3 = makeMember(id: "m3", name: "Nachfolger", earliest: (6, 40), latest: (7, 0), duration: 20, breakfast: false)

        let result = scheduler.calculateIdealSchedule(members: [m1, mSimple, m3], breakfastDurationMinutes: 0)
        XCTAssertTrue(result.isValid)
        XCTAssertEqual(result.memberSchedules[2].wakeUpTime.hour, 7)
        XCTAssertEqual(result.memberSchedules[2].wakeUpTime.minute, 10)
    }

    func testEarlyShift_customIndividualBreakfastDuration_allowsBeforeFourAm() {
        let earlyBird = makeMember(
            id: "early1",
            earliest: (2, 0),
            latest: (3, 0),
            duration: 20,
            breakfast: true,
            leave: (3, 30),
            breakfastDuration: 15
        )
        let result = scheduler.calculateIdealSchedule(members: [earlyBird], breakfastDurationMinutes: 30)
        XCTAssertTrue(result.isValid)
        XCTAssertEqual(result.memberSchedules[0].bathroomEnd.hour, 3)
        XCTAssertEqual(result.memberSchedules[0].bathroomEnd.minute, 15)
        XCTAssertEqual(result.memberSchedules[0].wakeUpTime.hour, 2)
        XCTAssertEqual(result.memberSchedules[0].wakeUpTime.minute, 55)
    }

    func testSimpleModeIntermediary_preservesBufferBetweenBathroomUsers() {
        var m1 = makeMember(id: "m1", name: "User A", earliest: (6, 0), latest: (7, 0), duration: 30, breakfast: false)
        m1.dayProfiles = [1: DayProfile(bufferMinutes: 10)]

        var m2 = makeMember(id: "m2", name: "Simple User", earliest: (6, 30), latest: (6, 30), duration: 0, breakfast: false)
        m2.isSimpleMode = true

        let m3 = makeMember(id: "m3", name: "User B", earliest: (6, 40), latest: (6, 40), duration: 20, breakfast: false)

        let result = scheduler.calculateIdealSchedule(members: [m1, m2, m3], breakfastDurationMinutes: 0, globalBufferMinutes: 5)
        XCTAssertTrue(result.isValid)
        let s1 = result.memberSchedules.first { $0.member.id == "m1" }!
        let s3 = result.memberSchedules.first { $0.member.id == "m3" }!
        XCTAssertEqual(s3.wakeUpTime.hour, 6)
        XCTAssertEqual(s3.wakeUpTime.minute, 40)
        let s1EndMinutes = (s1.bathroomEnd.hour ?? 0) * 60 + (s1.bathroomEnd.minute ?? 0)
        XCTAssertLessThanOrEqual(s1EndMinutes, 6 * 60 + 30)
    }

    func testGoldenMaster_threeMembers_deterministicScheduleParity() {
        let m1 = makeMember(
            id: "m1",
            name: "Papa",
            earliest: (6, 15),
            latest: (7, 0),
            duration: 20,
            breakfast: true,
            leave: (7, 45),
            breakfastDuration: 15
        )
        let m2 = makeMember(
            id: "m2",
            name: "Mama",
            earliest: (6, 30),
            latest: (7, 15),
            duration: 25,
            breakfast: true,
            leave: (7, 45),
            breakfastDuration: 20
        )
        let m3 = makeMember(
            id: "m3",
            name: "Kind",
            earliest: (7, 0),
            latest: (7, 30),
            duration: 15,
            breakfast: false,
            leave: (8, 0)
        )
        let result = scheduler.calculateIdealSchedule(members: [m1, m2, m3], breakfastDurationMinutes: 20, globalBufferMinutes: 5)
        XCTAssertTrue(result.isValid)
        XCTAssertEqual(result.memberSchedules[0].wakeUpTime.hour, 6)
        XCTAssertEqual(result.memberSchedules[0].wakeUpTime.minute, 35)
        XCTAssertEqual(result.memberSchedules[0].bathroomEnd.hour, 6)
        XCTAssertEqual(result.memberSchedules[0].bathroomEnd.minute, 55)

        XCTAssertEqual(result.memberSchedules[1].wakeUpTime.hour, 7)
        XCTAssertEqual(result.memberSchedules[1].wakeUpTime.minute, 0)
        XCTAssertEqual(result.memberSchedules[1].bathroomEnd.hour, 7)
        XCTAssertEqual(result.memberSchedules[1].bathroomEnd.minute, 25)

        XCTAssertEqual(result.memberSchedules[2].wakeUpTime.hour, 7)
        XCTAssertEqual(result.memberSchedules[2].wakeUpTime.minute, 30)
        XCTAssertEqual(result.memberSchedules[2].bathroomEnd.hour, 7)
        XCTAssertEqual(result.memberSchedules[2].bathroomEnd.minute, 45)

        XCTAssertEqual(result.breakfastTime?.hour, 7)
        XCTAssertEqual(result.breakfastTime?.minute, 25)
    }

    func testNightShiftMidnightWrap_preservesWakeUpAndIsValid() {
        let m = makeMember(
            id: "m1",
            name: "NightOwl",
            earliest: (22, 0),
            latest: (23, 0),
            duration: 30,
            breakfast: false,
            leave: (0, 15)
        )
        let result = scheduler.calculateIdealSchedule(members: [m])
        XCTAssertTrue(result.isValid)
        XCTAssertEqual(result.scheduleMessage, .optimal)
        XCTAssertEqual(result.memberSchedules.first?.wakeUpTime.hour, 23)
        XCTAssertEqual(result.memberSchedules.first?.wakeUpTime.minute, 0)
        XCTAssertEqual(result.memberSchedules.first?.bathroomEnd.hour, 23)
        XCTAssertEqual(result.memberSchedules.first?.bathroomEnd.minute, 30)
    }

    func testCrossPlatformSchedulerVectors() throws {
        let testFile = URL(fileURLWithPath: #filePath)
        let repoRoot = testFile.deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        let vectorsURL = repoRoot.appendingPathComponent("test-vectors/scheduler_cases.json")
        guard FileManager.default.fileExists(atPath: vectorsURL.path) else {
            return
        }
        let data = try Data(contentsOf: vectorsURL)
        let json = try JSONSerialization.jsonObject(with: data) as? [String: Any]
        let cases = json?["cases"] as? [[String: Any]] ?? []
        XCTAssertFalse(cases.isEmpty)

        func parseTime(_ str: String) -> DateComponents {
            let parts = str.split(separator: ":").compactMap { Int($0) }
            return DateComponents(hour: parts[0], minute: parts[1])
        }

        func fmt(_ dc: DateComponents) -> String {
            String(format: "%02d:%02d", dc.hour ?? 0, dc.minute ?? 0)
        }

        func msgName(_ msg: ScheduleMessage) -> String {
            switch msg {
            case .optimal: return "OptimalPlan"
            case .noActiveMembers: return "NoActiveMembers"
            case .noActiveSchedule: return "NoActiveSchedule"
            case .memberConflict: return "MemberConflict"
            case .noValidScheduleFound: return "NoValidScheduleFound"
            case .bufferReduced: return "BufferReduced"
            case .timeAdjusted: return "TimeAdjusted"
            case .breakfastReduced: return "BreakfastReduced"
            case .breakfastAndTimeAdjusted: return "BreakfastAndTimeAdjusted"
            case .memberLimitExceeded: return "MemberLimitExceeded"
            }
        }

        for c in cases {
            let name = c["name"] as? String ?? ""
            let breakfastDur = c["breakfastDurationMinutes"] as? Int ?? 30
            let bufferMin = c["globalBufferMinutes"] as? Int ?? 0
            let membersArr = c["members"] as? [[String: Any]] ?? []
            let members: [FamilyMember] = membersArr.map { m in
                let earliest = parseTime(m["earliestWakeUp"] as? String ?? "06:00")
                let latest = parseTime(m["latestWakeUp"] as? String ?? "07:30")
                let leave = (m["leaveHomeTime"] as? String).map(parseTime)
                var member = FamilyMember(
                    id: m["id"] as? String ?? "",
                    name: m["name"] as? String ?? "",
                    earliestWakeUp: earliest,
                    latestWakeUp: latest,
                    bathroomDurationMinutes: m["bathroomDurationMinutes"] as? Int ?? 20,
                    wantsBreakfast: m["wantsBreakfast"] as? Bool ?? false,
                    leaveHomeTime: leave,
                    isPaused: m["isPaused"] as? Bool ?? false,
                    isSimpleMode: m["isSimpleMode"] as? Bool ?? false
                )
                if m["hasSnooze"] as? Bool == true {
                    member.snoozeUntil = Date()
                }
                return member
            }

            let result = scheduler.calculateIdealSchedule(
                members: members,
                breakfastDurationMinutes: breakfastDur,
                globalBufferMinutes: bufferMin
            )
            let expected = c["expected"] as? [String: Any] ?? [:]
            XCTAssertEqual(result.isValid, expected["isValid"] as? Bool, "[\(name)] isValid")
            XCTAssertEqual(msgName(result.scheduleMessage), expected["scheduleMessage"] as? String, "[\(name)] message")
            let expBreakfast = expected["breakfastTime"] as? String
            XCTAssertEqual(result.breakfastTime.map(fmt), expBreakfast, "[\(name)] breakfastTime")

            let expSchedules = expected["memberSchedules"] as? [[String: Any]] ?? []
            XCTAssertEqual(result.memberSchedules.count, expSchedules.count, "[\(name)] count")
            for exp in expSchedules {
                let mid = exp["memberId"] as? String ?? ""
                let actual = result.memberSchedules.first { $0.member.id == mid }
                XCTAssertNotNil(actual, "[\(name)] missing \(mid)")
                if let actual {
                    XCTAssertEqual(fmt(actual.wakeUpTime), exp["wakeUpTime"] as? String, "[\(name)] wakeUp \(mid)")
                    XCTAssertEqual(fmt(actual.bathroomStart), exp["bathroomStartTime"] as? String, "[\(name)] bathStart \(mid)")
                    XCTAssertEqual(fmt(actual.bathroomEnd), exp["bathroomEndTime"] as? String, "[\(name)] bathEnd \(mid)")
                    XCTAssertEqual(actual.bufferAfter, exp["bufferAfter"] as? Int ?? 0, "[\(name)] buffer \(mid)")
                }
            }
        }
    }

    func testResolveAlarmTargetDate_missingWeekdayInDayProfiles_skipsToNextActiveDay() {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(secondsFromGMT: 0)!
        let saturday = cal.date(from: DateComponents(year: 2026, month: 9, day: 12, hour: 0, minute: 0))!
        let sunday = cal.date(byAdding: .day, value: 1, to: saturday)!
        let monday = cal.date(byAdding: .day, value: 2, to: saturday)!
        let nowOnSaturday = cal.date(byAdding: .hour, value: 6, to: saturday)!

        var member = makeMember(id: "m1", earliest: (6, 30), latest: (7, 30), duration: 20, breakfast: false, leave: (8, 0))
        member.dayProfiles = [1: DayProfile(isActive: true)]

        let resolved = Scheduler.resolveAlarmTargetDate(
            rawMembers: [member],
            myMemberId: "m1",
            todayScheduleForGrace: FamilySchedule(memberSchedules: [], breakfastTime: nil, isValid: true, scheduleMessage: .noActiveSchedule),
            searchStartDate: saturday,
            today: saturday,
            tomorrow: sunday,
            now: nowOnSaturday,
            calendar: cal,
            resolveAlarmDate: { dc, date in
                cal.date(bySettingHour: dc.hour ?? 0, minute: dc.minute ?? 0, second: 0, of: date)
            }
        )
        XCTAssertEqual(resolved, monday)
    }

    func testResolveAlarmTargetDate_nilDayProfiles_treatsDayAsActive() {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(secondsFromGMT: 0)!
        let saturday = cal.date(from: DateComponents(year: 2026, month: 9, day: 12, hour: 0, minute: 0))!
        let sunday = cal.date(byAdding: .day, value: 1, to: saturday)!
        let nowOnSaturday = cal.date(byAdding: .hour, value: 6, to: saturday)!

        let member = makeMember(id: "m1", earliest: (6, 30), latest: (7, 30), duration: 20, breakfast: false, leave: (8, 0))
        let todaySched = scheduler.calculateIdealSchedule(members: [member])

        let resolved = Scheduler.resolveAlarmTargetDate(
            rawMembers: [member],
            myMemberId: "m1",
            todayScheduleForGrace: todaySched,
            searchStartDate: saturday,
            today: saturday,
            tomorrow: sunday,
            now: nowOnSaturday,
            calendar: cal,
            resolveAlarmDate: { dc, date in
                cal.date(bySettingHour: dc.hour ?? 0, minute: dc.minute ?? 0, second: 0, of: date)
            }
        )
        XCTAssertEqual(resolved, saturday)
    }
}

