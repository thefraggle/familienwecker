import SwiftUI
import Lottie

// MARK: - Spacing Scale (1:1 Android FamWakeSpacing)
enum FamWakeSpacing {
    static let xs: CGFloat = 4
    static let sm: CGFloat = 8
    static let md: CGFloat = 12
    static let lg: CGFloat = 16
    static let xl: CGFloat = 24
}

// MARK: - FamWake Title Helper
/// Renders "FamWake" bold + rest of the localized app name regular.
/// Input: "FamWake Familienwecker" → **FamWake** Familienwecker
func famWakeTitle(_ fullName: String) -> Text {
    let brandPrefix = L.s("app_name_brand_prefix")
    let prefix = (brandPrefix.isEmpty || brandPrefix == "app_name_brand_prefix") ? "FamWake" : brandPrefix
    if fullName.hasPrefix(prefix) {
        let suffix = String(fullName.dropFirst(prefix.count))
        return Text(prefix).font(.headline).bold() +
               Text(suffix).font(.headline).fontWeight(.regular)
    }
    return Text(fullName).font(.headline)
}

// MARK: - BounceButton Modifier (analog bounceClick, ohne Bounce-Easing & mit Reduce Motion)
struct BounceButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(!reduceMotion && configuration.isPressed ? 0.96 : 1.0)
            .animation(reduceMotion ? nil : .easeOut(duration: 0.12), value: configuration.isPressed)
    }
}

extension Button {
    func bounceStyle() -> some View {
        self.buttonStyle(BounceButtonStyle())
    }
}

// MARK: - FamWake Card Modifier (einheitliche Surface statt Material-Mix)
struct FamWakeCard: ViewModifier {
    var cornerRadius: CGFloat = 24
    var isDark: Bool = false

    func body(content: Content) -> some View {
        let theme = isDark ? FamWakeTheme.dark : FamWakeTheme.light
        content
            .background(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(isDark ? theme.primaryContainer.opacity(0.92) : theme.surface)
            )
            .shadow(color: .black.opacity(isDark ? 0 : 0.06), radius: 10, x: 0, y: 3)
            .overlay(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .stroke(theme.outline.opacity(0.18), lineWidth: 1)
            )
    }
}

extension View {
    func famWakeCard(cornerRadius: CGFloat = 24, isDark: Bool = false) -> some View {
        self.modifier(FamWakeCard(cornerRadius: cornerRadius, isDark: isDark))
    }
}

// MARK: - FamWake Divider
struct FamWakeDivider: View {
    @Environment(\.colorScheme) private var colorScheme
    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }

    var body: some View {
        Divider()
            .background(theme.outline.opacity(0.15))
    }
}

// MARK: - FamWake TextField (ersetzt .textFieldStyle(.roundedBorder))
struct FamWakeTextField: View {
    let label: String
    var placeholder: String = ""
    @Binding var text: String
    var leadingIcon: String? = nil
    var errorMessage: String? = nil
    var isError: Bool = false
    var characterLimitInfo: String? = nil
    var isMonospaced: Bool = false
    var isSecure: Bool = false
    var isDisabled: Bool = false
    var keyboardType: UIKeyboardType = .default
    var textContentType: UITextContentType? = nil
    var autocapitalization: TextInputAutocapitalization = .sentences
    var autocorrectionDisabled: Bool = false
    var submitLabel: SubmitLabel = .done
    var onSubmit: (() -> Void)? = nil

