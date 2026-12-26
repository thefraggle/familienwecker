import SwiftUI
import GoogleSignIn
import GoogleSignInSwift
import AuthenticationServices

struct LoginView: View {
    @EnvironmentObject var authViewModel: AuthViewModel
    @EnvironmentObject var familyViewModel: FamilyViewModel
    @EnvironmentObject var appState: AppState
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme

    @State private var email = ""
    @State private var password = ""
    @State private var passwordVisible = false
    @State private var isRegistering = false
    @FocusState private var focusedField: Field?

    enum Field { case email, password }

    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }

    var body: some View {
        NavigationStack {
            ZStack {
            // Background gradient matching Android LoginScreen
            LinearGradient(
                colors: colorScheme == .dark
                    ? [theme.surface, theme.background]
                    : [theme.primaryContainer.opacity(0.5), theme.background],
                startPoint: .top,
                endPoint: .bottom
            )
            .ignoresSafeArea()

            GeometryReader { geo in
                ScrollView(showsIndicators: false) {
                    VStack(spacing: 0) {
                        Spacer(minLength: 20)

                        // Login Card
                        VStack(spacing: FamWakeSpacing.lg) {
                            FamWakeTextField(
                                label: L.emailLabel,
                                text: $email,
                                leadingIcon: "envelope",
                                keyboardType: .emailAddress,
                                textContentType: .emailAddress,
                                autocapitalization: .never,
                                autocorrectionDisabled: true,
                                submitLabel: .next,
                                onSubmit: { focusedField = .password }
                            )
                            .focused($focusedField, equals: .email)
                            .accessibilityLabel(L.s("accessibility_email_field"))

                            FamWakeTextField(
                                label: L.passwordLabel,
                                text: $password,
                                leadingIcon: "lock.fill",
                                isSecure: true,
                                textContentType: isRegistering ? .newPassword : .password,
                                autocapitalization: .never,
                                autocorrectionDisabled: true,
                                submitLabel: .done,
                                onSubmit: { handleMainAction() }
                            )
                            .focused($focusedField, equals: .password)

                            // Auth State Content
                            authStateContent
                        }
                        .padding(20)
                        .frame(maxWidth: 520)
                        .famWakeCard(cornerRadius: 24, isDark: colorScheme == .dark)
                        .padding(.horizontal, 24)

                        Spacer(minLength: 20)
                    }
                    .frame(minHeight: geo.size.height)
                    .frame(maxWidth: .infinity)
                }
                .scrollDismissesKeyboard(.interactively)
            }
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .principal) {
                    famWakeTitle(L.appNameShort)
                        .foregroundStyle(theme.onSurface)
                }
                ToolbarItem(placement: .cancellationAction) {
                    Button(action: {
                        if appState.route == .login {
                            appState.route = .onboardingWelcome
                        } else {
                            dismiss()
                        }
                    }) {
                        Image(systemName: "xmark")
                            .fontWeight(.semibold)
                    }
                    .buttonStyle(.borderless)
                    .foregroundStyle(theme.primary)
                    .accessibilityLabel(L.s("accessibility_login_close"))
                }
            }
        }
        .onTapGesture { focusedField = nil }
    }

    // MARK: - Auth State Content
    @ViewBuilder
    private var authStateContent: some View {
        switch authViewModel.authState {
        case .awaitingEmailVerification(let userEmail):
            emailVerificationView(email: userEmail)

        default:
            mainAuthButtons
        }
    }

    @ViewBuilder
    private var mainAuthButtons: some View {
        let isAuthLoading: Bool = {
            if case .loading = authViewModel.authState { return true }
            return false
        }()

        // Login / Register Button (matches Android M3 Button)
        Button(action: handleMainAction) {
            Group {
                if isAuthLoading {
                    ProgressView().tint(theme.onPrimary)
                } else {
                    Text(isRegistering ? L.registerButton : L.loginButton)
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
        .disabled(email.isEmpty || password.isEmpty || isAuthLoading)
        .opacity((email.isEmpty || password.isEmpty || isAuthLoading) ? 0.5 : 1.0)
        .accessibilityLabel(isRegistering ? L.s("accessibility_register_button") : L.s("accessibility_login_button"))

        // Registration disclaimer with legal links
        if isRegistering {
            registrationDisclaimer
        }

        // Forgot password (only when logging in)
        if !isRegistering {
            Button(L.loginForgotPassword) {
                authViewModel.resetPassword(email: email)
            }
            .font(.footnote)
            .foregroundStyle(theme.primary)
            .accessibilityLabel(L.s("accessibility_forgot_password"))
        }

        // Toggle Login / Register
        Button(action: { withAnimation { isRegistering.toggle() } }) {
            Text(isRegistering ? L.alreadyHaveAccount : L.noAccount)
                .font(.subheadline)
                .foregroundStyle(theme.primary)
                .frame(maxWidth: .infinity)
                .frame(height: 56)
                .background(theme.primary.opacity(0.1))
                .clipShape(RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(BounceButtonStyle())
        .accessibilityLabel(L.s("accessibility_toggle_mode"))

        // Apple Sign-In (Custom programmatic button)
        Button(action: { authViewModel.startAppleSignIn() }) {
            HStack(spacing: 8) {
                Image(systemName: "applelogo")
                    .resizable()
                    .aspectRatio(contentMode: .fit)
                    .frame(width: 18, height: 18)
                    .padding(.bottom, 2)
                Text(L.s("sign_in_with_apple"))
                    .font(.body)
                    .fontWeight(.medium)
            }
            .frame(maxWidth: .infinity)
            .frame(height: 56)
            .background(colorScheme == .dark ? Color.white : Color.black)
            .foregroundStyle(colorScheme == .dark ? Color.black : Color.white)
            .clipShape(RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(L.s("accessibility_apple_signin"))

        // Google Sign-In (matches Android LoginScreen Google button)
        Button(action: { authViewModel.signInWithGoogle() }) {
            HStack(spacing: 8) {
                Image("ic_google")
                    .resizable()
                    .frame(width: 18, height: 18)
                Text(L.loginWithGoogle)
                    .font(.body)
                    .fontWeight(.medium)
            }
            .frame(maxWidth: .infinity)
            .frame(height: 56)
            .background(Color.white)
            .foregroundStyle(Color(hex: "#1f1f1f"))
            .clipShape(RoundedRectangle(cornerRadius: 12))
            .overlay(
                RoundedRectangle(cornerRadius: 12)
                    .stroke(colorScheme == .dark ? Color.clear : Color.black, lineWidth: 0.5)
            )
        }
        .buttonStyle(.plain)
        .accessibilityLabel(L.s("accessibility_google_signin"))

        // Error display
        if case .error(let msg) = authViewModel.authState {
            FamWakeBanner(
                text: msg,
                severity: .error,
                onDismiss: { authViewModel.clearError() }
            )
        }

        // Password Reset Success
        if case .passwordResetSuccess = authViewModel.authState {
            HStack(spacing: 8) {
                Image(systemName: "checkmark.circle.fill")
                    .foregroundStyle(theme.secondary)
                Text(L.loginPasswordResetSent)
                    .font(.footnote)
                    .foregroundStyle(theme.onSecondaryContainer)
            }
            .padding(10)
            .background(theme.secondaryContainer)
            .clipShape(RoundedRectangle(cornerRadius: 10))
        }
    }

    @ViewBuilder
    private func emailVerificationView(email: String) -> some View {
        VStack(spacing: 12) {
            Text(L.loginVerifyEmailTitle)
                .font(.headline)
                .foregroundStyle(theme.primary)

            Text(L.loginVerifyEmailText(email))
                .font(.subheadline)
                .multilineTextAlignment(.center)

            Button(action: { authViewModel.checkEmailVerified() }) {
                Text(L.loginVerifyEmailConfirm)
                    .font(.headline)
                    .foregroundStyle(theme.onPrimary)
                    .frame(maxWidth: .infinity)
                    .frame(minHeight: 56)
                    .background(theme.primary)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
            }
            .buttonStyle(BounceButtonStyle())
            .accessibilityLabel(L.s("accessibility_verify_email"))

            Button(L.loginVerifyEmailResend) {
                authViewModel.resendVerificationEmail()
            }
            .font(.footnote)
            .foregroundStyle(theme.primary)
            .accessibilityLabel(L.s("accessibility_resend_email"))

            Button(L.cancelButton) {
                familyViewModel.logout()
                authViewModel.logout()
                isRegistering = true
            }
            .font(.footnote)
            .foregroundStyle(theme.error)
        }
    }

    @ViewBuilder
    private var registrationDisclaimer: some View {
        let terms = "[\(L.registrationTermsOfUse)](\(L.settingsTermsOfUseUrl))"
        let privacy = "[\(L.registrationPrivacyPolicy)](\(L.settingsPrivacyPolicyUrl))"
        let markdownText = L.registrationDisclaimer(terms, privacy)
        
        if let attributed = try? AttributedString(markdown: markdownText) {
            Text(attributed)
                .font(.caption)
                .foregroundStyle(.secondary)
                .tint(theme.primary)
                .multilineTextAlignment(.center)
                .padding(.horizontal)
        } else {
            Text(markdownText)
                .font(.caption)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal)
        }
    }

    private func handleMainAction() {
        if isRegistering {
            authViewModel.register(email: email, password: password)
        } else {
            authViewModel.login(email: email, password: password)
        }
    }
}
