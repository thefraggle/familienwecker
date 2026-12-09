import SwiftUI

/// Initialen-Kreis – wiederverwendbar für Member-Listen & Schedule-Cards.
/// Farbe wird deterministisch aus dem Namens-Hash berechnet (wie Android).
struct InitialsAvatar: View {
    let name: String
    let size: CGFloat

    /// WCAG-AA-konforme Palette (>= 5.5:1 Kontrast zu Weiß, 1:1 synchron mit Android InitialsAvatar.kt)
    private static let palette: [Color] = [
        Color(red: 0xB5 / 255.0, green: 0x35 / 255.0, blue: 0x43 / 255.0), // Rosé
        Color(red: 0xA8 / 255.0, green: 0x4D / 255.0, blue: 0x17 / 255.0), // Pfirsich
        Color(red: 0x8A / 255.0, green: 0x62 / 255.0, blue: 0x00 / 255.0), // Gold
        Color(red: 0x2E / 255.0, green: 0x6E / 255.0, blue: 0x36 / 255.0), // Salbei
        Color(red: 0x17 / 255.0, green: 0x6E / 255.0, blue: 0x6E / 255.0), // Teal
        Color(red: 0x1E / 255.0, green: 0x60 / 255.0, blue: 0x8A / 255.0), // Sky
        Color(red: 0x30 / 255.0, green: 0x53 / 255.0, blue: 0x9E / 255.0), // Blau
        Color(red: 0x60 / 255.0, green: 0x40 / 255.0, blue: 0x9E / 255.0), // Lavendel
        Color(red: 0x88 / 255.0, green: 0x38 / 255.0, blue: 0x85 / 255.0), // Mauve
        Color(red: 0xAD / 255.0, green: 0x32 / 255.0, blue: 0x62 / 255.0), // Pink
    ]

    /// Erste(n) Buchstaben der ersten zwei Wörter – z.B. "Max Müller" → "MM"
    private var initials: String {
        let words = name
            .trimmingCharacters(in: .whitespaces)
            .split(separator: " ")
        switch words.count {
        case 0:
            return "?"
        case 1:
            return String(words[0].prefix(2)).uppercased()
        default:
            let first = words[0].prefix(1)
            let second = words[1].prefix(1)
            return "\(first)\(second)".uppercased()
        }
    }

    private var paletteIndex: Int {
        var h: UInt32 = 5381
        for unicodeScalar in name.unicodeScalars {
            h = ((h << 5) &+ h) &+ unicodeScalar.value
        }
        return Int(h % UInt32(Self.palette.count))
    }

    /// Deterministische Farbwahl basierend auf dem stabilen String-Hash
    private var avatarColor: Color {
        return Self.palette[paletteIndex]
    }

    var body: some View {
        Text(initials)
            .font(.system(size: size * 0.38, weight: .bold, design: .rounded))
            .foregroundStyle(.white)
            .frame(minWidth: size, maxWidth: size)
            .frame(minHeight: size, maxHeight: size)
            .background(avatarColor)
            .clipShape(Circle())
            .accessibilityHidden(true)
    }
}
