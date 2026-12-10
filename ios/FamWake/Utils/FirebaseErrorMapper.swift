import Foundation

/// Shared Firebase error mapper for Firestore/Functions errors.
/// Auth-specific errors use AuthViewModel's own mapper (uses AuthErrorCode).
enum FirebaseErrorMapper {
    static func isCancellation(_ error: Error) -> Bool {
        if error is CancellationError { return true }
        let nsError = error as NSError
        return nsError.domain == NSURLErrorDomain && nsError.code == NSURLErrorCancelled
    }

    static func mapOrNil(_ error: Error) -> String? {
        guard !isCancellation(error) else { return nil }
        return map(error)
    }

    static func map(_ error: Error) -> String {
        let nsError = error as NSError
        if nsError.domain == NSURLErrorDomain {
            switch nsError.code {
            case NSURLErrorNotConnectedToInternet,
                 NSURLErrorTimedOut,
                 NSURLErrorCannotFindHost,
                 NSURLErrorCannotConnectToHost,
                 NSURLErrorNetworkConnectionLost,
                 NSURLErrorDataNotAllowed,
                 NSURLErrorInternationalRoamingOff:
                return L.errorNetwork
            default:
                break
            }
        }
        if nsError.domain == "FIRFirestoreErrorDomain" {
            switch nsError.code {
            case 8: // RESOURCE_EXHAUSTED
                return L.errorTooManyRequests
            case 4, 14: // DEADLINE_EXCEEDED, UNAVAILABLE
                return L.errorNetwork
            case 7: // PERMISSION_DENIED
                return L.errorPermissionDenied
            case 5: // NOT_FOUND
                return L.errorFamilyNotFound
            default:
                break
            }
        }
        if nsError.domain == "FIRFunctionsErrorDomain" {
            switch nsError.code {
            case 8: // RESOURCE_EXHAUSTED
                return L.errorTooManyRequests
            case 4, 14: // DEADLINE_EXCEEDED, UNAVAILABLE
                return L.errorNetwork
            case 7: // PERMISSION_DENIED
                return L.errorPermissionDenied
            case 5: // NOT_FOUND
                return L.errorFamilyNotFound
            default:
                break
            }
        }

        let msg = error.localizedDescription.lowercased()
        if msg.contains("family_not_found") || msg.contains("not-found") || msg.contains("not found") {
            return L.errorFamilyNotFound
        }
        if msg.contains("invalid-argument") || msg.contains("invalid_code") {
            return L.errorInvalidCode
        }
        if msg.contains("network") || msg.contains("offline") || msg.contains("internet") {
            return L.errorNetwork
        }
        if msg.contains("permission-denied") || msg.contains("permission_denied") || msg.contains("insufficient permissions") {
            return L.errorPermissionDenied
        }
        #if DEBUG
        return "\(L.errorGeneric) (\(error.localizedDescription))"
        #else
        return L.errorGeneric
        #endif
    }
}
