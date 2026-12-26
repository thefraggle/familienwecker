import SwiftUI

struct FamilySetupView: View {
    @EnvironmentObject var authViewModel: AuthViewModel
    @EnvironmentObject var familyViewModel: FamilyViewModel
    @EnvironmentObject var appState: AppState
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @State private var isCreateMode = true
    @State private var familyName = ""
    @State private var joinCode = ""
    @State private var isLoading = false
    @State private var detectedClipboardCode: String? = nil

    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }

    var body: some View {
        ZStack {
            LinearGradient(
                colors: colorScheme == .dark
                    ? [theme.surface, theme.background]
                    : [theme.primaryContainer.opacity(0.5), theme.background],
                startPoint: .top, endPoint: .bottom
            ).ignoresSafeArea()

            GeometryReader { geo in
                ScrollView(showsIndicators: false) {
                    VStack(spacing: 0) {
                        HStack {
                            famWakeTitle(L.appNameShort)
                                .foregroundStyle(theme.onSurface)
                            Spacer()
                        }
                        .padding(.horizontal, 20)
                        .padding(.top, 16)

                        Spacer(minLength: 20)

                        VStack(spacing: FamWakeSpacing.lg) {
                            Picker("", selection: $isCreateMode) {
                                Text(L.setupCreateTab).tag(true)
                                Text(L.setupJoinTab).tag(false)
                            }
                            .pickerStyle(.segmented)
                            .accessibilityLabel(L.s("accessibility_create_join_picker"))

                            if isCreateMode {
                                VStack(spacing: FamWakeSpacing.lg) {
                                    FamWakeTextField(
                                        label: L.setupFamilyName,
                                        text: $familyName,
                                        leadingIcon: "house.fill",
                                        submitLabel: .done
                                    )
                                    .accessibilityLabel(L.s("accessibility_family_name_field"))

                                    Button(action: {
                                        isLoading = true
                                        familyViewModel.createFamily(familyName) { success in
                                            isLoading = false
                                            if success { appState.route = .main }
                                        }
                                    }) {
                                        Group {
                                            if isLoading {
                                                ProgressView()
                                                    .tint(theme.onPrimary)
                                            } else {
                                                Text(L.setupCreateButton)
                                                    .font(.headline)
                                            }
                                        }
                                        .foregroundStyle(theme.onPrimary)
                                        .frame(maxWidth: .infinity)
                                        .frame(height: 56)
                                        .background(theme.primary)
                                        .clipShape(RoundedRectangle(cornerRadius: 12))
                                    }
                                    .buttonStyle(BounceButtonStyle())
                                    .disabled(familyName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isLoading)
                                    .opacity((familyName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isLoading) ? 0.5 : 1.0)
                                    .accessibilityLabel(L.s("accessibility_create_family"))

                                    if familyViewModel.isOffline {
                                        Text(L.offlineFamilyCreated)
                                            .font(.caption)
                                            .foregroundColor(.secondary)
                                    }
                                }
                            } else {
                                VStack(spacing: FamWakeSpacing.md) {
                                    HStack(alignment: .bottom, spacing: FamWakeSpacing.sm) {
                                        FamWakeTextField(
                                            label: L.setupJoinCodeLabel,
                                            placeholder: L.setupJoinCodePlaceholder,
                                            text: $joinCode,
                                            leadingIcon: "key.fill",
                                            characterLimitInfo: "\(joinCode.count)/6",
                                            isMonospaced: true,
                                            autocapitalization: .characters,
                                            autocorrectionDisabled: true,
                                            submitLabel: .done
                                        )
                                        .accessibilityLabel(L.s("accessibility_join_code_field"))
                                        .onChange(of: joinCode) { _, new in
                                            let filtered = new.filter { $0.isLetter || $0.isNumber }.uppercased()
                                            let capped = String(filtered.prefix(6))
                                            if capped != joinCode { joinCode = capped }
                                            if capped != detectedClipboardCode {
                                                detectedClipboardCode = nil
                                            }
                                        }

                                        if #available(iOS 16.0, *) {
                                            PasteButton(payloadType: String.self) { strings in
                                                guard let first = strings.first else { return }
                                                let sanitized = String(first.filter { $0.isLetter || $0.isNumber }.uppercased().prefix(6))
                                                if sanitized.count == 6 {
                                                    joinCode = sanitized
                                                    detectedClipboardCode = sanitized
                                                }
                                            }
                                            .buttonBorderShape(.roundedRectangle(radius: 12))
                                            .labelStyle(.iconOnly)
                                            .tint(theme.primary)
                                            .frame(height: 52)
                                        }
                                    }

                                    if let detected = detectedClipboardCode, joinCode == detected, joinCode.count == 6 {
                                        HStack(spacing: 6) {
                                            Image(systemName: "checkmark.circle.fill")
                                                .foregroundColor(theme.primary)
                                                .font(.caption)
                                            Text(L.setupClipboardCodeDetected(joinCode))
                                                .font(.caption)
                                                .foregroundColor(theme.primary)
                                                .fontWeight(.semibold)
                                        }
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 5)
                                        .background(theme.primary.opacity(0.12))
                                        .clipShape(RoundedRectangle(cornerRadius: 8))
                                    }

                                    Button(action: {
                                        isLoading = true
                                        familyViewModel.joinFamily(joinCode) { success in
                                            isLoading = false
                                            if success { appState.route = .main }
                                        }
                                    }) {
                                        Group {
                                            if isLoading {
                                                ProgressView()
                                                    .tint(theme.onPrimary)
                                            } else {
                                                Text(L.setupJoinButton)
                                                    .font(.headline)
                                            }
                                        }
                                        .foregroundStyle(theme.onPrimary)
                                        .frame(maxWidth: .infinity)
                                        .frame(height: 56)
                                        .background(theme.primary)
                                        .clipShape(RoundedRectangle(cornerRadius: 12))
                                    }
                                    .buttonStyle(BounceButtonStyle())
                                    .disabled(joinCode.count != 6 || isLoading)
                                    .opacity((joinCode.count != 6 || isLoading) ? 0.5 : 1.0)
                                    .accessibilityLabel(L.s("accessibility_join_family"))
                                }
                            }

                            if let error = familyViewModel.errorMessage {
                                FamWakeBanner(
                                    text: error,
                                    severity: .error,
                                    onDismiss: { familyViewModel.clearError() }
                                )
                            }
                        }
                        .padding(20)
                        .frame(maxWidth: 520)
                        .famWakeCard(cornerRadius: 24, isDark: colorScheme == .dark)
                        .padding(.horizontal, 24)

                        Spacer(minLength: 16)

                        if authViewModel.isAnonymous {
                            FamWakeBanner(
                                title: L.s("anonymous_warning_title"),
                                text: L.s("anonymous_warning_desc"),
                                severity: .info,
                                actionLabel: L.s("settings_anonymous_login_button"),
                                onAction: { appState.route = .login }
                            )
                            .frame(maxWidth: 520)
                            .padding(.horizontal, 24)
                            .padding(.bottom, 32)
                        } else {
                            Button(L.settingsLogout) {
                                familyViewModel.logout()
                                authViewModel.logout()
                            }
                            .foregroundStyle(theme.error)
                            .frame(minHeight: 44)
                            .accessibilityLabel(L.s("accessibility_setup_logout"))
                            .padding(.bottom, 32)
                        }
                    }
                    .frame(minHeight: geo.size.height)
                    .frame(maxWidth: .infinity)
                }
                .scrollDismissesKeyboard(.interactively)
            }
        }
        .animation(reduceMotion ? nil : .easeInOut(duration: 0.2), value: isCreateMode)
        .onChange(of: familyViewModel.pendingJoinCode) { _, newCode in
            guard let code = newCode, !isLoading else { return }
            isLoading = true
            familyViewModel.joinFamily(code) { success in
                isLoading = false
                familyViewModel.clearPendingJoinCode()
                if success { appState.route = .main }
            }
        }
        .onAppear {
            if let pending = familyViewModel.pendingJoinCode, !pending.isEmpty, joinCode.isEmpty {
                joinCode = pending
                isCreateMode = false
            }
        }
    }
}
