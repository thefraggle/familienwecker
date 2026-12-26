import SwiftUI

// MARK: - DayProfile Validation
func validateDayProfile(_ profile: DayProfile) -> [String] {
    var errors: [String] = []
    if profile.isSimpleMode { return errors }
    if profile.latestWakeUp < profile.earliestWakeUp {
        errors.append(L.validationLatestBeforeEarliest)
    }
    let leaveH = profile.leaveHomeTime?.hour ?? 8
    let leaveM = profile.leaveHomeTime?.minute ?? 0
    let latestH = profile.latestWakeUp.hour ?? 7
    let latestM = profile.latestWakeUp.minute ?? 30
    let earliestH = profile.earliestWakeUp.hour ?? 6
    let earliestM = profile.earliestWakeUp.minute ?? 0

    let earliestTotal = earliestH * 60 + earliestM
    var leaveTotal = leaveH * 60 + leaveM
    var bathroomEndTotal = latestH * 60 + latestM + profile.bathroomDurationMinutes

    if leaveTotal < earliestTotal {
        leaveTotal += 24 * 60
    }
    if bathroomEndTotal < earliestTotal {
        bathroomEndTotal += 24 * 60
    }

    if leaveTotal < bathroomEndTotal {
        errors.append(L.validationLeaveTooEarly)
    }
    return errors
}

