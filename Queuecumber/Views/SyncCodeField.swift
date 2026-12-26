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
    @State private var taps = 0

    var body: some View {
        // The text view's own tap doesn't start editing on every device when
        // it's in a form's row, so SwiftUI looks for the tap too.
        CodeEditor(code: $code, taps: taps)
            .contentShape(.rect)
            .simultaneousGesture(TapGesture().onEnded { taps += 1 })
    }
}

private struct CodeEditor: UIViewRepresentable {
    @Binding var code: String
    /// Editing starts each time this changes.
    var taps: Int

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
        view.placeholder = String(localized: "Code")
        view.accessibilityLabel = view.placeholder
        view.accessibilityIdentifier = "groupSync.codeField"
        return view
    }

    func updateUIView(_ view: CodeTextView, context: Context) {
        context.coordinator.code = $code
        if view.text != code { view.text = code }
        if context.coordinator.taps != taps {
            context.coordinator.taps = taps
            // Not during the update: getting the keyboard updates views itself.
            Task { if !view.isFirstResponder { view.becomeFirstResponder() } }
        }
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: CodeTextView, context: Context) -> CGSize? {
        guard let width = proposal.width, width.isFinite else { return nil }
        return CGSize(width: width, height: uiView.sizeThatFits(CGSize(width: width, height: .greatestFiniteMagnitude)).height)
    }

    func makeCoordinator() -> Coordinator { Coordinator(code: $code) }

    @MainActor
    final class Coordinator: NSObject, UITextViewDelegate {
        var code: Binding<String>
        var taps = 0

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

/// A text view with a placeholder.
private final class CodeTextView: UITextView {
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
