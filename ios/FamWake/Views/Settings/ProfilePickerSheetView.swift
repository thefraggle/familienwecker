import SwiftUI

struct ProfilePickerSheetView: View {
    @EnvironmentObject var familyViewModel: FamilyViewModel
    @Environment(\.dismiss) var dismiss
    @Environment(\.colorScheme) private var colorScheme
    @Binding var showProfileConfirmAlert: Bool
    @Binding var pendingClaimMemberId: String?

    @State private var localStealCandidate: FamilyMember? = nil
    @State private var showLocalStealAlert: Bool = false

    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }

    var body: some View {
        NavigationStack {
            List {
                // "Kein Profil" (Unclaim) – 1:1 Parität mit Android SettingsSections.kt
                Button(action: {
                    familyViewModel.setMyMemberId(nil) { _ in }
                    dismiss()
                }) {
                    HStack {
                        Text(L.settingsNoProfile)
                            .font(.headline)
                            .foregroundStyle(theme.onSurface)
                        Spacer()
                        if familyViewModel.myMemberId == nil {
                            Image(systemName: "checkmark.circle.fill")
                                .foregroundStyle(theme.tertiary)
                        }
                    }
                    .frame(minHeight: 44)
                }
                .disabled(familyViewModel.myMemberId == nil)
                .accessibilityAddTraits(familyViewModel.myMemberId == nil ? .isSelected : [])

                ForEach(familyViewModel.members) { member in
                    ProfilePickerRowView(
                        member: member,
                        myMemberId: familyViewModel.myMemberId,
                        theme: theme,
                        onSelect: {
                            if member.claimedByUserId != nil && member.id != familyViewModel.myMemberId {
                                localStealCandidate = member
                                showLocalStealAlert = true
                            } else {
                                familyViewModel.setMyMemberId(member.id) { _ in }
                                dismiss()
                            }
                        }
                    )
                }
            }
            .navigationTitle(L.settingsProfileTitle)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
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
            .alert(L.s("settings_steal_title"), isPresented: $showLocalStealAlert, presenting: localStealCandidate) { candidate in
                Button(L.s("settings_steal_confirm")) {
                    familyViewModel.setMyMemberId(candidate.id, force: true) { _ in }
                    dismiss()
                }
                Button(L.cancelButton, role: .cancel) {
                    localStealCandidate = nil
                }
            } message: { candidate in
                Text(L.s("settings_steal_text", candidate.name))
            }
        }
    }
}

private struct ProfilePickerRowView: View {
    let member: FamilyMember
    let myMemberId: String?
    let theme: FamWakeTheme
    let onSelect: () -> Void

    private var isMe: Bool {
        member.id == myMemberId
    }

    var body: some View {
        Button(action: onSelect) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(member.name)
                        .font(.headline)
                        .foregroundStyle(theme.onSurface)

                    if !isMe && member.claimedByUserId != nil {
                        Text(L.settingsAlreadyClaimed)
                            .font(.caption)
                            .foregroundStyle(theme.outline)
                    }
                }
                Spacer()
                if isMe {
                    Image(systemName: "checkmark.circle.fill")
                        .foregroundStyle(theme.tertiary)
                }
            }
            .frame(minHeight: 44)
        }
        .disabled(isMe)
        .accessibilityAddTraits(isMe ? .isSelected : [])
    }
}