// MARK: - AddEditMemberView
struct AddEditMemberView: View {
    @EnvironmentObject var familyViewModel: FamilyViewModel
    @Environment(\.colorScheme) private var colorScheme
    var memberId: String?
    var initialDay: Int? = nil
    var onDone: () -> Void

    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }

    @State private var name: String = ""
    @State private var dayProfiles: [Int: DayProfile] = DayProfile.newMemberDefaults()
    @State private var selectedDay: Int = 1
    @State private var showCopyDialog = false
    @State private var showDiscardAlert = false
    @State private var showNameError = false

    @ScaledMetric(relativeTo: .caption) private var chipHeight: CGFloat = 36
    @ScaledMetric(relativeTo: .headline) private var saveButtonHeight: CGFloat = 56

    @State private var initialName: String = ""
    @State private var initialProfiles: [Int: DayProfile] = [:]
    @State private var initialized = false

    var hasChanges: Bool { name != initialName || dayProfiles != initialProfiles }
    var hasAtLeastOneActiveDay: Bool { dayProfiles.values.contains { $0.isActive } }
    var hasAnyError: Bool { dayProfiles.values.filter { $0.isActive }.contains { !validateDayProfile($0).isEmpty } }

    private var activeTooltipKey: String? {
        TooltipGate.activeKey(
            tooltipsEnabled: familyViewModel.tooltipsEnabled,
            candidates: [
                (familyViewModel.tooltipKeyWeekdays, familyViewModel.tooltipWeekdaysSeen),
                (familyViewModel.tooltipKeyWakeWindow, familyViewModel.tooltipWakeWindowSeen),
                (familyViewModel.tooltipKeyBathroom, familyViewModel.tooltipBathroomSeen),
                (familyViewModel.tooltipKeyBuffer, familyViewModel.tooltipBufferSeen)
            ]
        )
    }

    var body: some View {
        ZStack {
            LinearGradient(
                colors: colorScheme == .dark
                    ? [theme.surface, theme.background]
                    : [theme.primaryContainer.opacity(0.5), theme.background],
                startPoint: .top, endPoint: .bottom
            ).ignoresSafeArea()

            ScrollView {
                VStack(spacing: FamWakeSpacing.lg) {
                    if let err = familyViewModel.errorMessage {
                        FamWakeBanner(
                            text: err,
                            severity: .error,
                            onDismiss: { familyViewModel.clearError() }
                        )
                    }

                    FamWakeTextField(
                        label: L.addMemberNameLabel,
                        text: $name,
                        leadingIcon: "person.fill",
                        isError: showNameError,
                        submitLabel: .done
                    )
                    .accessibilityLabel(L.s("accessibility_member_name"))
                    .onChange(of: name) { _, _ in
                        if showNameError { withAnimation { showNameError = false } }
                    }

                    Text(L.addMemberDayProfilesTitle)
                        .font(.headline).fontWeight(.bold)
                        .foregroundStyle(theme.onSurface)
                        .frame(maxWidth: .infinity, alignment: .leading)

                    ViewThatFits(in: .horizontal) {
                        HStack(spacing: 4) {
                            ForEach(1...7, id: \.self) { day in
                                weekdayChip(day)
                            }
                        }
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 4) {
                                ForEach(1...7, id: \.self) { day in
                                    weekdayChip(day)
                                }
                            }
                        }
                    }

                    // 1-Tap-Schnellauswahl (Werktage / Wochenende / Alle)
                    HStack(spacing: FamWakeSpacing.sm) {
                        quickPresetButton(label: "\(L.weekdayShort(1))–\(L.weekdayShort(5))", days: Set(1...5))
                        quickPresetButton(label: "\(L.weekdayShort(6))–\(L.weekdayShort(7))", days: Set(6...7))
                        quickPresetButton(label: "\(L.weekdayShort(1))–\(L.weekdayShort(7))", days: Set(1...7))
                    }

                    if activeTooltipKey == familyViewModel.tooltipKeyWeekdays {
                        TooltipBubble(text: L.tooltipWeekdays) {
                            familyViewModel.markTooltipSeen(familyViewModel.tooltipKeyWeekdays)
                        }
                    }

                    if !hasAtLeastOneActiveDay {
                        FamWakeBanner(
                            text: L.s("main_no_active_schedule"),
                            severity: .warning
                        )
                    }

                    let profile = dayProfiles[selectedDay] ?? DayProfile()
                    DayProfileCard(
                        dayLabel: L.weekday(selectedDay),
                        profile: profile,
                        globalBufferMinutes: familyViewModel.globalBufferMinutes,
                        showTooltipWakeWindow: activeTooltipKey == familyViewModel.tooltipKeyWakeWindow,
                        onDismissWakeWindow: { familyViewModel.markTooltipSeen(familyViewModel.tooltipKeyWakeWindow) },
                        showTooltipBathroom: activeTooltipKey == familyViewModel.tooltipKeyBathroom,
                        onDismissBathroom: { familyViewModel.markTooltipSeen(familyViewModel.tooltipKeyBathroom) },
                        showTooltipBuffer: activeTooltipKey == familyViewModel.tooltipKeyBuffer,
                        onDismissBuffer: { familyViewModel.markTooltipSeen(familyViewModel.tooltipKeyBuffer) },
                        onCopyTapped: { showCopyDialog = true }
                    ) { updated in
                        dayProfiles[selectedDay] = updated
                    }

                    Spacer(minLength: 80)
                }
                .padding(FamWakeSpacing.lg)
            }

            VStack {
                Spacer()
                let isSaveDisabled = hasAnyError
                Button(action: {
                    if name.trimmingCharacters(in: .whitespaces).isEmpty {
                        withAnimation(.easeOut(duration: 0.15)) {
                            showNameError = true
                        }
                        UINotificationFeedbackGenerator().notificationOccurred(.error)
                    } else {
                        saveMember()
                    }
                }) {
                    Text(L.addMemberSubmit)
                        .font(.headline)
                        .foregroundStyle(theme.onPrimary)
                        .frame(maxWidth: .infinity)
                        .frame(minHeight: saveButtonHeight)
                        .background(theme.primary)
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                }
                .buttonStyle(BounceButtonStyle())
                .disabled(isSaveDisabled)
                .opacity(isSaveDisabled ? 0.5 : 1.0)
                .accessibilityLabel(L.s("accessibility_save_member"))
                .padding(16)
                .background(
                    LinearGradient(
                        colors: colorScheme == .dark
                            ? [theme.surface, theme.background]
                            : [theme.primaryContainer.opacity(0.5), theme.background],
                        startPoint: .top, endPoint: .bottom
                    )
                )
            }
        }
        .navigationTitle(memberId == nil ? L.addMemberTitleAdd : L.addMemberTitleEdit)
        .navigationBarTitleDisplayMode(.inline)
        .navigationBarBackButtonHidden(hasChanges)
        .toolbar {
            if hasChanges {
                ToolbarItem(placement: .navigationBarLeading) {
                    Button(action: {
                        showDiscardAlert = true
                    }) {
                        Image(systemName: "chevron.backward")
                            .font(.body.weight(.semibold))
                    }
                    .buttonStyle(.borderless)
                    .foregroundStyle(theme.primary)
                    .accessibilityLabel(L.s("accessibility_discard_changes"))
                }
            }
        }
        .alert(L.unsavedChangesTitle, isPresented: $showDiscardAlert) {
            Button(L.unsavedChangesDiscard, role: .destructive) { onDone() }
            Button(L.unsavedChangesKeep, role: .cancel) {}
        } message: {
            Text(L.unsavedChangesMessage)
        }
        .sheet(isPresented: $showCopyDialog) {
            CopyToOtherDaysSheet(
                sourceDay: selectedDay,
                onCopy: { targets in
                    let sourceProfile = dayProfiles[selectedDay] ?? DayProfile()
                    targets.forEach { day in
                        dayProfiles[day] = sourceProfile
                    }
                }
            )
        }
        .task {
            if !initialized {
                initializeData()
                initialized = true
            }
        }
    }

    @ViewBuilder
    private func quickPresetButton(label: String, days: Set<Int>) -> some View {
        let isPresetActive = days.allSatisfy { dayProfiles[$0]?.isActive == true }
        Button(action: {
            dayProfiles = DayProfile.togglePresetDays(profiles: dayProfiles, targetDays: days)
        }) {
            Text(label)
                .font(.caption.weight(.semibold))
                .foregroundStyle(isPresetActive ? theme.onPrimary : theme.primary)
                .frame(maxWidth: .infinity)
                .frame(minHeight: 34)
                .background(isPresetActive ? theme.primary : theme.primary.opacity(0.08))
                .clipShape(RoundedRectangle(cornerRadius: 10))
                .overlay(
                    RoundedRectangle(cornerRadius: 10)
                        .stroke(isPresetActive ? theme.primary : theme.primary.opacity(0.3), lineWidth: 1)
                )
        }
        .buttonStyle(BounceButtonStyle())
        .accessibilityAddTraits(isPresetActive ? .isSelected : [])
    }

    @ViewBuilder
    private func weekdayChip(_ day: Int) -> some View {
        let profile = dayProfiles[day] ?? DayProfile()
        let isSelected = selectedDay == day
        let isActive = profile.isActive
        let hasError = isActive && !validateDayProfile(profile).isEmpty

        Button(action: { selectedDay = day }) {
            Text(L.weekdayShort(day))
                .font(.caption).fontWeight(.semibold)
                .foregroundStyle(chipTextColor(isSelected: isSelected, isActive: isActive, hasError: hasError))
                .frame(maxWidth: .infinity)
                .frame(minHeight: chipHeight)
                .background(chipBgColor(isSelected: isSelected, isActive: isActive, hasError: hasError))
                .clipShape(RoundedRectangle(cornerRadius: 10))
                .overlay(
                    RoundedRectangle(cornerRadius: 10)
                        .stroke(hasError ? theme.error : Color.clear, lineWidth: 1)
                )
        }
        .accessibilityLabel(isActive ? L.s("accessibility_weekday_active", L.weekday(day)) : L.s("accessibility_weekday_inactive", L.weekday(day)))
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }

    private func chipBgColor(isSelected: Bool, isActive: Bool, hasError: Bool) -> Color {
        if hasError { return isSelected ? theme.error.opacity(0.2) : theme.error.opacity(0.1) }
        if isSelected && isActive { return theme.primary }
        if isSelected { return theme.surfaceVariant }
        if isActive { return theme.surfaceVariant.opacity(0.6) }
        return theme.surfaceVariant.opacity(0.3)
    }

    private func chipTextColor(isSelected: Bool, isActive: Bool, hasError: Bool) -> Color {
        if hasError { return theme.error }
        if isSelected && isActive { return theme.onPrimary }
        if isActive { return theme.onSurface }
        return theme.onSurfaceVariant.opacity(0.5)
    }

    private func currentDayOfWeek() -> Int {
        let weekday = Calendar.current.component(.weekday, from: Date())
        return (weekday + 5) % 7 + 1
    }

    private func initializeData() {
        let allMembers = familyViewModel.members
        if let mid = memberId, let member = allMembers.first(where: { $0.id == mid }) {
            name = member.name
            let profiles = member.dayProfiles ?? [:]
            dayProfiles = profiles.isEmpty ? DayProfile.legacyFallbackDefaults(from: member) : profiles
        } else {
            name = ""
            dayProfiles = DayProfile.newMemberDefaults()
        }
        initialName = name
        initialProfiles = dayProfiles

        if let initDay = initialDay, initDay >= 1, initDay <= 7 {
            selectedDay = initDay
        } else {
            let today = currentDayOfWeek()
            var targetDay = today
            if !(dayProfiles[today]?.isActive ?? false) {
                for offset in 1..<7 {
                    let checkDay = (today - 1 + offset) % 7 + 1
                    if dayProfiles[checkDay]?.isActive ?? false {
                        targetDay = checkDay
                        break
                    }
                }
            }
            selectedDay = targetDay
        }
    }

    private func saveMember() {
        let refProfile = dayProfiles.values.first(where: { $0.isActive }) ?? dayProfiles[1] ?? dayProfiles.values.first ?? DayProfile()

        var memberToSave: FamilyMember
        if let mid = memberId, let existing = familyViewModel.members.first(where: { $0.id == mid }) {
            memberToSave = existing
            memberToSave.name = name.trimmingCharacters(in: .whitespaces)
            memberToSave.earliestWakeUp = refProfile.earliestWakeUp
            memberToSave.latestWakeUp = refProfile.latestWakeUp
            memberToSave.bathroomDurationMinutes = refProfile.bathroomDurationMinutes
            memberToSave.wantsBreakfast = refProfile.wantsBreakfast
            memberToSave.leaveHomeTime = refProfile.leaveHomeTime
            memberToSave.breakfastDurationMinutes = refProfile.breakfastDurationMinutes
            memberToSave.isSimpleMode = refProfile.isSimpleMode
            memberToSave.dayProfiles = dayProfiles
        } else {
            memberToSave = FamilyMember(
                id: UUID().uuidString,
                name: name.trimmingCharacters(in: .whitespaces),
                earliestWakeUp: refProfile.earliestWakeUp,
                latestWakeUp: refProfile.latestWakeUp,
                bathroomDurationMinutes: refProfile.bathroomDurationMinutes,
                wantsBreakfast: refProfile.wantsBreakfast,
                leaveHomeTime: refProfile.leaveHomeTime,
                sequenceOrder: familyViewModel.members.count,
                dayProfiles: dayProfiles,
                isSimpleMode: refProfile.isSimpleMode,
                breakfastDurationMinutes: refProfile.breakfastDurationMinutes
            )
        }

        familyViewModel.addOrUpdateMember(memberToSave)
        ReviewHelper.launchReview()
        onDone()
    }
}

