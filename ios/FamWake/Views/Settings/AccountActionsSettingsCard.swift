import SwiftUI

struct AccountActionsSettingsCard: View {
    @Binding var showLogoutAlert: Bool
    @Binding var showDeleteAccountAlert: Bool

    var body: some View {
        SettingsCardContainer {
            FamWakeNavRow(
                title: L.settingsLogout,
                leadingIcon: "rectangle.portrait.and.arrow.right",
                isDestructive: true
            ) {
                showLogoutAlert = true
            }
            .accessibilityLabel(L.s("accessibility_logout"))

            FamWakeNavRow(
                title: L.settingsDeleteAccount,
                leadingIcon: "person.crop.circle.badge.minus",
                isDestructive: true
            ) {
                showDeleteAccountAlert = true
            }
            .accessibilityLabel(L.s("accessibility_delete_account"))
        }
    }
}
