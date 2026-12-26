import SwiftUI

struct FeedbackView: View {
    @EnvironmentObject var familyViewModel: FamilyViewModel
    @Environment(\.dismiss) var dismiss
    @Environment(\.colorScheme) private var colorScheme

    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }

    @State private var selectedCategory = 0
    @State private var message = ""
    @State private var email = ""

    let categories = [
        L.feedbackCategoryBug,
        L.feedbackCategoryFeature,
        L.feedbackCategoryPraise,
        L.feedbackCategoryOther
    ]

    var isEmailValid: Bool {
        let trimmed = email.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return true } // E-Mail ist optional
        guard let detector = try? NSDataDetector(types: NSTextCheckingResult.CheckingType.link.rawValue) else { return false }
        let range = NSRange(trimmed.startIndex..., in: trimmed)
        let matches = detector.matches(in: trimmed, options: [], range: range)
        return matches.first?.url?.scheme == "mailto"
    }

    var canSend: Bool {
        !message.trimmingCharacters(in: .whitespaces).isEmpty && isEmailValid && !familyViewModel.isSendingFeedback
    }

    var deviceModel: String {
        UIDevice.current.model + " \(ProcessInfo.processInfo.operatingSystemVersionString)"
    }

    var appVersion: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "?"
    }

    var body: some View {
        NavigationStack {
            ZStack {
                LinearGradient(
                    colors: colorScheme == .dark
                        ? [theme.surface, theme.background]
                        : [theme.primaryContainer.opacity(0.5), theme.background],
                    startPoint: .top, endPoint: .bottom
                ).ignoresSafeArea()

                ScrollView {
                    VStack(spacing: FamWakeSpacing.lg) {
                        if familyViewModel.feedbackSubmitted {
                            VStack(spacing: 12) {
                                Image(systemName: "checkmark.circle.fill")
                                    .font(.system(size: 56))
                                    .foregroundStyle(theme.secondary)
                                Text(L.feedbackSuccessTitle).font(.headline)
                                Text(L.feedbackSuccessMessage)
                                    .font(.subheadline).foregroundStyle(.secondary)
                                    .multilineTextAlignment(.center)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(24)
                            .famWakeCard(cornerRadius: 24, isDark: colorScheme == .dark)
                            .task {
                                try? await Task.sleep(nanoseconds: 2_500_000_000)
                                familyViewModel.resetFeedbackState()
                                dismiss()
                            }
                        } else {
                            if let err = familyViewModel.feedbackError {
                                FamWakeBanner(text: err, severity: .error)
                            }

                            VStack(alignment: .leading, spacing: FamWakeSpacing.md) {
                                Text(L.feedbackIntro)
                                    .font(.subheadline).foregroundStyle(theme.onSurfaceVariant)

                                VStack(alignment: .leading, spacing: 6) {
                                    Text(L.feedbackCategoryLabel)
                                        .font(.caption.weight(.medium))
                                        .foregroundStyle(theme.onSurfaceVariant)
                                    Picker(L.feedbackCategoryLabel, selection: $selectedCategory) {
                                        ForEach(categories.indices, id: \.self) { i in
                                            Text(categories[i]).tag(i)
                                        }
                                    }
                                    .pickerStyle(.menu)
                                    .accessibilityLabel(L.feedbackCategoryLabel)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .padding(.horizontal, 12)
                                    .frame(minHeight: 52)
                                    .background(
                                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                                            .fill(colorScheme == .dark ? theme.surfaceVariant.opacity(0.55) : Color(.secondarySystemBackground))
                                    )
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                                            .stroke(theme.outline.opacity(0.25), lineWidth: 1)
                                    )
                                }

                                VStack(alignment: .leading, spacing: 6) {
                                    Text(L.feedbackMessageLabel)
                                        .font(.caption.weight(.medium))
                                        .foregroundStyle(theme.onSurfaceVariant)
                                    TextEditor(text: $message)
                                        .scrollContentBackground(.hidden)
                                        .frame(minHeight: 120)
                                        .padding(10)
                                        .background(
                                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                                .fill(colorScheme == .dark ? theme.surfaceVariant.opacity(0.55) : Color(.secondarySystemBackground))
                                        )
                                        .overlay(
                                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                                .stroke(theme.outline.opacity(0.25), lineWidth: 1)
                                        )
                                        .overlay(
                                            Group {
                                                if message.isEmpty {
                                                    Text(L.feedbackMessagePlaceholder)
                                                        .foregroundStyle(.placeholder)
                                                        .padding(16)
                                                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                                                        .allowsHitTesting(false)
                                                }
                                            }
                                        )
                                }

                                FamWakeTextField(
                                    label: L.feedbackEmailLabel,
                                    placeholder: L.feedbackEmailPlaceholder,
                                    text: $email,
                                    leadingIcon: "envelope",
                                    errorMessage: isEmailValid ? nil : L.errorInvalidEmail,
                                    keyboardType: .emailAddress,
                                    autocapitalization: .never,
                                    autocorrectionDisabled: true,
                                    submitLabel: .done
                                )

                                VStack(alignment: .leading, spacing: 4) {
                                    Text(L.feedbackAutoInfoTitle).font(.caption2).foregroundStyle(.secondary)
                                    Text(L.feedbackAutoVersion(appVersion)).font(.caption).foregroundStyle(.secondary)
                                    Text(L.feedbackAutoDevice(deviceModel)).font(.caption).foregroundStyle(.secondary)
                                }
                                .padding(12)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .background(theme.surfaceVariant.opacity(0.4))
                                .clipShape(RoundedRectangle(cornerRadius: 12))

                                HStack(spacing: 12) {
                                    Button(action: { dismiss() }) {
                                        Text(L.feedbackCancel)
                                            .font(.headline)
                                            .foregroundStyle(theme.primary)
                                            .frame(maxWidth: .infinity)
                                            .frame(minHeight: 52)
                                            .background(theme.primary.opacity(0.1))
                                            .clipShape(RoundedRectangle(cornerRadius: 12))
                                    }
                                    .buttonStyle(BounceButtonStyle())

                                    Button(action: sendFeedback) {
                                        Group {
                                            if familyViewModel.isSendingFeedback {
                                                ProgressView().tint(theme.onPrimary)
                                            } else {
                                                Text(L.feedbackSend)
                                                    .font(.headline)
                                            }
                                        }
                                        .foregroundStyle(theme.onPrimary)
                                        .frame(maxWidth: .infinity)
                                        .frame(minHeight: 52)
                                        .background(theme.primary)
                                        .clipShape(RoundedRectangle(cornerRadius: 12))
                                    }
                                    .buttonStyle(BounceButtonStyle())
                                    .disabled(!canSend)
                                    .opacity(canSend ? 1.0 : 0.5)
                                }
                            }
                            .padding(FamWakeSpacing.lg)
                            .famWakeCard(cornerRadius: 24, isDark: colorScheme == .dark)
                        }
                    }
                    .padding(FamWakeSpacing.lg)
                }
            }
            .navigationTitle(L.feedbackTitle)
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
            .onDisappear {
                familyViewModel.resetFeedbackState()
            }
        }
    }

    private func sendFeedback() {
        familyViewModel.sendFeedback(
            category: categories[selectedCategory],
            message: message,
            email: email,
            appVersion: appVersion,
            device: deviceModel
        )
    }
}
