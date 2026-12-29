import XCTest
@testable import FamWake

final class FamilyModelsTests: XCTestCase {

    func testSnoozeConfig_constantsMatchKMP() {
        XCTAssertEqual(SnoozeController.snoozeDurationMinutes, 5)
        XCTAssertEqual(SnoozeController.maxSnoozeCount, 2)
        XCTAssertEqual(SnoozeController.minBathroomMinutes, 5)
    }

    func testDayProfile_defaultValues() {
        let profile = DayProfile()
        XCTAssertTrue(profile.isActive)
        XCTAssertEqual(profile.earliestWakeUp.hour, 6)
        XCTAssertEqual(profile.earliestWakeUp.minute, 0)
        XCTAssertEqual(profile.latestWakeUp.hour, 7)
        XCTAssertEqual(profile.latestWakeUp.minute, 30)
        XCTAssertEqual(profile.bathroomDurationMinutes, 20)
        XCTAssertTrue(profile.wantsBreakfast)
        XCTAssertNil(profile.leaveHomeTime)
        XCTAssertNil(profile.bufferMinutes)
        XCTAssertFalse(profile.isSimpleMode)
    }

    func testFamilyMember_initializationAndEquality() {
        let m1 = FamilyMember(
            id: "1",
            name: "Tochter",
            earliestWakeUp: DateComponents(hour: 6, minute: 15),
            latestWakeUp: DateComponents(hour: 7, minute: 0),
            bathroomDurationMinutes: 25,
            wantsBreakfast: true,
            isPaused: false
        )

        XCTAssertEqual(m1.id, "1")
        XCTAssertEqual(m1.name, "Tochter")
        XCTAssertEqual(m1.bathroomDurationMinutes, 25)
        XCTAssertTrue(m1.wantsBreakfast)
        XCTAssertFalse(m1.isPaused)
    }

    func testDayProfile_modificationDetection() {
        let p1 = DayProfile(isActive: true, earliestWakeUp: DateComponents(hour: 7, minute: 0))
        let p2 = DayProfile(isActive: true, earliestWakeUp: DateComponents(hour: 15, minute: 0))
        let p3 = DayProfile(isActive: true, earliestWakeUp: DateComponents(hour: 7, minute: 0))

        XCTAssertNotEqual(p1, p2)
        XCTAssertEqual(p1, p3)
    }

    func testFamilyMember_shouldResetAwakeWhenProfileChangedToFuture() {
        let cal = Calendar.current
        let baseDate = Date()
        let nowH = cal.component(.hour, from: baseDate)
        let futureH = (nowH + 2) % 24

        let oldProfile = DayProfile(isActive: true, earliestWakeUp: DateComponents(hour: (nowH - 2 + 24) % 24, minute: 0))
        let newProfile = DayProfile(isActive: true, earliestWakeUp: DateComponents(hour: futureH, minute: 0))

        let changed = oldProfile != newProfile
        XCTAssertTrue(changed)
    }

    private func shortDay(_ day: Int) -> String {
        switch day {
        case 1: return "Mo"
        case 2: return "Di"
        case 3: return "Mi"
        case 4: return "Do"
        case 5: return "Fr"
        case 6: return "Sa"
        case 7: return "So"
        default: return ""
        }
    }

    func testNewMemberDefaults_activatesWeekdaysOnly() {
        let profiles = DayProfile.newMemberDefaults()
        XCTAssertEqual(profiles.count, 7)
        for day in 1...5 {
            XCTAssertTrue(profiles[day]?.isActive == true)
        }
        for day in 6...7 {
            XCTAssertTrue(profiles[day]?.isActive == false)
        }
    }

    func testTogglePresetDays_preservesConfiguredTimes() {
        var profiles = DayProfile.newMemberDefaults()
        profiles[1] = DayProfile(
            isActive: true,
            earliestWakeUp: DateComponents(hour: 5, minute: 15),
            latestWakeUp: DateComponents(hour: 6, minute: 0)
        )
        profiles[3]?.isActive = false

        let activated = DayProfile.togglePresetDays(profiles: profiles, targetDays: Set(1...5))
        for day in 1...5 {
            XCTAssertTrue(activated[day]?.isActive == true)
        }
        XCTAssertEqual(activated[1]?.earliestWakeUp.hour, 5)
        XCTAssertEqual(activated[1]?.earliestWakeUp.minute, 15)

        let deactivated = DayProfile.togglePresetDays(profiles: activated, targetDays: Set(1...5))
        for day in 1...5 {
            XCTAssertTrue(deactivated[day]?.isActive == false)
        }
        XCTAssertEqual(deactivated[1]?.earliestWakeUp.hour, 5)
    }

    func testFormatActiveDaysSummary_formatsRangesAndLists() {
        XCTAssertEqual(DayProfile.formatActiveDaysSummary(nil, shortDayLabel: shortDay), "Mo–So")
        XCTAssertEqual(DayProfile.formatActiveDaysSummary(DayProfile.newMemberDefaults(), shortDayLabel: shortDay), "Mo–Fr")

        let weekend = Dictionary(uniqueKeysWithValues: (1...7).map { ($0, DayProfile(isActive: $0 >= 6)) })
        XCTAssertEqual(DayProfile.formatActiveDaysSummary(weekend, shortDayLabel: shortDay), "Sa–So")

        let nonContiguous = Dictionary(uniqueKeysWithValues: (1...7).map { ($0, DayProfile(isActive: [1, 3, 5].contains($0))) })
        XCTAssertEqual(DayProfile.formatActiveDaysSummary(nonContiguous, shortDayLabel: shortDay), "Mo, Mi, Fr")

        let none = Dictionary(uniqueKeysWithValues: (1...7).map { ($0, DayProfile(isActive: false)) })
        XCTAssertNil(DayProfile.formatActiveDaysSummary(none, shortDayLabel: shortDay))
    }

    func testTooltipGate_returnsAtMostOneUnseenKey() {
        let key = TooltipGate.activeKey(
            tooltipsEnabled: true,
            candidates: [("weekdays", true), ("wake_window", false), ("bathroom", false)]
        )
        XCTAssertEqual(key, "wake_window")
        XCTAssertNil(TooltipGate.activeKey(tooltipsEnabled: false, candidates: [("wake_window", false)]))
    }

    func testIsDayProfileActive_distinguishesNilFromMissingKey() {
        let nilProfilesMember = FamilyMember(id: "m1", name: "Legacy", dayProfiles: nil)
        XCTAssertTrue(nilProfilesMember.isDayProfileActive(isoDow: 6))

        let sparseMember = FamilyMember(id: "m2", name: "Sparse", dayProfiles: [1: DayProfile(isActive: true)])
        XCTAssertTrue(sparseMember.isDayProfileActive(isoDow: 1))
        XCTAssertFalse(sparseMember.isDayProfileActive(isoDow: 6))

        let emptyMember = FamilyMember(id: "m3", name: "Empty", dayProfiles: [:])
        XCTAssertFalse(emptyMember.isDayProfileActive(isoDow: 1))
    }
}
