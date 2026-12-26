// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import SwiftUI
import Sync
import UIKit

/// Where a sync code is typed. The dashes come by themselves. A `TextField`
/// can only put them in after the fact, and then a key pressed meanwhile
/// lands in the wrong place; here each key is handled before it shows.
struct SyncCodeField: UIViewRepresentable {
    @Binding var code: String

    func makeUIView(context: Context) -> CodeTextView {
        let view = CodeTextView()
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
        // In a form's row the text view's own tap doesn't start editing.
        let tap = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.startEditing))
        tap.cancelsTouchesInView = false
        tap.delegate = context.coordinator
        view.addGestureRecognizer(tap)
        view.placeholder = String(localized: "Code")
        view.accessibilityLabel = view.placeholder
        view.accessibilityIdentifier = "groupSync.codeField"
        return view
    }

    func updateUIView(_ view: CodeTextView, context: Context) {
        context.coordinator.code = $code
        if view.text != code { view.text = code }
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: CodeTextView, context: Context) -> CGSize? {
        guard let width = proposal.width, width.isFinite else { return nil }
        return CGSize(width: width, height: uiView.sizeThatFits(CGSize(width: width, height: .greatestFiniteMagnitude)).height)
    }

    func makeCoordinator() -> Coordinator { Coordinator(code: $code) }

    @MainActor
    final class Coordinator: NSObject, UITextViewDelegate, UIGestureRecognizerDelegate {
        var code: Binding<String>

        init(code: Binding<String>) { self.code = code }

        @objc func startEditing(_ tap: UITapGestureRecognizer) {
            guard let view = tap.view, !view.isFirstResponder else { return }
            view.becomeFirstResponder()
        }

        func gestureRecognizer(_ recognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }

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

/// A text view with a placeholder.
final class CodeTextView: UITextView {
    private let hint = UILabel()

    var placeholder: String? {
        get { hint.text }
        set { hint.text = newValue }
    }

    override var font: UIFont? {
        didSet { hint.font = font }
    }

    override var text: String! {
        didSet { hint.isHidden = !text.isEmpty }
    }

    init() {
        super.init(frame: .zero, textContainer: nil)
        hint.textColor = .placeholderText
        hint.adjustsFontForContentSizeCategory = true
        hint.isAccessibilityElement = false
        hint.translatesAutoresizingMaskIntoConstraints = false
        addSubview(hint)
        NSLayoutConstraint.activate([
            hint.topAnchor.constraint(equalTo: topAnchor),
            hint.leadingAnchor.constraint(equalTo: leadingAnchor),
        ])
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }
}
