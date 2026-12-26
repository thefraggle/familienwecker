import SwiftUI

struct SettingsComponents: View {
    var body: some View {
        EmptyView()
    }
}

struct SettingsCardContainer<Content: View>: View {
    @Environment(\.colorScheme) private var colorScheme
    private var isDark: Bool { colorScheme == .dark }
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: FamWakeSpacing.md) {
            content()
        }
        .padding(FamWakeSpacing.lg)
        .frame(maxWidth: .infinity, alignment: .leading)
        .famWakeCard(cornerRadius: 24, isDark: isDark)
    }
}

struct SettingsSectionHeader: View {
    @Environment(\.colorScheme) private var colorScheme
    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }
    let icon: String
    let title: String

    var body: some View {
        HStack(spacing: FamWakeSpacing.sm) {
            Image(systemName: icon)
                .foregroundStyle(theme.primary)
            Text(title)
                .font(.headline).fontWeight(.bold)
                .foregroundStyle(theme.onSurface)
        }
    }
}

struct SettingsSectionLabel: View {
    @Environment(\.colorScheme) private var colorScheme
    private var theme: FamWakeTheme { FamWakeTheme.current(for: colorScheme) }
    let icon: String?
    let text: String

    var body: some View {
        HStack(spacing: 6) {
            if let icon {
                Image(systemName: icon)
                    .font(.caption2).foregroundStyle(theme.primary)
            }
            Text(text)
                .font(.caption).foregroundStyle(theme.onSurfaceVariant.opacity(0.75))
        }
    }
}
