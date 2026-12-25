// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import CoreImage.CIFilterBuiltins
import SwiftUI

/// Black on white in dark mode too: not every reader takes it the other way round.
struct QRCodeImage: View {
    let text: String
    let label: LocalizedStringKey

    var body: some View {
        if let image = Self.draw(text) {
            Image(uiImage: image)
                .interpolation(.none)
                .resizable()
                .scaledToFit()
                // The light edge a QR code needs.
                .padding(16)
                .background(.white)
                .accessibilityLabel(label)
        }
    }

    /// One pixel per module; the view scales it up.
    private static func draw(_ text: String) -> UIImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage,
              let image = CIContext().createCGImage(output, from: output.extent) else { return nil }
        return UIImage(cgImage: image)
    }
}