    @Environment(\.colorScheme) private var colorScheme
    @FocusState private var isFocused: Bool
    @State private var showPassword = false

    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }
    private var effectiveError: Bool { isError || (errorMessage != nil && !(errorMessage?.isEmpty ?? true)) }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(label)
                    .font(.caption.weight(.medium))
                    .foregroundStyle(effectiveError ? theme.error : theme.onSurfaceVariant)
                Spacer()
                if let limit = characterLimitInfo {
                    Text(limit)
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(theme.onSurfaceVariant.opacity(0.75))
                }
            }

            HStack(spacing: 10) {
                if let leadingIcon {
                    Image(systemName: leadingIcon)
                        .font(.subheadline)
                        .foregroundStyle(effectiveError ? theme.error : (isFocused ? theme.primary : theme.onSurfaceVariant))
                }

                Group {
                    if isSecure && !showPassword {
                        SecureField(placeholder.isEmpty ? label : placeholder, text: $text)
                    } else {
                        TextField(placeholder.isEmpty ? label : placeholder, text: $text)
                    }
                }
                .font(isMonospaced ? .body.monospaced().weight(.semibold) : .body)
                .keyboardType(keyboardType)
                .textContentType(textContentType)
                .textInputAutocapitalization(autocapitalization)
                .autocorrectionDisabled(autocorrectionDisabled)
                .submitLabel(submitLabel)
                .focused($isFocused)
                .disabled(isDisabled)
                .onSubmit { onSubmit?() }

                if isSecure {
                    Button(action: { showPassword.toggle() }) {
                        Image(systemName: showPassword ? "eye.slash.fill" : "eye.fill")
                            .foregroundStyle(.secondary)
                            .frame(minWidth: 36, minHeight: 36)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(L.s("accessibility_toggle_password"))
                }
            }
            .padding(.horizontal, 14)
            .frame(minHeight: 52)
            .background(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(colorScheme == .dark ? theme.surfaceVariant.opacity(0.55) : Color(.secondarySystemBackground))
            )
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .stroke(
                        effectiveError ? theme.error : (isFocused ? theme.primary : theme.outline.opacity(0.25)),
                        lineWidth: (effectiveError || isFocused) ? 1.5 : 1
                    )
            )
            .opacity(isDisabled ? 0.55 : 1.0)

            if let errorMessage, !errorMessage.isEmpty {
                Text(errorMessage)
                    .font(.caption)
                    .foregroundStyle(theme.error)
            }
        }
    }
}

// MARK: - FamWake SelectField
struct FamWakeSelectField: View {
    let label: String
    let value: String
    var leadingIcon: String? = nil
    var isDisabled: Bool = false
    var action: () -> Void

    @Environment(\.colorScheme) private var colorScheme
    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }

    var body: some View {
        Button(action: action) {
            HStack(spacing: FamWakeSpacing.md) {
                if let leadingIcon {
                    Image(systemName: leadingIcon)
                        .font(.body)
                        .foregroundStyle(theme.primary)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(label)
                        .font(.caption)
                        .foregroundStyle(theme.onSurfaceVariant)
                        .lineLimit(1)
                    Text(value)
                        .font(.body.weight(.medium))
                        .foregroundStyle(theme.onSurface)
                        .lineLimit(1)
                }
                Spacer()
                Image(systemName: "chevron.up.chevron.down")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(theme.onSurfaceVariant)
            }
            .padding(.horizontal, FamWakeSpacing.lg)
            .frame(maxWidth: .infinity)
            .frame(minHeight: 56)
            .background(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(theme.surfaceVariant.opacity(colorScheme == .dark ? 0.45 : 0.4))
            )
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .stroke(theme.outline.opacity(0.28), lineWidth: 1)
            )
        }
        .buttonStyle(BounceButtonStyle())
        .disabled(isDisabled)
        .opacity(isDisabled ? 0.55 : 1.0)
    }
}

// MARK: - FamWake ToggleRow
struct FamWakeToggleRow: View {
    let title: String
    var subtitle: String? = nil
    var leadingIcon: String? = nil
    @Binding var isOn: Bool
    var isDisabled: Bool = false

    @Environment(\.colorScheme) private var colorScheme
    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }

    var body: some View {
        Toggle(isOn: $isOn) {
            HStack(spacing: FamWakeSpacing.md) {
                if let leadingIcon {
                    Image(systemName: leadingIcon)
                        .font(.body)
                        .foregroundStyle(theme.primary)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(.body.weight(.medium))
                        .foregroundStyle(theme.onSurface)
                    if let subtitle, !subtitle.isEmpty {
                        Text(subtitle)
                            .font(.caption)
                            .foregroundStyle(theme.onSurfaceVariant)
                    }
                }
            }
        }
        .tint(theme.secondary)
        .disabled(isDisabled)
        .padding(.vertical, 2)
    }
}

// MARK: - FamWake NavRow
struct FamWakeNavRow: View {
    let title: String
    var subtitle: String? = nil
    let leadingIcon: String
    var isExternal: Bool = false
    var isDestructive: Bool = false
    var isDisabled: Bool = false
    var action: () -> Void

