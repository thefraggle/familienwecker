import XCTest
@testable import FamWake

final class FirebaseErrorMapperTests: XCTestCase {

    func testMap_notFoundErrors_returnsFamilyNotFound() {
        struct MockError: LocalizedError {
            var errorDescription: String?
        }

        let err1 = MockError(errorDescription: "Error: family_not_found in Firestore")
        XCTAssertEqual(FirebaseErrorMapper.map(err1), L.errorFamilyNotFound)

        let err2 = MockError(errorDescription: "Requested document was not-found")
        XCTAssertEqual(FirebaseErrorMapper.map(err2), L.errorFamilyNotFound)
    }

    func testMap_invalidCodeErrors_returnsInvalidCode() {
        struct MockError: LocalizedError {
            var errorDescription: String?
        }

        let err1 = MockError(errorDescription: "invalid-argument: Code does not exist")
        XCTAssertEqual(FirebaseErrorMapper.map(err1), L.errorInvalidCode)

        let err2 = MockError(errorDescription: "invalid_code format entered")
        XCTAssertEqual(FirebaseErrorMapper.map(err2), L.errorInvalidCode)
    }

    func testMap_networkErrors_returnsNetworkError() {
        struct MockError: LocalizedError {
            var errorDescription: String?
        }

        let err1 = MockError(errorDescription: "Network connection lost")
        XCTAssertEqual(FirebaseErrorMapper.map(err1), L.errorNetwork)

        let err2 = MockError(errorDescription: "Device is offline")
        XCTAssertEqual(FirebaseErrorMapper.map(err2), L.errorNetwork)
    }

    func testMap_permissionDeniedErrors_returnsPermissionDenied() {
        struct MockError: LocalizedError {
            var errorDescription: String?
        }

        let err1 = MockError(errorDescription: "Missing or insufficient permissions.")
        XCTAssertEqual(FirebaseErrorMapper.map(err1), L.errorPermissionDenied)

        let err2 = MockError(errorDescription: "PERMISSION_DENIED: Caller does not have permission")
        XCTAssertEqual(FirebaseErrorMapper.map(err2), L.errorPermissionDenied)
    }

    func testMap_unknownErrors_returnsGenericErrorWithDescription() {
        struct MockError: LocalizedError {
            var errorDescription: String?
        }

        let err = MockError(errorDescription: "Something weird happened")
        let result = FirebaseErrorMapper.map(err)
        XCTAssertTrue(result.contains(L.errorGeneric))
        XCTAssertTrue(result.contains("Something weird happened"))
    }

    func testMap_urlErrorDomain_returnsNetworkRegardlessOfLocaleText() {
        let err = NSError(domain: NSURLErrorDomain, code: NSURLErrorNotConnectedToInternet, userInfo: [
            NSLocalizedDescriptionKey: "Es besteht scheinbar keine Verbindung zum Internet."
        ])
        XCTAssertEqual(FirebaseErrorMapper.map(err), L.errorNetwork)
    }

    func testMap_functionsResourceExhausted_returnsTooManyRequests() {
        let err = NSError(domain: "FIRFunctionsErrorDomain", code: 8, userInfo: [
            NSLocalizedDescriptionKey: "TOO_MANY_REQUESTS"
        ])
        XCTAssertEqual(FirebaseErrorMapper.map(err), L.errorTooManyRequests)
    }

    func testMap_isCancellation_identifiesCancellationErrors() {
        XCTAssertTrue(FirebaseErrorMapper.isCancellation(CancellationError()))
        let urlCancelled = NSError(domain: NSURLErrorDomain, code: NSURLErrorCancelled, userInfo: nil)
        XCTAssertTrue(FirebaseErrorMapper.isCancellation(urlCancelled))
    }
}
