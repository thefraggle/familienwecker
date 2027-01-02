import Foundation
import FirebaseMessaging
import FirebaseFirestore
import FirebaseAuth
import CryptoKit

class MessagingService {
    static let shared = MessagingService()
    
    private init() {}
    
    // Debounce: verhindert doppelte Firestore-Writes wenn mehrere Aufrufer
    // (AuthViewModel + AppState) kurz hintereinander refreshAndSaveToken() aufrufen.
    private var lastSavedToken: String?
    private var lastSaveTime: Date?
    
    // MARK: - Token Management
    
    /// Holt den aktuellen FCM Token und speichert ihn in Firestore – NUR wenn Push aktiviert ist.
    /// Bei deaktiviertem Push wird ein evtl. vorhandener Token aus Firestore gelöscht.
    func refreshAndSaveToken() {
        guard let uid = Auth.auth().currentUser?.uid else { return }
        
        let pushEnabled = UserDefaults.standard.object(forKey: "push_notifications_enabled") as? Bool ?? true
        
        Messaging.messaging().token { token, error in
            if let error = error {
                #if DEBUG
                print("FCM Token anfordern fehlgeschlagen: \(error.localizedDescription)")
                #endif
            } else if let token = token {
                if pushEnabled {
                    // Debounce: gleicher Token innerhalb 30s nicht erneut speichern
                    if let lastToken = self.lastSavedToken,
                       let lastTime = self.lastSaveTime,
                       lastToken == token,
                       Date().timeIntervalSince(lastTime) < 30 {
                        return
                    }
                    #if DEBUG
                    print("FCM Token erhalten: speichere in Firestore (alerts=\(pushEnabled))")
                    #endif
                    self.lastSavedToken = token
                    self.lastSaveTime = Date()
                    self.saveTokenToFirestore(uid: uid, token: token, alertsEnabled: pushEnabled)
                } else {
                    // Token bleibt für stille Background-Alarm-Resyncs registriert (#85)
                    if let lastToken = self.lastSavedToken,
                       let lastTime = self.lastSaveTime,
                       lastToken == token,
                       Date().timeIntervalSince(lastTime) < 30 {
                        return
                    }
                    #if DEBUG
                    print("FCM Token erhalten, aber Push deaktiviert – speichere alertsEnabled=false")
                    #endif
                    self.lastSavedToken = token
                    self.lastSaveTime = Date()
                    self.saveTokenToFirestore(uid: uid, token: token, alertsEnabled: false)
                }
            }
        }
    }
    
    /// Markiert den FCM Token als silent-only (Push-Toggle OFF), damit stille Background-Alarm-Resyncs weiterhin ankommen (#85).
    func deleteToken() {
        guard let uid = Auth.auth().currentUser?.uid else { return }
        
        Messaging.messaging().token { token, error in
            if let token = token {
                self.saveTokenToFirestore(uid: uid, token: token, alertsEnabled: false)
            }
        }
    }
    
    /// Löscht den FCM Token aus Firestore UND lokal (Logout).
    func deleteTokenOnLogout() {
        guard let uid = Auth.auth().currentUser?.uid else { return }
        
        Messaging.messaging().token { token, error in
            if let token = token {
                self.deleteTokenFromFirestore(uid: uid, token: token)
            }
            // FCM Token lokal löschen, damit ein neuer generiert wird beim nächsten Login
            Messaging.messaging().deleteToken { _ in }
        }
    }

    /// Asynchrones Löschen des FCM-Tokens VOR dem Auth-SignOut (um permission-denied zu vermeiden)
    /// bzw. lokale Token-Invalidierung auch nach bereits erfolgter Account-Löschung (uid == nil).
    func deleteTokenOnLogoutAsync() async {
        if let uid = Auth.auth().currentUser?.uid,
           let token = try? await Messaging.messaging().token() {
            let docId = sha256(token)
            do {
                try await Firestore.firestore().collection("users").document(uid).collection("fcmTokens").document(docId).delete()
                #if DEBUG
                print("FCM Token vor Logout erfolgreich aus Firestore gelöscht")
                #endif
            } catch {
                #if DEBUG
                print("FCM Token Firestore-Löschung fehlgeschlagen: \(error.localizedDescription)")
                #endif
            }
        }
        try? await Messaging.messaging().deleteToken()
    }
    
    private func deleteTokenFromFirestore(uid: String, token: String) {
        let docId = sha256(token)
        Firestore.firestore().collection("users").document(uid).collection("fcmTokens").document(docId).delete { error in
            if let error = error {
                #if DEBUG
                print("FCM Token löschen fehlgeschlagen: \(error.localizedDescription)")
                #endif
            } else {
                #if DEBUG
                print("FCM Token aus Firestore gelöscht")
                #endif
            }
        }
    }
    
    private func saveTokenToFirestore(uid: String, token: String, alertsEnabled: Bool = true) {
        let docId = sha256(token)
        let tokenData: [String: Any] = [
            "token": token,
            "platform": "ios",
            "alertsEnabled": alertsEnabled,
            "lastRefresh": FieldValue.serverTimestamp()
        ]
        
        Firestore.firestore().collection("users").document(uid).collection("fcmTokens").document(docId).setData(tokenData, merge: true) { error in
            if let error = error {
                #if DEBUG
                print("FCM Token speichern fehlgeschlagen: \(error.localizedDescription)")
                #endif
            }
        }
    }
    
    private func sha256(_ input: String) -> String {
        let data = Data(input.utf8)
        let hash = SHA256.hash(data: data)
        return hash.compactMap { String(format: "%02x", $0) }.joined()
    }
}
