import SwiftUI

struct DisplaySettingsCard: View {
    @EnvironmentObject var familyViewModel: FamilyViewModel
    @EnvironmentObject var appState: AppState
    @Environment(\.colorScheme) private var colorScheme
    @Binding var showResetTipsAlert: Bool

    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }

    var body: some View {
        SettingsCardContainer {
            SettingsSectionHeader(icon: "paintbrush.fill", title: L.settingsDisplayTitle)

            // Theme Picker
            VStack(alignment: .leading, spacing: 4) {
                SettingsSectionLabel(icon: "circle.lefthalf.filled", text: L.settingsAppearanceTitle)
                Picker(L.settingsAppearanceTitle, selection: Binding(
                    get: { appState.themePreference },
                    set: { appState.setTheme($0) }
                )) {
                    Text(L.settingsThemeSystem).tag("system")
                    Text(L.settingsThemeLight).tag("light")
                    Text(L.settingsThemeDark).tag("dark")
                }
                .pickerStyle(.segmented)
                .accessibilityLabel(L.settingsAppearanceTitle)
            }

            FamWakeDivider()

            // Language Navigation Link
            NavigationLink(destination: LanguagePickerView()) {
                HStack(spacing: FamWakeSpacing.md) {
                    Image(systemName: "globe")
                        .font(.body)
                        .foregroundStyle(theme.primary)
                    Text(L.settingsLanguageTitle)
                        .font(.body.weight(.medium))
                        .foregroundStyle(theme.onSurface)
                    Spacer()
                    Text(languageName(for: appState.language))
                        .font(.subheadline)
                        .foregroundStyle(theme.onSurfaceVariant)
                    Image(systemName: "chevron.right")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(theme.onSurfaceVariant)
                }
                .padding(.horizontal, FamWakeSpacing.lg)
                .frame(maxWidth: .infinity)
                .frame(minHeight: 52)
                .background(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .fill(theme.surfaceVariant.opacity(colorScheme == .dark ? 0.45 : 0.4))
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .stroke(theme.outline.opacity(0.18), lineWidth: 1)
                )
            }
            .buttonStyle(BounceButtonStyle())
            .accessibilityLabel(L.s("accessibility_language_picker"))

            FamWakeDivider()

            FamWakeToggleRow(
                title: L.settingsTooltipsTitle,
                subtitle: L.settingsTooltipsLabel,
                leadingIcon: "lightbulb.fill",
                isOn: Binding(
                    get: { familyViewModel.tooltipsEnabled },
                    set: { familyViewModel.setTooltipsEnabled($0) }
                )
            )
            .accessibilityLabel(L.s("accessibility_tooltips_toggle"))

            // Reset Tooltips Button
            if familyViewModel.tooltipsEnabled {
                HStack {
                    Spacer()
                    Button(action: { showResetTipsAlert = true }) {
                        HStack(spacing: 6) {
                            Image(systemName: "arrow.counterclockwise")
                                .font(.caption)
                            Text(L.settingsTooltipsReset)
                                .font(.subheadline.weight(.medium))
                        }
                        .foregroundStyle(theme.primary)
                        .frame(minHeight: 36)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(L.s("accessibility_tooltips_reset"))
                }
            }

            FamWakeDivider()

            FamWakeToggleRow(
                title: L.settingsPushTitle,
                subtitle: L.settingsPushLabel,
                leadingIcon: "bell.badge.fill",
                isOn: Binding(
                    get: { appState.pushNotificationsEnabled },
                    set: { appState.setPushNotificationsEnabled($0) }
                )
            )
            .accessibilityLabel(L.s("accessibility_push_toggle"))
        }
    }


    private func languageName(for code: String) -> String {
        switch code {
        case "de":  return "Deutsch"
        case "en":  return "English"
        case "da":  return "Dansk"
        case "es":  return "Español"
        case "fr":  return "Français"
        case "it":  return "Italiano"
        case "ja":  return "日本語"
        case "ko":  return "한국어"
        case "nl":  return "Nederlands"
        case "no":  return "Norsk"
        case "pl":  return "Polski"
        case "pt":  return "Português"
        case "ru":  return "Русский"
        case "sv":  return "Svenska"
        case "tr":  return "Türkçe"
        case "uk":  return "Українська"
        case "zh":  return "中文"
        case "id":  return "Bahasa Indonesia"
        case "vi":  return "Tiếng Việt"
        case "bn":  return "বাংলা"
        case "mr":  return "मराठी"
        case "hi":  return "हिन्दी"
        case "gsw": return "Schwiizerdütsch"
        case "swg": return "Schwäbsch"
        case "ksh": return "Ruhrpott"
        default:    return L.settingsLanguageSystem
        }
    }
}