// MARK: - DayProfileCard
private struct DayProfileCard: View {
    @Environment(\.colorScheme) private var colorScheme
    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }

    let dayLabel: String
    var profile: DayProfile
    var globalBufferMinutes: Int
    var showTooltipWakeWindow: Bool = false
    var onDismissWakeWindow: () -> Void = {}
    var showTooltipBathroom: Bool = false
    var onDismissBathroom: () -> Void = {}
    var showTooltipBuffer: Bool = false
    var onDismissBuffer: () -> Void = {}
    var onCopyTapped: () -> Void = {}
    var onChange: (DayProfile) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: FamWakeSpacing.md) {
            // Gruppe 1: Header & Modus
            HStack {
                Text(dayLabel)
                    .font(.headline).fontWeight(.bold)
                Spacer()
                HStack(spacing: 6) {
                    Text(L.addMemberDayActive)
                        .font(.caption).foregroundStyle(.secondary)
                    Toggle("", isOn: Binding(
                        get: { profile.isActive },
                        set: { onChange(profile.withActive($0)) }
                    ))
                    .labelsHidden()
                    .tint(theme.secondary)
                    .accessibilityLabel(L.s("accessibility_day_active_toggle"))
                }
            }

            if profile.isActive {
                FamWakeDivider()

                FamWakeToggleRow(
                    title: L.simpleModeTitle,
                    subtitle: L.simpleModeDesc,
                    isOn: Binding(
                        get: { profile.isSimpleMode },
                        set: { onChange(profile.withSimpleMode($0)) }
                    )
                )
                .accessibilityLabel(L.s("accessibility_simple_mode_toggle"))

                FamWakeDivider()

                // Gruppe 2: Weckfenster & Abfahrt
                if profile.isSimpleMode {
                    DatePickerRow(
                        label: L.addMemberLatestWake,
                        time: Binding(
                            get: { profile.latestWakeUp.asTime ?? Calendar.current.date(bySettingHour: 7, minute: 0, second: 0, of: Date()) ?? Date() },
                            set: { onChange(profile.withLatest(.from(hour: Calendar.current.component(.hour, from: $0), minute: Calendar.current.component(.minute, from: $0)))) }
                        ),
                        theme: theme
                    )
                } else {
                    DatePickerRow(
                        label: L.addMemberEarliestWake,
                        time: Binding(
                            get: { profile.earliestWakeUp.asTime ?? Calendar.current.date(bySettingHour: 6, minute: 0, second: 0, of: Date()) ?? Date() },
                            set: { onChange(profile.withEarliest(.from(hour: Calendar.current.component(.hour, from: $0), minute: Calendar.current.component(.minute, from: $0)))) }
                        ),
                        theme: theme
                    )

                    let latestError = profile.latestWakeUp < profile.earliestWakeUp
                    VStack(alignment: .leading, spacing: 4) {
                        DatePickerRow(
                            label: L.addMemberLatestWake,
                            time: Binding(
                                get: { profile.latestWakeUp.asTime ?? Calendar.current.date(bySettingHour: 7, minute: 0, second: 0, of: Date()) ?? Date() },
                                set: { onChange(profile.withLatest(.from(hour: Calendar.current.component(.hour, from: $0), minute: Calendar.current.component(.minute, from: $0)))) }
                            ),
                            isError: latestError,
                            theme: theme
                        )
                        if latestError {
                            Text(L.validationLatestBeforeEarliest)
                                .font(.caption).foregroundStyle(theme.error)
                        }
                    }

                    if showTooltipWakeWindow {
                        TooltipBubble(text: L.tooltipWakeWindow, onDismiss: onDismissWakeWindow)
                    }

                    let inlineLeaveT = (profile.leaveHomeTime?.hour ?? 8) * 60 + (profile.leaveHomeTime?.minute ?? 0)
                    let inlineEarliestT = (profile.earliestWakeUp.hour ?? 6) * 60 + (profile.earliestWakeUp.minute ?? 0)
                    let inlineBathEndRaw = (profile.latestWakeUp.hour ?? 7) * 60 + (profile.latestWakeUp.minute ?? 30) + profile.bathroomDurationMinutes
                    let inlineLeave = inlineLeaveT < inlineEarliestT ? inlineLeaveT + 24 * 60 : inlineLeaveT
                    let inlineBathEnd = inlineBathEndRaw < inlineEarliestT ? inlineBathEndRaw + 24 * 60 : inlineBathEndRaw
                    let leaveError = inlineLeave < inlineBathEnd
                    VStack(alignment: .leading, spacing: 4) {
                        DatePickerRow(
                            label: L.addMemberLeaveHome,
                            time: Binding(
                                get: { profile.leaveHomeTime?.asTime ?? Calendar.current.date(bySettingHour: 8, minute: 0, second: 0, of: Date()) ?? Date() },
                                set: { onChange(profile.withLeave(.from(hour: Calendar.current.component(.hour, from: $0), minute: Calendar.current.component(.minute, from: $0)))) }
                            ),
                            isError: leaveError,
                            theme: theme
                        )
                        if leaveError {
                            Text(L.validationLeaveTooEarly).font(.caption).foregroundStyle(theme.error)
                        }
                    }

                    FamWakeDivider()

                    // Gruppe 3: Bad, Puffer & Frühstück
                    HStack {
                        Text(L.addMemberBathroomDuration)
                            .font(.body)
                        Spacer()
                        FamWakeStepper(
                            valueText: L.minutesSuffix(profile.bathroomDurationMinutes),
                            canDecrease: profile.bathroomDurationMinutes > 5,
                            canIncrease: profile.bathroomDurationMinutes < 120,
                            decreaseLabel: L.s("accessibility_bathroom_minus"),
                            increaseLabel: L.s("accessibility_bathroom_plus"),
                            onDecrease: {
                                if profile.bathroomDurationMinutes > 5 {
                                    onChange(profile.withBathroom(profile.bathroomDurationMinutes - 5))
                                }
                            },
                            onIncrease: {
                                if profile.bathroomDurationMinutes < 120 {
                                    onChange(profile.withBathroom(profile.bathroomDurationMinutes + 5))
                                }
                            }
                        )
                    }

                    if showTooltipBathroom {
                        TooltipBubble(text: L.tooltipBathroom, onDismiss: onDismissBathroom)
                    }

                    HStack {
                        let effectiveValue = profile.bufferMinutes ?? globalBufferMinutes
                        let isOverride = profile.bufferMinutes != nil && profile.bufferMinutes != globalBufferMinutes
                        Text(L.bufferAfterBath)
                            .font(.body)
                        Spacer()
                        FamWakeStepper(
                            valueText: L.minutesSuffix(effectiveValue),
                            canDecrease: effectiveValue > 0,
                            canIncrease: effectiveValue < 15,
                            decreaseLabel: L.s("accessibility_buffer_minus"),
                            increaseLabel: L.s("accessibility_buffer_plus"),
                            isEmphasized: isOverride,
                            isItalic: !isOverride,
                            onDecrease: {
                                let newVal = max(0, effectiveValue - 5)
                                onChange(newVal == globalBufferMinutes ? profile.withBuffer(nil) : profile.withBuffer(newVal))
                            },
                            onIncrease: {
                                let newVal = min(15, effectiveValue + 5)
                                onChange(newVal == globalBufferMinutes ? profile.withBuffer(nil) : profile.withBuffer(newVal))
                            }
                        )
                    }

                    if showTooltipBuffer {
                        TooltipBubble(text: L.tooltipBuffer, onDismiss: onDismissBuffer)
                    }

                    FamWakeToggleRow(
                        title: L.addMemberWantsBreakfast,
                        isOn: Binding(
                            get: { profile.wantsBreakfast },
                            set: { onChange(profile.withBreakfast($0)) }
                        )
                    )
                    .accessibilityLabel(L.s("accessibility_breakfast_toggle"))

                    if profile.wantsBreakfast {
                        let currentBf = profile.breakfastDurationMinutes ?? 30
                        HStack {
                            Text(L.memberBreakfastDuration)
                                .font(.body)
                            Spacer()
                            FamWakeStepper(
                                valueText: L.minutesSuffix(currentBf),
                                canDecrease: currentBf > 10,
                                canIncrease: currentBf < 60,
                                decreaseLabel: L.s("accessibility_breakfast_minus"),
                                increaseLabel: L.s("accessibility_breakfast_plus"),
                                onDecrease: {
                                    if currentBf > 10 {
                                        onChange(profile.withBreakfastDuration(currentBf - 5))
                                    }
                                },
                                onIncrease: {
                                    if currentBf < 60 {
                                        onChange(profile.withBreakfastDuration(currentBf + 5))
                                    }
                                }
                            )
                        }
                        .padding(.leading, 12)
                    }
                }

                FamWakeDivider()

                Button(action: onCopyTapped) {
                    HStack(spacing: 8) {
                        Image(systemName: "doc.on.doc")
                        Text(L.addMemberCopyToDays(dayLabel))
                    }
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(theme.primary)
                    .frame(maxWidth: .infinity)
                    .frame(minHeight: 44)
                    .background(theme.primary.opacity(0.08))
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                    .overlay(
                        RoundedRectangle(cornerRadius: 12)
                            .stroke(theme.primary.opacity(0.35), lineWidth: 1)
                    )
                }
                .buttonStyle(BounceButtonStyle())
                .accessibilityLabel(L.s("accessibility_copy_to_days"))
            }
        }
        .padding(FamWakeSpacing.lg)
        .famWakeCard(cornerRadius: 24, isDark: colorScheme == .dark)
    }
}