    @Environment(\.colorScheme) private var colorScheme
    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }

    var body: some View {
        Button(action: action) {
            HStack(spacing: FamWakeSpacing.md) {
                Image(systemName: leadingIcon)
                    .font(.body)
                    .foregroundStyle(isDestructive ? theme.error : theme.primary)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(.body.weight(.medium))
                        .foregroundStyle(isDestructive ? theme.error : theme.onSurface)
                        .lineLimit(1)
                    if let subtitle, !subtitle.isEmpty {
                        Text(subtitle)
                            .font(.caption)
                            .foregroundStyle(theme.onSurfaceVariant)
                            .lineLimit(1)
                    }
                }
                Spacer()
                Image(systemName: isExternal ? "arrow.up.right" : "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(isDestructive ? theme.error : theme.onSurfaceVariant)
            }
            .padding(.horizontal, FamWakeSpacing.lg)
            .padding(.vertical, FamWakeSpacing.md)
            .frame(maxWidth: .infinity)
            .frame(minHeight: 52)
            .background(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(isDestructive ? theme.errorContainer.opacity(0.25) : theme.surfaceVariant.opacity(colorScheme == .dark ? 0.45 : 0.4))
            )
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .stroke(isDestructive ? theme.error.opacity(0.3) : theme.outline.opacity(0.18), lineWidth: 1)
            )
        }
        .buttonStyle(BounceButtonStyle())
        .disabled(isDisabled)
        .opacity(isDisabled ? 0.55 : 1.0)
    }
}

// MARK: - FamWake Stepper
struct FamWakeStepper: View {
    let valueText: String
    let canDecrease: Bool
    let canIncrease: Bool
    let decreaseLabel: String
    let increaseLabel: String
    var isEmphasized: Bool = true
    var isItalic: Bool = false
    let onDecrease: () -> Void
    let onIncrease: () -> Void

    @Environment(\.colorScheme) private var colorScheme
    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }

    var body: some View {
        HStack(spacing: 0) {
            Button(action: {
                UIImpactFeedbackGenerator(style: .light).impactOccurred()
                onDecrease()
            }) {
                Image(systemName: "minus")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(canDecrease ? theme.primary : theme.onSurfaceVariant.opacity(0.35))
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(!canDecrease)
            .accessibilityLabel(decreaseLabel)

            Text(valueText)
                .font(.subheadline)
                .fontWeight(isEmphasized ? .semibold : .regular)
                .italic(isItalic)
                .foregroundStyle(theme.onSurface)
                .frame(minWidth: 58)
                .multilineTextAlignment(.center)

            Button(action: {
                UIImpactFeedbackGenerator(style: .light).impactOccurred()
                onIncrease()
            }) {
                Image(systemName: "plus")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(canIncrease ? theme.primary : theme.onSurfaceVariant.opacity(0.35))
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(!canIncrease)
            .accessibilityLabel(increaseLabel)
        }
        .background(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(theme.surfaceVariant.opacity(colorScheme == .dark ? 0.5 : 0.45))
        )
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .stroke(theme.outline.opacity(0.2), lineWidth: 1)
        )
    }
}

// MARK: - FamWake Banner
enum FamWakeBannerSeverity {
    case info, warning, error, success
}

struct FamWakeBanner: View {
    var title: String? = nil
    let text: String
    var severity: FamWakeBannerSeverity = .info
    var actionLabel: String? = nil
    var onAction: (() -> Void)? = nil
    var onDismiss: (() -> Void)? = nil

