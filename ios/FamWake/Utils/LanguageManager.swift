import Foundation

/// Verwaltet die App-Sprache zur Laufzeit.
/// Wenn der Nutzer eine andere Sprache wählt, wird ein neues Bundle geladen
/// und L.bundle zeigt darauf – alle L.xxx-Properties liefern dann sofort die neue Sprache.
final class LanguageManager {
    static let shared = LanguageManager()

    private(set) var bundle: Bundle = .main

    var currentLocale: Locale {
        let saved = UserDefaults.standard.string(forKey: "language") ?? "system"
        let code = resolvedCode(saved)
        if code == "gsw" {
            return Locale(identifier: "gsw_CH")
        } else if code == "swg" || code == "ksh" {
            return Locale(identifier: "de_DE")
        } else if code == "zh" || code == "zh-Hans" {
            return Locale(identifier: "zh-Hans")
        }
        return Locale(identifier: code)
    }

    var currentLanguage: String {
        let saved = UserDefaults.standard.string(forKey: "language") ?? "system"
        return resolvedCode(saved)
    }

    var isGerman: Bool {
        let lang = currentLanguage
        return lang == "de" || dialectCodes.contains(lang)
    }

    private init() {
        let saved = UserDefaults.standard.string(forKey: "language") ?? "system"
        apply(saved)
    }

    func apply(_ langCode: String) {
        let code = resolvedCode(langCode)
        let candidates = code == "zh-Hans" ? ["zh-Hans", "zh"] : [code, String(code.prefix(2)).lowercased()]
        for candidate in candidates {
            if let path = Bundle.main.path(forResource: candidate, ofType: "lproj"),
               let b = Bundle(path: path) {
                bundle = b
                return
            }
            if let url = Bundle.main.url(forResource: candidate, withExtension: "lproj"),
               let b = Bundle(url: url) {
                bundle = b
                return
            }
        }
        bundle = .main
    }

    // Löst "system", Sprachvarianten und Dialekte in den tatsächlichen Bundle-Code auf
    private func resolvedCode(_ code: String) -> String {
        var raw = code.trimmingCharacters(in: .whitespacesAndNewlines)
        if raw.isEmpty || raw == "system" {
            raw = Locale.preferredLanguages.first ?? "en"
        }
        let lower = raw.lowercased()
        let primary = lower.split(whereSeparator: { $0 == "-" || $0 == "_" }).first.map(String.init) ?? "en"
        if primary == "no" || primary == "nb" || primary == "nn" { return "nb" }
        if primary == "in" || primary == "id" { return "id" }
        if primary == "zh" { return "zh-Hans" }
        if dialectCodes.contains(primary) { return primary }
        return supported.contains(primary) ? primary : "en"
    }

    private let baseCodes    = ["en", "da", "de", "es", "fr", "it", "ja", "ko", "nl", "no", "nb", "pl", "pt", "ru", "sv", "tr", "uk", "zh", "zh-Hans", "id", "vi", "bn", "mr", "hi"]
    private let dialectCodes = ["gsw", "swg", "ksh"]
    private let supported    = ["en", "da", "de", "es", "fr", "it", "ja", "ko", "nl", "no", "nb", "pl", "pt", "ru", "sv", "tr", "uk", "zh", "zh-Hans", "id", "vi", "bn", "mr", "hi", "gsw", "swg", "ksh"]
}
