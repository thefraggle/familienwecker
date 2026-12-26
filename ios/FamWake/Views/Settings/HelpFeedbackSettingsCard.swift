import SwiftUI

struct HelpFeedbackSettingsCard: View {
    @EnvironmentObject var familyViewModel: FamilyViewModel
    @Binding var showTourSheet: Bool
    @Binding var showFeedbackSheet: Bool

    var body: some View {
        SettingsCardContainer {
            SettingsSectionHeader(icon: "questionmark.circle.fill", title: L.settingsHelpTitle)

            let tourTitle = L.s("settings_start_onboarding")
                .replacingOccurrences(of: "🎓", with: "")
                .trimmingCharacters(in: .whitespacesAndNewlines)

            FamWakeNavRow(
                title: tourTitle,
                leadingIcon: "graduationcap.fill"
            ) {
                showTourSheet = true
            }
            .accessibilityLabel(L.s("accessibility_restart_tour"))

            FamWakeNavRow(
                title: L.settingsFeedbackButton,
                leadingIcon: "envelope.fill"
            ) {
                showFeedbackSheet = true
            }
            .accessibilityLabel(L.s("accessibility_feedback_button"))

            FamWakeNavRow(
                title: L.s("settings_email_developer"),
                leadingIcon: "paperplane.fill",
                isExternal: true
            ) {
                guard let url = URL(string: "mailto:hey@goork.de?subject=FamWake%20Feedback") else { return }
                if UIApplication.shared.canOpenURL(url) {
                    UIApplication.shared.open(url)
                } else {
                    familyViewModel.errorMessage = L.s("error_no_mail_app")
                }
            }
            .accessibilityLabel(L.s("accessibility_email_support"))
        }
    }
}