    @Environment(\.colorScheme) private var colorScheme
    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }
    private var isDark: Bool { colorScheme == .dark }

    private var cleanTitle: String? {
        title?.replacingOccurrences(of: "⚠️", with: "").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private var cleanText: String {
        text.replacingOccurrences(of: "⚠️", with: "").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private var palette: (bg: Color, fg: Color, icon: String) {
        switch severity {
        case .error:
            return (isDark ? theme.errorContainer.opacity(0.78) : theme.errorContainer, theme.onErrorContainer, "exclamationmark.circle.fill")
        case .warning:
            return (isDark ? Color.snoozeAmberDark : Color.snoozeAmberLight, isDark ? Color.snoozeTextDark : Color.snoozeTextLight, "exclamationmark.triangle.fill")
        case .success:
            return (isDark ? Color.onlineGreenDark : Color.onlineGreenLight, isDark ? Color.onlineIconDark : Color.onlineIconLight, "checkmark.circle.fill")
        case .info:
            return (isDark ? theme.primaryContainer.opacity(0.9) : theme.surfaceVariant.opacity(0.7), theme.onSurface, "info.circle.fill")
        }
    }

    var body: some View {
        let colors = palette
        VStack(alignment: .leading, spacing: FamWakeSpacing.sm) {
            HStack(alignment: .top, spacing: FamWakeSpacing.md) {
                Image(systemName: colors.icon)
                    .foregroundStyle(colors.fg)
                    .font(.body)
                    .padding(.top, 2)
                VStack(alignment: .leading, spacing: 4) {
                    if let cleanTitle, !cleanTitle.isEmpty {
                        Text(cleanTitle)
                            .font(.subheadline.weight(.bold))
                            .foregroundStyle(colors.fg)
                    }
                    Text(cleanText)
                        .font(.subheadline)
                        .foregroundStyle(colors.fg.opacity(cleanTitle == nil ? 1.0 : 0.9))
                }
                Spacer(minLength: 4)
                if let onDismiss {
                    Button(action: onDismiss) {
                        Image(systemName: "xmark")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(colors.fg)
                            .frame(minWidth: 36, minHeight: 36)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(L.s("accessibility_close_button"))
                }
            }
            if let actionLabel, let onAction {
                HStack {
                    Spacer()
                    Button(action: onAction) {
                        Text(actionLabel)
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(severity == .info ? theme.primary : colors.fg)
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .padding(FamWakeSpacing.lg)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 24, style: .continuous)
                .fill(colors.bg)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 24, style: .continuous)
                .stroke(colors.fg.opacity(0.25), lineWidth: 1)
        )
    }
}

// MARK: - Background Gradient (analog Android-Gradient)
struct FamWakeBackground: ViewModifier {
    @Environment(\.colorScheme) var colorScheme

    func body(content: Content) -> some View {
        let theme = FamWakeTheme.current(for: colorScheme)
        ZStack {
            LinearGradient(
                colors: colorScheme == .dark
                    ? [theme.surface, theme.background]
                    : [theme.primaryContainer.opacity(0.5), theme.background],
                startPoint: .top,
                endPoint: .bottom
            )
            .ignoresSafeArea()
            content
        }
    }
}

extension View {
    func famWakeBackground() -> some View {
        self.modifier(FamWakeBackground())
    }
}

// MARK: - Tooltip Bubble (analog TooltipBubble.kt)
struct TooltipBubble: View {
    var text: String
    var onDismiss: () -> Void
    @Environment(\.colorScheme) var colorScheme

    var body: some View {
        HStack(alignment: .top, spacing: 8) {
            Image(systemName: "lightbulb.fill")
                .foregroundColor(Color.tooltipYellow)
                .font(.caption)
                .padding(.top, 2)
            Text(text)
                .font(.caption).italic()
                .foregroundStyle(Color.nightBlue150)
                .lineSpacing(3)
            Spacer()
            Button(action: onDismiss) {
                Image(systemName: "xmark")
                    .foregroundStyle(Color.nightBlue150.opacity(0.85))
                    .font(.caption)
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(L.s("accessibility_close_button"))
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 14)
        .background(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .fill(colorScheme == .dark ? Color.nightBlue800 : Color.nightBlue700)
                .shadow(color: .black.opacity(0.15), radius: 6, x: 0, y: 3)
        )
    }
}

// MARK: - Sync Rotation Animation
struct RotatingIcon: View {
    let systemName: String
    var color: Color = .accentColor

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var rotation: Double = 0

    var body: some View {
        Image(systemName: systemName)
            .foregroundStyle(color)
            .rotationEffect(.degrees(rotation))
            .onAppear {
                guard !reduceMotion else { return }
                withAnimation(.linear(duration: 1).repeatForever(autoreverses: false)) {
                    rotation = 360
                }
            }
    }
}

// MARK: - Empty State (Lottie-Style SwiftUI Animation)
struct EmptyStateView: View {
    var title: String
    var description: String
    var lottieName: String

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(spacing: 20) {
            Text(title)
                .font(.title3).fontWeight(.bold)
                .multilineTextAlignment(.center)
                .padding(.top, 4)

            Text(description)
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .lineSpacing(4)

            LottieView(animation: .named(lottieName))
                .playing(loopMode: reduceMotion ? .playOnce : .loop)
                .animationSpeed(0.7)
                .frame(width: 240, height: 240)
        }
        .padding(32)
    }
}