// MARK: - DatePickerRow
private struct DatePickerRow: View {
    let label: String
    @Binding var time: Date
    var isError: Bool = false
    var theme: FamWakeTheme

    var body: some View {
        HStack {
            Text(label)
                .font(.body)
                .foregroundStyle(isError ? theme.error : theme.onSurface)
            Spacer()
            DatePicker("", selection: $time, displayedComponents: .hourAndMinute)
                .labelsHidden()
                .tint(isError ? theme.error : theme.primary)
                .accessibilityLabel(label)
        }
    }
}

// MARK: - CopyToOtherDaysSheet
struct CopyToOtherDaysSheet: View {
    let sourceDay: Int
    var onCopy: (Set<Int>) -> Void
    @State private var selected: Set<Int> = []
    @Environment(\.dismiss) var dismiss
    @Environment(\.colorScheme) private var colorScheme
    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }

    var body: some View {
        let workdays = Set(1...5).subtracting([sourceDay])
        let weekend = Set(6...7).subtracting([sourceDay])
        let allDays = Set(1...7).subtracting([sourceDay])

        NavigationStack {
            List {
                Section {
                    HStack(spacing: 8) {
                        presetChip(label: "\(L.weekdayShort(1))–\(L.weekdayShort(5))", days: workdays)
                        presetChip(label: "\(L.weekdayShort(6))–\(L.weekdayShort(7))", days: weekend)
                        presetChip(label: "\(L.weekdayShort(1))–\(L.weekdayShort(7))", days: allDays)
                    }
                    .padding(.vertical, 4)
                }

                Section {
                    ForEach(Array(1...7), id: \.self) { day in
                        if day != sourceDay {
                            let isSelected = selected.contains(day)
                            Button(action: {
                                if isSelected { selected.remove(day) }
                                else { selected.insert(day) }
                            }) {
                                HStack {
                                    Text(L.weekday(day))
                                        .foregroundStyle(theme.onSurface)
                                    Spacer()
                                    if isSelected {
                                        Image(systemName: "checkmark").foregroundStyle(theme.primary)
                                    }
                                }
                                .frame(minHeight: 44)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityAddTraits(isSelected ? .isSelected : [])
                        }
                    }
                }
            }
            .navigationTitle(L.addMemberCopyDialogTitle)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L.addMemberCopyApply) {
                        onCopy(selected)
                        dismiss()
                    }
                    .disabled(selected.isEmpty)
                    .buttonStyle(.borderless)
                    .foregroundStyle(selected.isEmpty ? Color.gray : theme.primary)
                }
                ToolbarItem(placement: .cancellationAction) {
                    Button(action: { dismiss() }) {
                        Image(systemName: "xmark")
                            .fontWeight(.semibold)
                    }
                    .buttonStyle(.borderless)
                    .foregroundStyle(theme.primary)
                    .accessibilityLabel(L.s("accessibility_close_button"))
                }
            }
        }
    }

    @ViewBuilder
    private func presetChip(label: String, days: Set<Int>) -> some View {
        let isActive = !days.isEmpty && selected.isSuperset(of: days)
        Button(action: {
            if isActive {
                selected.subtract(days)
            } else {
                selected.formUnion(days)
            }
        }) {
            Text(label)
                .font(.caption.weight(.semibold))
                .foregroundStyle(isActive ? theme.onPrimary : theme.primary)
                .frame(maxWidth: .infinity)
                .frame(minHeight: 36)
                .background(isActive ? theme.primary : theme.primary.opacity(0.08))
                .clipShape(RoundedRectangle(cornerRadius: 10))
                .overlay(
                    RoundedRectangle(cornerRadius: 10)
                        .stroke(isActive ? theme.primary : theme.primary.opacity(0.35), lineWidth: 1)
                )
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isActive ? .isSelected : [])
    }
}

