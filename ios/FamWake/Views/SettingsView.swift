import SwiftUI
import AVFoundation
import FirebaseAuth

struct SettingsView: View {
    @EnvironmentObject var familyViewModel: FamilyViewModel
    @EnvironmentObject var authViewModel: AuthViewModel
    @EnvironmentObject var donationViewModel: DonationViewModel
    @EnvironmentObject var appState: AppState
    @Environment(\.dismiss) var dismiss
    @Environment(\.colorScheme) private var colorScheme

    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }
    private var isDark: Bool { colorScheme == .dark }

    @State private var showLeaveFamilyAlert = false
    @State private var showDeleteFamilyAlert = false
    @State private var showDeleteAccountAlert = false
    @State private var showLogoutAlert = false
    @State private var showProfileConfirmAlert = false
    @State private var pendingClaimMemberId: String?
    @State private var showResetTipsAlert = false
    @State private var showTourSheet = false
    @State private var showFeedbackSheet = false
    @State private var showLoginSheet = false
    @State private var showSoundPicker = false
    @State private var showProfilePicker = false
    @State private var showDonationSheet = false
    @State private var previewPlayer: AVAudioPlayer?

    var body: some View {
        ZStack {
            LinearGradient(
                colors: isDark
                    ? [theme.surface, theme.background]
                    : [theme.primaryContainer.opacity(0.5), theme.background],
                startPoint: .top, endPoint: .bottom
            ).ignoresSafeArea()

            ScrollView {
                VStack(spacing: 16) {
                    // Offline banner
                    if familyViewModel.isOffline {
                        HStack(spacing: 8) {
                            Image(systemName: "icloud.slash").foregroundStyle(theme.outline)
                            Text(L.offlineWriteHint).font(.subheadline).foregroundStyle(theme.outline)
                        }
                        .padding()
                        .frame(maxWidth: .infinity)
                        .background(theme.surfaceVariant.opacity(0.5))
                        .clipShape(RoundedRectangle(cornerRadius: 16))
                    }

                    // Error banner
                    if let err = familyViewModel.errorMessage {
                        Text("⚠️ \(err)")
                            .foregroundStyle(theme.error)
                            .padding()
                            .frame(maxWidth: .infinity)
                            .background(theme.errorContainer.opacity(0.3))
                            .clipShape(RoundedRectangle(cornerRadius: 16))
                            .onTapGesture { familyViewModel.clearError() }
                    }

                    // Card 1: Profile & Alarm Sound
                    ProfileAlarmSettingsCard(
                        showProfilePicker: $showProfilePicker,
                        showSoundPicker: $showSoundPicker
                    )

                    // Card 2: Family & Account
                    FamilyAccountSettingsCard(
                        showLoginSheet: $showLoginSheet,
                        showLeaveFamilyAlert: $showLeaveFamilyAlert,
                        showDeleteFamilyAlert: $showDeleteFamilyAlert
                    )

                    // Card 3: Display, Theme, Tooltips, Push
                    DisplaySettingsCard(
                        showResetTipsAlert: $showResetTipsAlert
                    )

                    // Card 4: Help & Feedback
                    HelpFeedbackSettingsCard(
                        showTourSheet: $showTourSheet,
                        showFeedbackSheet: $showFeedbackSheet
                    )

                    // Card 5: Account Actions (Logout, Delete Account) – nur für registrierte Nutzer (Gäste sehen "Konto verknüpfen")
                    if !authViewModel.isAnonymous {
                        AccountActionsSettingsCard(
                            showLogoutAlert: $showLogoutAlert,
                            showDeleteAccountAlert: $showDeleteAccountAlert
                        )
                    }

                    // Footer
                    SettingsFooterSection(
                        showDonationSheet: $showDonationSheet
                    )
                }
                .padding(16)
            }
        }
        .navigationTitle(L.settingsTitle)
        .navigationBarTitleDisplayMode(.inline)
        .settingsSheets(
            familyViewModel: familyViewModel,
            showProfilePicker: $showProfilePicker,
            showSoundPicker: $showSoundPicker,
            showDonationSheet: $showDonationSheet,
            showTourSheet: $showTourSheet,
            showFeedbackSheet: $showFeedbackSheet,
            showProfileConfirmAlert: $showProfileConfirmAlert,
            pendingClaimMemberId: $pendingClaimMemberId,
            previewPlayer: $previewPlayer
        )
        .settingsFamilyAlerts(
            showLeaveFamilyAlert: $showLeaveFamilyAlert,
            showDeleteFamilyAlert: $showDeleteFamilyAlert,
            dismiss: dismiss
        )
        .settingsAccountAlerts(
            showLogoutAlert: $showLogoutAlert,
            showDeleteAccountAlert: $showDeleteAccountAlert,
            dismiss: dismiss
        )
        .settingsOtherAlerts(
            showProfileConfirmAlert: $showProfileConfirmAlert,
            showResetTipsAlert: $showResetTipsAlert,
            showProfilePicker: $showProfilePicker,
            pendingClaimMemberId: $pendingClaimMemberId
        )
        .onDisappear {
            ReviewHelper.launchReview()
        }
    }
}

