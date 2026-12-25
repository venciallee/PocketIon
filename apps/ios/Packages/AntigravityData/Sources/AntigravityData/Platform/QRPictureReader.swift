#if canImport(CoreImage) && canImport(Vision)
import CoreImage
import Foundation
import Vision

/// The QR codes in a picture somebody picked.
public enum QRPictureReader {
    /// Empty when there is no code in the picture. Throws when it is no picture that can be read.
    public static func codes(in imageData: Data) async throws -> [String] {
        try await Task.detached(priority: .userInitiated) {
            let image = CIImage(data: imageData, options: [.applyOrientationProperty: true])
            let found = image.map(codesWithCoreImage) ?? []
            guard found.isEmpty else { return found }
            do {
                return try codesWithVision(imageData)
            } catch where image != nil {
                // Core Image has read the picture and found nothing in it, so that is the answer.
                return []
            }
        }.value
    }

    private static func codesWithCoreImage(_ image: CIImage) -> [String] {
        let detector = CIDetector(
            ofType: CIDetectorTypeQRCode,
            context: nil,
            options: [CIDetectorAccuracy: CIDetectorAccuracyHigh]
        )
        return (detector?.features(in: image) ?? []).compactMap { ($0 as? CIQRCodeFeature)?.messageString }
    }

    private static func codesWithVision(_ imageData: Data) throws -> [String] {
        let request = VNDetectBarcodesRequest()
        request.symbologies = [.qr]
        try VNImageRequestHandler(data: imageData, options: [:]).perform([request])
        return (request.results ?? []).compactMap(\.payloadStringValue)
    }
}
#endif
