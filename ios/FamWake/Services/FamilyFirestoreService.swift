import Foundation
import FirebaseFirestore
import FirebaseAuth
import FirebaseFunctions

@MainActor
final class FamilyFirestoreService {
    static let shared = FamilyFirestoreService()
    private let db = Firestore.firestore()
    private let functions = Functions.functions(region: "europe-west3")
    
    private init() {}

    func createFamily(name: String) async throws -> (familyId: String, familyName: String, joinCode: String) {
        guard let uid = Auth.auth().currentUser?.uid else {
            throw NSError(domain: "FamWake", code: 401, userInfo: [NSLocalizedDescriptionKey: "permission_denied"])
        }
        let result = try await functions.httpsCallable("createFamily").call([
            "familyName": name,
            "userId": uid,
            "timeZone": TimeZone.current.identifier
        ])
        guard let data = result.data as? [String: Any],
              let familyId = data["familyId"] as? String,
              let joinCode = data["joinCode"] as? String else {
            throw NSError(domain: "FamWake", code: 500, userInfo: [NSLocalizedDescriptionKey: L.errorGeneric])
        }
        let familyName = data["familyName"] as? String ?? name
        return (familyId, familyName, joinCode)
    }

    func joinFamily(code: String) async throws -> (familyId: String, familyName: String, joinCode: String) {
        let result = try await functions.httpsCallable("joinFamilyByCode").call(["code": code.uppercased()])
        guard let data = result.data as? [String: Any],
              let familyId = data["familyId"] as? String,
              let joinCode = data["joinCode"] as? String else {
            throw NSError(domain: "FamWake", code: 404, userInfo: [NSLocalizedDescriptionKey: "family_not_found"])
        }
        let familyName = data["familyName"] as? String ?? "FamWake"
        return (familyId, familyName, joinCode)
    }

    func leaveFamily(familyId: String, memberId: String?) async throws {
        var params: [String: Any] = ["familyId": familyId]
        if let mid = memberId { params["memberId"] = mid }
        _ = try await functions.httpsCallable("leaveFamily").call(params)
    }

    func deleteFamily(familyId: String) async throws {
        _ = try await functions.httpsCallable("deleteFamily").call(["familyId": familyId])
    }

    func addOrUpdateMember(familyId: String, member: FamilyMember, isNewMember: Bool = false) async throws {
        let docRef = db.collection("families").document(familyId)
            .collection("members").document(member.id)
        let currentUid = Auth.auth().currentUser?.uid
        let isOtherUserClaim = member.claimedByUserId != nil && member.claimedByUserId != currentUid
        let data: [String: Any]
        if isNewMember {
            data = member.toFirestoreMap()
        } else if isOtherUserClaim {
            data = member.toCoordinativeUpdateData()
        } else {
            data = member.toOwnerOrUnclaimedUpdateData()
        }
        try await docRef.setData(data, merge: true)
    }

    func deleteMember(familyId: String, memberId: String) async throws {
        try await db.collection("families").document(familyId).collection("members").document(memberId).delete()
    }

    func togglePauseMember(familyId: String, memberId: String, newPausedState: Bool) async throws {
        try await db.collection("families").document(familyId).collection("members").document(memberId)
            .updateData([
                "isPaused": newPausedState,
                "lastUpdatedAt": FieldValue.serverTimestamp()
            ])
    }

    func setAwake(familyId: String, memberId: String, awake: Bool) async throws {
        try await db.collection("families").document(familyId).collection("members").document(memberId)
            .updateData([
                "isAwakeToday": awake,
                "lastUpdatedAt": FieldValue.serverTimestamp()
            ])
    }

    func updateSnoozeState(familyId: String, memberId: String, snoozeUntil: Date, snoozeCount: Int) async throws {
        trackUserActionNonBlocking(familyId: familyId)
        try await db.collection("families").document(familyId)
            .collection("members").document(memberId)
            .updateData([
                "snoozeUntil": Timestamp(date: snoozeUntil),
                "snoozeCount": snoozeCount,
                "lastUpdatedAt": FieldValue.serverTimestamp()
            ])
    }

