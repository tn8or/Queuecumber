// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import SwiftUI
import Sync
import UIKit

/// Where a sync code is typed. The dashes come by themselves. A `TextField`
/// can only put them in after the fact, and then a key pressed meanwhile
/// lands in the wrong place; here each key is handled before it shows.
struct SyncCodeField: View {
    @Binding var code: String

    var body: some View {
        CodeTextView(code: $code)
            .overlay(alignment: .topLeading) {
                if code.isEmpty {
                    Text("Code")
                        .foregroundStyle(.tertiary)
                        .allowsHitTesting(false)
                        .accessibilityHidden(true)
                }
            }
    }
}

private struct CodeTextView: UIViewRepresentable {
    @Binding var code: String

    func makeUIView(context: Context) -> UITextView {
        let view = UITextView()
        view.delegate = context.coordinator
        let size = UIFont.preferredFont(forTextStyle: .body, compatibleWith: UITraitCollection(preferredContentSizeCategory: .large)).pointSize
        view.font = UIFontMetrics(forTextStyle: .body).scaledFont(for: .monospacedSystemFont(ofSize: size, weight: .regular))
        view.adjustsFontForContentSizeCategory = true
        view.backgroundColor = .clear
        view.textContainerInset = .zero
        view.textContainer.lineFragmentPadding = 0
        // As tall as the code.
        view.isScrollEnabled = false
        view.autocapitalizationType = .allCharacters
        view.autocorrectionType = .no
        view.spellCheckingType = .no
        view.smartDashesType = .no
        view.smartInsertDeleteType = .no
        view.accessibilityLabel = String(localized: "Code")
        // Set here, not on the SwiftUI view: there the placeholder gets it too.
        view.accessibilityIdentifier = "groupSync.codeField"
        return view
    }

    func updateUIView(_ view: UITextView, context: Context) {
        context.coordinator.code = $code
        if view.text != code { view.text = code }
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: UITextView, context: Context) -> CGSize? {
        guard let width = proposal.width, width.isFinite else { return nil }
        return CGSize(width: width, height: uiView.sizeThatFits(CGSize(width: width, height: .greatestFiniteMagnitude)).height)
    }

    func makeCoordinator() -> Coordinator { Coordinator(code: $code) }

    @MainActor
    final class Coordinator: NSObject, UITextViewDelegate {
        var code: Binding<String>

        init(code: Binding<String>) { self.code = code }

        func textView(_ view: UITextView, shouldChangeTextIn range: NSRange, replacementText text: String) -> Bool {
            let old = (view.text ?? "") as NSString
            // The cursor stays after the same character.
            let before = SyncSecret.grouped(old.substring(to: range.location) + text)
            let grouped = SyncSecret.grouped(old.replacingCharacters(in: range, with: text))
            view.text = grouped
            view.selectedRange = NSRange(location: before.utf16.count, length: 0)
            code.wrappedValue = grouped
            return false
        }
    }
}
