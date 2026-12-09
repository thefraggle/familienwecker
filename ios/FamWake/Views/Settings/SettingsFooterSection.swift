import SwiftUI

struct SettingsFooterSection: View {
    @EnvironmentObject var familyViewModel: FamilyViewModel
    @Environment(\.colorScheme) private var colorScheme
    @Binding var showDonationSheet: Bool

    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }

    private var appVersion: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "2.1.6"
    }

    var body: some View {
        VStack(spacing: 16) {
            // Version & Copyright Info
            VStack(spacing: 4) {
                let prefix = L.s("app_name_brand_prefix")
                let brand = (prefix.isEmpty || prefix == "app_name_brand_prefix") ? "FamWake" : prefix
                Text("\(brand) \(L.appNameShort) v\(appVersion)")
                    .font(.footnote)
                    .foregroundStyle(theme.onSurfaceVariant)
                    .multilineTextAlignment(.center)

                Text(L.settingsFooterCopyright)
                    .font(.footnote)
                    .foregroundStyle(theme.onSurfaceVariant)
                    .multilineTextAlignment(.center)
            }
            .padding(.top, 8)

            // Links: Nutzungsbedingungen · Datenschutzerklärung · Impressum (mit Umbruch & >=44pt Höhe)
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 16) {
                    legalLinks
                }
                VStack(spacing: 4) {
                    legalLinks
                }
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.bottom, 28)
    }

    @ViewBuilder
    private var legalLinks: some View {
        if let url = URL(string: L.settingsTermsOfUseUrl) {
            Link(L.settingsTermsOfUse, destination: url)
                .font(.footnote)
                .foregroundStyle(theme.primary)
                .frame(minHeight: 44)
        }

        if let url = URL(string: L.settingsPrivacyPolicyUrl) {
            Link(L.settingsPrivacyPolicy, destination: url)
                .font(.footnote)
                .foregroundStyle(theme.primary)
                .frame(minHeight: 44)
        }

        if let url = URL(string: L.settingsImprintUrl) {
            Link(L.settingsImprint, destination: url)
                .font(.footnote)
                .foregroundStyle(theme.primary)
                .frame(minHeight: 44)
        }
    }
}
