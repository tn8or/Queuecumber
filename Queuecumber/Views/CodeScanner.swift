// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import AVFoundation
import SwiftUI

/// The camera, looking for the QR code another device shows. Other QR codes
/// are ignored. Nothing is recorded.
struct CodeScanner: View {
    /// Whether a code is the kind looked for.
    let accepts: (String) -> Bool
    let onCode: (String) -> Void
    @Environment(\.dismiss) private var dismiss

    /// Whether there is a camera and the app may use it; asks the first time.
    static func cameraIsAvailable() async -> Bool {
        guard AVCaptureDevice.default(for: .video) != nil else { return false }
        return await AVCaptureDevice.requestAccess(for: .video)
    }

    var body: some View {
        NavigationStack {
            CameraView(accepts: accepts, onCode: onCode)
                .ignoresSafeArea()
                .overlay(alignment: .bottom) {
                    Text("Point the camera at the QR code on the other device.")
                        .padding()
                        .background(.regularMaterial, in: .rect(cornerRadius: 12))
                        .padding()
                }
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Cancel") { dismiss() }
                    }
                }
        }
    }
}

private struct CameraView: UIViewRepresentable {
    let accepts: (String) -> Bool
    let onCode: (String) -> Void

    func makeUIView(context: Context) -> CameraPreview { CameraPreview(accepts: accepts, onCode: onCode) }
    func updateUIView(_ view: CameraPreview, context: Context) {}
    static func dismantleUIView(_ view: CameraPreview, coordinator: ()) { view.stop() }
}

private final class CameraPreview: UIView, AVCaptureMetadataOutputObjectsDelegate {
    override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
    private var preview: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }

    /// Configured here, then only started and stopped, on `queue`: both take a while.
    nonisolated(unsafe) private let session = AVCaptureSession()
    private let queue = DispatchQueue(label: "dk.queuecumber.scanner")
    private var rotation: AVCaptureDevice.RotationCoordinator?
    private let accepts: (String) -> Bool
    private var onCode: ((String) -> Void)?

    init(accepts: @escaping (String) -> Bool, onCode: @escaping (String) -> Void) {
        self.accepts = accepts
        self.onCode = onCode
        super.init(frame: .zero)
        backgroundColor = .black
        guard let camera = AVCaptureDevice.default(for: .video),
              let input = try? AVCaptureDeviceInput(device: camera), session.canAddInput(input) else { return }
        session.addInput(input)
        let output = AVCaptureMetadataOutput()
        guard session.canAddOutput(output) else { return }
        session.addOutput(output)
        output.setMetadataObjectsDelegate(self, queue: .main)
        output.metadataObjectTypes = [.qr]
        preview.session = session
        preview.videoGravity = .resizeAspectFill
        rotation = AVCaptureDevice.RotationCoordinator(device: camera, previewLayer: preview)
        queue.async { [self] in session.startRunning() }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("Not made from a storyboard") }

    func stop() {
        onCode = nil
        queue.async { [self] in session.stopRunning() }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        // Upright on an iPad held any way.
        guard let angle = rotation?.videoRotationAngleForHorizonLevelPreview,
              let connection = preview.connection, connection.isVideoRotationAngleSupported(angle) else { return }
        connection.videoRotationAngle = angle
    }

    nonisolated func metadataOutput(
        _ output: AVCaptureMetadataOutput, didOutput objects: [AVMetadataObject], from connection: AVCaptureConnection
    ) {
        let texts = objects.compactMap { ($0 as? AVMetadataMachineReadableCodeObject)?.stringValue }
        // The delegate queue is the main one.
        MainActor.assumeIsolated {
            guard let code = texts.first(where: accepts), let onCode else { return }
            // Once: the camera sees the same code many times a second.
            self.onCode = nil
            onCode(code)
        }
    }
}
