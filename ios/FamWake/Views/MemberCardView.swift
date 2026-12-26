import SwiftUI

/// Member Card – 1:1 Spiegel von Android MemberCard.kt
/// Layout: Avatar | Name + Alarm-Badge + Weckzeit + Bad-Info | Aktions-Buttons
struct MemberCardView: View {
    let member: FamilyMember
    let isMyProfile: Bool
    let isAlarmEnabled: Bool
    var isScheduleForToday: Bool = true
    var isPauseLoading: Bool = false
    var onEdit: () -> Void
    var onDelete: () -> Void
    var onTogglePause: () -> Void

    @Environment(\.colorScheme) private var colorScheme
    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }
    private var isDark: Bool { colorScheme == .dark }

    // Claimed by another user – no tap-to-edit (Android MemberCard.kt:52-55)
    private var isOtherUserClaim: Bool {
        member.claimedByUserId != nil && !isMyProfile
    }

    // Android MemberCard.kt:39-50 – Paused dimming
    private var backgroundColor: Color {
        if member.isPaused {
            return isDark ? theme.surfaceVariant.opacity(0.4) : theme.surfaceVariant
        }
        return isDark ? theme.primaryContainer.opacity(0.4) : theme.primaryContainer
    }

    private var textColor: Color {
        member.isPaused ? theme.onSurfaceVariant : theme.onPrimaryContainer
    }

    private var statusText: String? {
        if member.claimedByUserId != nil {
            let allDaysInactive = member.dayProfiles?.values.allSatisfy { !$0.isActive } ?? false
            let isOff = isMyProfile
                ? (!isAlarmEnabled || member.isPaused || allDaysInactive)
                : (member.deviceAlarmEnabled == false || member.isPaused || allDaysInactive)
            let rawText = isOff ? L.s("main_member_alarm_off") : L.s("main_member_alarm_on")
            return rawText
                .replacingOccurrences(of: "(", with: "")
                .replacingOccurrences(of: ")", with: "")
                .replacingOccurrences(of: "（", with: "")
                .replacingOccurrences(of: "）", with: "")
        } else if member.isPaused {
            return L.memberStatusPaused
        }
        return nil
    }

    private var scheduleSubline: String? {
        let weekday = Calendar.current.component(.weekday, from: Date())
        let preferredDay = (weekday + 5) % 7 + 1
        guard let days = DayProfile.formatActiveDaysSummary(member.dayProfiles, shortDayLabel: { L.weekdayShort($0) }),
              let profile = member.referenceWakeProfile(preferredDay: preferredDay) else {
            return nil
        }
        let wakeText = profile.isSimpleMode
            ? profile.latestWakeUp.formatted()
            : "\(profile.earliestWakeUp.formatted())–\(profile.latestWakeUp.formatted())"
        return "\(days) · \(wakeText)"
    }

    private var cardAccessibilityLabel: String {
        var parts = [member.name]
        if let status = statusText, !status.isEmpty {
            parts.append(status)
        }
        if member.isAwakeToday && isScheduleForToday {
            parts.append(L.awakeActiveDesc)
        }
        return parts.joined(separator: ", ")
    }

    var body: some View {
        HStack(spacing: 8) {
            // Linker Bereich: eigenständiger Button (kein Button-in-Button)
            Button(action: {
                if !isOtherUserClaim { onEdit() }
            }) {
                HStack(spacing: 16) {
                    InitialsAvatar(name: member.name, size: 40)

                    VStack(alignment: .leading, spacing: 4) {
                        Text(member.name)
                            .font(.body).fontWeight(.bold)
                            .foregroundStyle(textColor)
                            .lineLimit(1)

                        if let subline = scheduleSubline {
                            Text(subline)
                                .font(.caption)
                                .foregroundStyle(textColor.opacity(0.75))
                                .lineLimit(1)
                        }

                        HStack(spacing: 6) {
                            if member.claimedByUserId != nil {
                                alarmStatusBadge
                            } else if member.isPaused {
                                Text(L.memberStatusPaused)
                                    .font(.subheadline).fontWeight(.semibold)
                                    .foregroundStyle(textColor.opacity(0.8))
                            }

                            if member.isAwakeToday && isScheduleForToday {
                                Text("☀️").font(.subheadline)
                            }
                        }
                    }

                    Spacer(minLength: 4)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(isOtherUserClaim)
            .accessibilityLabel(cardAccessibilityLabel)

            // Rechte Aktions-Buttons: eigenständige Geschwister-Buttons mit >=44x44pt Touch-Target
            HStack(spacing: 0) {
                if member.claimedByUserId == nil && !isMyProfile {
                    Button(action: {
                        if !isPauseLoading { onTogglePause() }
                    }) {
                        Group {
                            if isPauseLoading {
                                ProgressView()
                                    .controlSize(.small)
                            } else {
                                Image(systemName: member.isPaused ? "play.circle.fill" : "pause.circle.fill")
                                    .font(.title3)
                                    .foregroundStyle(theme.outline)
                            }
                        }
                        .frame(minWidth: 44, minHeight: 44)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .disabled(isPauseLoading)
                    .accessibilityLabel(member.isPaused ? L.s("main_member_alarm_on") : L.memberStatusPaused)
                }

                if member.claimedByUserId == nil || isMyProfile {
                    Button(action: onEdit) {
                        Image(systemName: "pencil.circle.fill")
                            .font(.title3)
                            .foregroundStyle(theme.outline)
                            .frame(minWidth: 44, minHeight: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(L.addMemberTitleEdit)
                }

                if member.claimedByUserId == nil || isMyProfile {
                    Button(action: onDelete) {
                        Image(systemName: "trash.circle.fill")
                            .font(.title3)
                            .foregroundStyle(theme.error)
                            .frame(minWidth: 44, minHeight: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(L.settingsDeleteMemberTitle)
                }
            }
        }
        .padding(.leading, 16)
        .padding(.trailing, 8)
        .padding(.vertical, 12)
        .background(isDark ? backgroundColor : backgroundColor.opacity(0.8))
        .background(.regularMaterial)
        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 24, style: .continuous)
                .stroke(theme.outline.opacity(0.15), lineWidth: 0.5)
        )
        .shadow(color: .black.opacity(isDark ? 0.2 : 0.06), radius: 12, x: 0, y: 4)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("member_list_card_\(member.id)")
    }

    // MARK: - Alarm Status Badge (Android MemberCard.kt:86-114)
    @ViewBuilder
    private var alarmStatusBadge: some View {
        let allDaysInactive = member.dayProfiles?.values.allSatisfy { !$0.isActive } ?? false

        let isOff: Bool = {
            if isMyProfile {
                return !isAlarmEnabled || member.isPaused || allDaysInactive
            } else {
                return member.deviceAlarmEnabled == false || member.isPaused || allDaysInactive
            }
        }()

        let rawText = isOff ? L.s("main_member_alarm_off") : L.s("main_member_alarm_on")
        let cleanText = rawText
            .replacingOccurrences(of: "(", with: "")
            .replacingOccurrences(of: ")", with: "")
            .replacingOccurrences(of: "（", with: "")
            .replacingOccurrences(of: "）", with: "")

        Text(cleanText)
            .font(.subheadline).fontWeight(.semibold)
            .foregroundStyle(isOff ? theme.error : textColor.opacity(0.8))
    }
}