// MARK: - DayProfile Helpers
extension DayProfile {
    func withActive(_ v: Bool) -> DayProfile { var c = self; c.isActive = v; return c }
    func withEarliest(_ v: DateComponents) -> DayProfile { var c = self; c.earliestWakeUp = v; return c }
    func withLatest(_ v: DateComponents) -> DayProfile {
        var c = self
        c.latestWakeUp = v
        if c.isSimpleMode {
            c.earliestWakeUp = v
        }
        return c
    }
    func withBathroom(_ v: Int) -> DayProfile { var c = self; c.bathroomDurationMinutes = v; return c }
    func withBreakfast(_ v: Bool) -> DayProfile { var c = self; c.wantsBreakfast = v; return c }
    func withBreakfastDuration(_ v: Int?) -> DayProfile { var c = self; c.breakfastDurationMinutes = v; return c }
    func withLeave(_ v: DateComponents?) -> DayProfile { var c = self; c.leaveHomeTime = v; return c }
    func withBuffer(_ v: Int?) -> DayProfile { var c = self; c.bufferMinutes = v; return c }
    func withSimpleMode(_ v: Bool) -> DayProfile {
        var c = self
        c.isSimpleMode = v
        if v {
            c.bathroomDurationMinutes = 0
            c.wantsBreakfast = false
            c.earliestWakeUp = c.latestWakeUp
            c.bufferMinutes = nil
            c.leaveHomeTime = nil
        }
        return c
    }
}

extension DateComponents {
    var asTime: Date? {
        var comps = DateComponents()
        comps.hour = hour
        comps.minute = minute
        return Calendar.current.date(from: comps)
    }
}
