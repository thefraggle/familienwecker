import SwiftUI

struct ProfileAlarmSettingsCard: View {
    @EnvironmentObject var familyViewModel: FamilyViewModel
    @Environment(\.colorScheme) private var colorScheme
    @Binding var showProfilePicker: Bool
    @Binding var showSoundPicker: Bool

    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }

    var body: some View {
        SettingsCardContainer {
            SettingsSectionHeader(icon: "person.fill", title: L.settingsProfileTitle)

            Text(L.settingsProfileDesc)
                .font(.subheadline)
                .foregroundStyle(theme.onSurfaceVariant.opacity(0.75))

            let selectedMember = familyViewModel.members.first { $0.id == familyViewModel.myMemberId }
            let label = familyViewModel.members.isEmpty
                ? L.settingsNoMembers
                : (selectedMember?.name ?? L.settingsPleaseSelect)

            FamWakeSelectField(
                label: L.settingsProfileTitle,
                value: label,
                leadingIcon: "person.fill",
                isDisabled: familyViewModel.members.isEmpty
            ) {
                if familyViewModel.isOffline {
                    familyViewModel.errorMessage = L.errorProfileClaimOffline
                } else if !familyViewModel.members.isEmpty {
                    showProfilePicker = true
                }
            }
            .accessibilityLabel(L.s("accessibility_profile_picker"))
            .accessibilityHint(L.s("accessibility_profile_picker_hint"))

            FamWakeDivider()

            FamWakeSelectField(
                label: L.settingsAlarmTitle,
                value: getSoundDisplayName(familyViewModel.alarmSoundUri),
                leadingIcon: "speaker.wave.2.fill"
            ) {
                showSoundPicker = true
            }
            .accessibilityLabel(L.s("accessibility_sound_picker"))
            .accessibilityHint(L.s("accessibility_sound_picker_hint"))

            if familyViewModel.tooltipsEnabled && !familyViewModel.tooltipAlarmSoundSeen {
                TooltipBubble(text: L.tooltipAlarmSound) {
                    familyViewModel.markTooltipSeen(familyViewModel.tooltipKeyAlarmSound)
                }
            }

            FamWakeDivider()

            FamWakeToggleRow(
                title: L.settingsGentleWakeTitle,
                subtitle: L.settingsGentleWakeDesc,
                isOn: Binding(
                    get: { familyViewModel.isGentleWakeEnabled },
                    set: { familyViewModel.setGentleWakeEnabled($0) }
                )
            )
            .accessibilityLabel(L.settingsGentleWakeTitle)

            FamWakeDivider()

            FamWakeToggleRow(
                title: L.settingsEveningReminderTitle,
                subtitle: L.settingsEveningReminderDesc,
                isOn: Binding(
                    get: { familyViewModel.isEveningReminderEnabled },
                    set: { familyViewModel.setEveningReminderEnabled($0) }
                )
            )
            .accessibilityLabel(L.settingsEveningReminderTitle)
        }
    }

    private func getSoundDisplayName(_ uri: String?) -> String {
        guard let uri = uri else { return L.s("sound_name_standard") }
        switch uri {
        case "alarm_sound_v3.caf": return L.s("sound_name_standard")
        case "Alarm01.wav": return L.s("sound_name_gentle_chime")
        case "Alarm02.wav": return L.s("sound_name_digital_retro")
        case "Alarm03.wav": return L.s("sound_name_classic_bell")
        case "Alarm04.wav": return L.s("sound_name_bright_alert")
        case "default": return L.s("sound_name_system_default")
        default: return uri
        }
    }
}