private extension View {
    func settingsSheets(
        familyViewModel: FamilyViewModel,
        showProfilePicker: Binding<Bool>,
        showSoundPicker: Binding<Bool>,
        showDonationSheet: Binding<Bool>,
        showTourSheet: Binding<Bool>,
        showFeedbackSheet: Binding<Bool>,
        showProfileConfirmAlert: Binding<Bool>,
        pendingClaimMemberId: Binding<String?>,
        previewPlayer: Binding<AVAudioPlayer?>
    ) -> some View {
        self
            .sheet(isPresented: showProfilePicker) {
                ProfilePickerSheetView(
                    showProfileConfirmAlert: showProfileConfirmAlert,
                    pendingClaimMemberId: pendingClaimMemberId
                )
            }
            .sheet(isPresented: showSoundPicker) {
                SoundPickerSheetView(previewPlayer: previewPlayer)
            }
            .sheet(isPresented: showDonationSheet) {
                DonationSheetView(showDonationSheet: showDonationSheet)
            }
            .sheet(isPresented: showTourSheet) {
                OnboardingView(
                    startAtWelcome: false,
                    onFinished: { tooltipsEnabled in
                        familyViewModel.setTooltipsEnabled(tooltipsEnabled)
                        showTourSheet.wrappedValue = false
                    },
                    isLoggedIn: familyViewModel.isLoggedIn
                )
            }
            .sheet(isPresented: showFeedbackSheet) {
                FeedbackView()
            }
    }

    func settingsFamilyAlerts(
        showLeaveFamilyAlert: Binding<Bool>,
        showDeleteFamilyAlert: Binding<Bool>,
        dismiss: DismissAction
    ) -> some View {
        self.modifier(SettingsFamilyAlertsModifier(
            showLeaveFamilyAlert: showLeaveFamilyAlert,
            showDeleteFamilyAlert: showDeleteFamilyAlert,
            dismiss: dismiss
        ))
    }

    func settingsAccountAlerts(
        showLogoutAlert: Binding<Bool>,
        showDeleteAccountAlert: Binding<Bool>,
        dismiss: DismissAction
    ) -> some View {
        self.modifier(SettingsAccountAlertsModifier(
            showLogoutAlert: showLogoutAlert,
            showDeleteAccountAlert: showDeleteAccountAlert,
            dismiss: dismiss
        ))
    }

    func settingsOtherAlerts(
        showProfileConfirmAlert: Binding<Bool>,
        showResetTipsAlert: Binding<Bool>,
        showProfilePicker: Binding<Bool>,
        pendingClaimMemberId: Binding<String?>
    ) -> some View {
        self.modifier(SettingsOtherAlertsModifier(
            showProfileConfirmAlert: showProfileConfirmAlert,
            showResetTipsAlert: showResetTipsAlert,
            showProfilePicker: showProfilePicker,
            pendingClaimMemberId: pendingClaimMemberId
        ))
    }
}

private struct SettingsFamilyAlertsModifier: ViewModifier {
    @EnvironmentObject var familyViewModel: FamilyViewModel
    @Binding var showLeaveFamilyAlert: Bool
    @Binding var showDeleteFamilyAlert: Bool
    let dismiss: DismissAction

    @State private var showDeleteFamilySecondWarning = false

    private var otherMembersCount: Int {
        familyViewModel.members.filter { $0.id != familyViewModel.myMemberId }.count
    }