    func clearSnoozeState(familyId: String, memberId: String) async throws {
        trackUserActionNonBlocking(familyId: familyId)
        try await db.collection("families").document(familyId)
            .collection("members").document(memberId)
            .updateData([
                "snoozeUntil": FieldValue.delete(),
                "snoozeCount": 0,
                "lastUpdatedAt": FieldValue.serverTimestamp()
            ])
    }

    func updateDeviceAlarmEnabled(familyId: String, memberId: String, enabled: Bool) async throws {
        try await db.collection("families").document(familyId).collection("members").document(memberId)
            .updateData([
                "deviceAlarmEnabled": enabled,
                "lastUpdatedAt": FieldValue.serverTimestamp()
            ])
    }

    func setGlobalBufferMinutes(familyId: String, minutes: Int) async throws {
        try await db.collection("families").document(familyId)
            .updateData(["globalBufferMinutes": minutes])
    }

    func updateVacationUntil(familyId: String, vacationUntil: String?) async throws {
        if let date = vacationUntil {
            try await db.collection("families").document(familyId)
                .updateData(["vacationUntil": date])
        } else {
            try await db.collection("families").document(familyId)
                .updateData(["vacationUntil": FieldValue.delete()])
        }
    }

    func notifyBathroomFree(familyId: String, memberId: String, memberName: String) async throws {
        let data: [String: Any] = [
            "familyId": familyId,
            "memberId": memberId,
            "memberName": memberName
        ]
        _ = try await functions.httpsCallable("notifyBathroomFree").call(data)
    }

    func sendFeedback(category: String, message: String, email: String, appVersion: String, device: String) async throws {
        let data: [String: Any] = [
            "category": category,
            "message": message.trimmingCharacters(in: .whitespacesAndNewlines),
            "email": email.trimmingCharacters(in: .whitespacesAndNewlines),
            "appVersion": appVersion,
            "device": device
        ]
        _ = try await functions.httpsCallable("sendFeedbackEmail").call(data)
    }
    
    func trackUserActionNonBlocking(familyId: String) {
        guard let uid = Auth.auth().currentUser?.uid else { return }
        // Fire-and-forget: Firestore reiht dies vor dem direkt folgenden Write in die lokale FIFO-Queue ein,
        // ohne Offline-Writes auf einen Server-ACK zu blockieren.
        db.collection("users").document(uid)
            .collection("pushMeta").document("user_action")
            .setData([
                "familyId": familyId,
                "timestamp": FieldValue.serverTimestamp()
            ])
    }

    func trackUserAction(familyId: String) async {
        trackUserActionNonBlocking(familyId: familyId)
    }

    /// Lädt Familie & Mitglieder im Hintergrund direkt vom Server und aktualisiert UserDefaults + LocalMemberStore (#85).
    func syncFamilySnapshotToLocalCache(familyId: String) async -> Bool {
        guard Auth.auth().currentUser != nil, !familyId.isEmpty else { return false }
        do {
            let familyRef = db.collection("families").document(familyId)
            let familyDoc = try await familyRef.getDocument(source: .server)
            guard familyDoc.exists, let famData = familyDoc.data() else { return false }

            let membersSnap = try await familyRef.collection("members").getDocuments(source: .server)
            let parsedMembers = membersSnap.documents.map {
                FamilyMember.fromFirestore($0.data(), id: $0.documentID)
            }

            if let vac = famData["vacationUntil"] as? String, !vac.isEmpty {
                UserDefaults.standard.set(vac, forKey: "vacation_until")
            } else {
                UserDefaults.standard.removeObject(forKey: "vacation_until")
            }
            let buf = famData["globalBufferMinutes"] as? Int ?? 0
            UserDefaults.standard.set(buf, forKey: "global_buffer_minutes")

            LocalMemberStore.shared.save(members: parsedMembers, familyId: familyId)
            AlarmService.shared.scheduleEveningReminder()
            return true
        } catch {
            #if DEBUG
            print("syncFamilySnapshotToLocalCache failed: \(error.localizedDescription)")
            #endif
            return false
        }
    }

