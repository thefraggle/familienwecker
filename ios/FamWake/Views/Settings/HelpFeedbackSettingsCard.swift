import SwiftUI

struct HelpFeedbackSettingsCard: View {
    @EnvironmentObject var familyViewModel: FamilyViewModel
    @Environment(\.colorScheme) private var colorScheme
    @Binding var showTourSheet: Bool
    @Binding var showFeedbackSheet: Bool

    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }

    var body: some View {
        SettingsCardContainer {
            SettingsSectionHeader(icon: "questionmark.circle.fill", title: L.settingsHelpTitle)

            // Tour Button
            Button(action: { showTourSheet = true }) {
                HStack(spacing: 8) {
                    Image(systemName: "map.fill")
                    Text(L.s("settings_start_onboarding"))
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                    Spacer()
                    Image(systemName: "chevron.right").font(.caption).foregroundStyle(theme.outline)
                }
                .frame(maxWidth: .infinity)
                .frame(height: 56)
                .padding(.horizontal, 16)
            }
            .foregroundStyle(theme.onSurface)
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(theme.outline.opacity(0.4), lineWidth: 1))
            .accessibilityLabel(L.s("accessibility_restart_tour"))

            // Feedback Button
            Button(action: { showFeedbackSheet = true }) {
                HStack(spacing: 8) {
                    Image(systemName: "envelope.fill")
                    Text(L.settingsFeedbackButton)
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                    Spacer()
                    Image(systemName: "chevron.right").font(.caption).foregroundStyle(theme.outline)
                }
                .frame(maxWidth: .infinity)
                .frame(height: 56)
                .padding(.horizontal, 16)
            }
            .foregroundStyle(theme.onSurface)
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(theme.outline.opacity(0.4), lineWidth: 1))
            .accessibilityLabel(L.s("accessibility_feedback_button"))

            // Direct Email Support Button (1:1 Parität mit Android SettingsSections.kt)
            Button(action: {
                guard let url = URL(string: "mailto:info@familienwecker.de?subject=FamWake%20Feedback") else { return }
                if UIApplication.shared.canOpenURL(url) {
                    UIApplication.shared.open(url)
                } else {
                    familyViewModel.errorMessage = L.s("error_no_mail_app")
                }
            }) {
                HStack(spacing: 8) {
                    Image(systemName: "paperplane.fill")
                    Text(L.s("settings_email_developer"))
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                    Spacer()
                    Image(systemName: "arrow.up.right").font(.caption).foregroundStyle(theme.outline)
                }
                .frame(maxWidth: .infinity)
                .frame(height: 56)
                .padding(.horizontal, 16)
            }
            .foregroundStyle(theme.onSurface)
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(theme.outline.opacity(0.4), lineWidth: 1))
            .accessibilityLabel(L.s("accessibility_email_support"))
        }
    }
}