    func body(content: Content) -> some View {
        content
            .alert(L.settingsLeaveFamily, isPresented: $showLeaveFamilyAlert) {
                Button(L.settingsLeaveFamily, role: .destructive) {
                    familyViewModel.leaveFamily { success in
                        if success {
                            dismiss()
                        }
                    }
                }
                Button(L.cancelButton, role: .cancel) {}
            } message: {
                Text(L.settingsLeaveFamilyConfirm)
            }
            .alert(L.settingsDeleteFamilyDialogTitle, isPresented: $showDeleteFamilyAlert) {
                Button(L.settingsDeleteFamilyDialogConfirm, role: .destructive) {
                    if otherMembersCount > 0 {
                        showDeleteFamilySecondWarning = true
                    } else {
                        familyViewModel.deleteFamily { success in
                            if success {
                                dismiss()
                            }
                        }
                    }
                }
                Button(L.cancelButton, role: .cancel) {}
            } message: {
                Text(L.settingsDeleteFamilyDialogText)
            }
            .alert(L.settingsDeleteFamilyWarningTitle, isPresented: $showDeleteFamilySecondWarning) {
                Button(L.s("settings_delete_family_warning_confirm"), role: .destructive) {
                    familyViewModel.deleteFamily { success in
                        if success {
                            dismiss()
                        }
                    }
                }
                Button(L.cancelButton, role: .cancel) {}
            } message: {
                Text(L.s("settings_delete_family_warning_text", otherMembersCount))
            }
    }
}

private struct SettingsAccountAlertsModifier: ViewModifier {
    @EnvironmentObject var authViewModel: AuthViewModel
    @EnvironmentObject var familyViewModel: FamilyViewModel
    @Binding var showLogoutAlert: Bool
    @Binding var showDeleteAccountAlert: Bool
    let dismiss: DismissAction

    @State private var deleteAccountError: String? = nil

    func body(content: Content) -> some View {
        content
            .alert(L.settingsLogout, isPresented: $showLogoutAlert) {
                Button(L.settingsLogout, role: .destructive) {
                    familyViewModel.logout()
                    authViewModel.logout()
                    dismiss()
                }
                Button(L.cancelButton, role: .cancel) {}
            } message: {
                Text(L.settingsLogoutMessage)
            }
            .alert(L.settingsDeleteAccount, isPresented: $showDeleteAccountAlert) {
                Button(L.settingsDeleteAccount, role: .destructive) {
                    Task {
                        familyViewModel.stopSyncJobs()
                        await MessagingService.shared.deleteTokenOnLogoutAsync()
                        if let user = Auth.auth().currentUser {
                            do {
                                try await user.delete()
                                familyViewModel.logout()
                                dismiss()
                            } catch {
                                let nsError = error as NSError
                                if nsError.domain == AuthErrorDomain && nsError.code == AuthErrorCode.requiresRecentLogin.rawValue {
                                    if let url = URL(string: "https://familienwecker.de/account-deletion.html") {
                                        await UIApplication.shared.open(url)
                                    }
                                } else {
                                    deleteAccountError = FirebaseErrorMapper.mapOrNil(error)
                                }
                            }
                        } else {
                            familyViewModel.logout()
                            dismiss()
                        }
                    }
                }
                Button(L.cancelButton, role: .cancel) {}
            } message: {
                Text(L.settingsDeleteAccountMessage)
            }
            .alert(L.errorGeneric, isPresented: Binding(
                get: { deleteAccountError != nil },
                set: { if !$0 { deleteAccountError = nil } }
            )) {
                Button(L.okButton, role: .cancel) { deleteAccountError = nil }
            } message: {
                Text(deleteAccountError ?? "")
            }
    }
}

private struct SettingsOtherAlertsModifier: ViewModifier {
    @EnvironmentObject var familyViewModel: FamilyViewModel
    @Binding var showProfileConfirmAlert: Bool
    @Binding var showResetTipsAlert: Bool
    @Binding var showProfilePicker: Bool
    @Binding var pendingClaimMemberId: String?

    func body(content: Content) -> some View {
        let pendingMember = familyViewModel.members.first { $0.id == pendingClaimMemberId }
        content
            .alert(L.s("settings_steal_title"), isPresented: $showProfileConfirmAlert) {
                Button(L.s("settings_steal_confirm")) {
                    if let id = pendingClaimMemberId {
                        familyViewModel.setMyMemberId(id, force: true) { _ in }
                        showProfilePicker = false
                    }
                }
                Button(L.cancelButton, role: .cancel) {}
            } message: {
                Text(L.s("settings_steal_text", pendingMember?.name ?? ""))
            }
            .alert(L.settingsTooltipsReset, isPresented: $showResetTipsAlert) {
                Button(L.okButton) {
                    familyViewModel.resetAllTooltips()
                }
                Button(L.cancelButton, role: .cancel) {}
            } message: {
                Text(L.settingsTooltipsLabel)
            }
    }
}