    func resetMembersBatch(familyId: String, membersToUpdate: [FamilyMember], todayStr: String) async throws {
        var idx = 0
        while idx < membersToUpdate.count {
            let chunk = Array(membersToUpdate[idx..<min(idx + 450, membersToUpdate.count)])
            let batch = db.batch()
            for member in chunk {
                let ref = db.collection("families").document(familyId).collection("members").document(member.id)
                var updates: [String: Any] = [
                    "isAwakeToday": false,
                    "lastResetDate": todayStr,
                    "lastUpdatedAt": FieldValue.serverTimestamp(),
                    "snoozeCount": 0,
                    "snoozeUntil": FieldValue.delete()
                ]
                if member.claimedByUserId == nil {
                    updates["isPaused"] = false
                }
                batch.updateData(updates, forDocument: ref)
            }
            try await batch.commit()
            idx += 450
        }
    }

    func saveMembersOrderBatch(familyId: String, members: [FamilyMember]) async throws {
        var idx = 0
        while idx < members.count {
            let chunk = Array(members[idx..<min(idx + 450, members.count)])
            let batch = db.batch()
            for member in chunk {
                let ref = db.collection("families").document(familyId).collection("members").document(member.id)
                var updatePayload: [String: Any] = [
                    "sequenceOrder": member.sequenceOrder,
                    "lastUpdatedAt": FieldValue.serverTimestamp()
                ]
                if let dp = member.toFirestoreMap()["dayProfiles"] {
                    updatePayload["dayProfiles"] = dp
                }
                batch.updateData(updatePayload, forDocument: ref)
            }
            try await batch.commit()
            idx += 450
        }
    }

    func claimProfile(familyId: String, memberId: String, uid: String, userName: String, deviceId: String, force: Bool, fallbackMember: FamilyMember? = nil) async throws -> Bool {
        let docRef = db.collection("families").document(familyId).collection("members").document(memberId)
        let success = try await db.runTransaction({ (transaction, errorPointer) -> Any? in
            let snapshot: DocumentSnapshot
            do {
                try snapshot = transaction.getDocument(docRef)
            } catch let error as NSError {
                errorPointer?.pointee = error
                return false
            }

            if !snapshot.exists {
                if var fallback = fallbackMember {
                    fallback.claimedByUserId = uid
                    fallback.claimedByUserName = userName
                    fallback.claimedByDeviceId = deviceId
                    fallback.deviceAlarmEnabled = true
                    fallback.isPaused = false
                    transaction.setData(fallback.toFirestoreMap(), forDocument: docRef, merge: true)
                    return true
                } else {
                    let err = NSError(domain: FirestoreErrorDomain, code: FirestoreErrorCode.notFound.rawValue, userInfo: [NSLocalizedDescriptionKey: "Member document does not exist"])
                    errorPointer?.pointee = err
                    return false
                }
            }
            
            let existingClaim = snapshot.data()?["claimedByUserId"] as? String
            if force || existingClaim == nil || existingClaim == uid {
                transaction.updateData([
                    "claimedByUserId": uid,
                    "claimedByUserName": userName,
                    "claimedByDeviceId": deviceId,
                    "deviceAlarmEnabled": true,
                    "isPaused": false,
                    "lastUpdatedAt": FieldValue.serverTimestamp()
                ], forDocument: docRef)
                return true
            } else {
                let err = NSError(domain: "FamWake", code: 409, userInfo: [NSLocalizedDescriptionKey: "profile_taken"])
                errorPointer?.pointee = err
                return false
            }
        }) as? Bool ?? false
        return success
    }

    func unclaimProfile(familyId: String, memberId: String, uid: String) async throws {
        let docRef = db.collection("families").document(familyId).collection("members").document(memberId)
        _ = try await db.runTransaction({ (transaction, errorPointer) -> Any? in
            let snapshot: DocumentSnapshot
            do {
                try snapshot = transaction.getDocument(docRef)
            } catch let error as NSError {
                errorPointer?.pointee = error
                return false
            }
            let existingClaim = snapshot.data()?["claimedByUserId"] as? String
            if existingClaim == uid {
                transaction.updateData([
                    "claimedByUserId": FieldValue.delete(),
                    "claimedByUserName": FieldValue.delete(),
                    "claimedByDeviceId": FieldValue.delete(),
                    "isAwakeToday": false,
                    "lastUpdatedAt": FieldValue.serverTimestamp()
                ], forDocument: docRef)
                return true
            }
            return false
        })
    }
}
