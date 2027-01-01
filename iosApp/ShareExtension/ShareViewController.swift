import UIKit

/// Share → Gym: hands a link from Safari, Instagram or any app to Gym, which asks whether it's a
/// recipe or a warm-up (as on Android). The link waits in storage both share (the App Group) and is
/// picked up by IosAppPlatform in composeApp's iosMain. Keep the names below the same there.
final class ShareViewController: UIViewController {
    private static let appGroup = "group.com.t0ph0id.gym"
    private static let pendingKey = "sharedTexts"
    private static let appURL = URL(string: "com.t0ph0id.gym://shared")!

    private var started = false
    private var finished = false

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        guard !started else { return }
        started = true
        Task { await receive() }
    }

    @MainActor
    private func receive() async {
        guard let text = await sharedLink() else {
            finish(saying: say("There's no link to save here.", "Aquí no hay ningún enlace para guardar."))
            return
        }
        guard save(text) else {
            finish(saying: say("Gym couldn't save the link. Copy it and add it in Gym under Saved.",
                               "Gym no ha podido guardar el enlace. Cópialo y añádelo en Gym, en Saved."))
            return
        }
        openGym()
    }

    /// The first web link in what was shared, or else the first text with a link in it.
    private func sharedLink() async -> String? {
        let items = (extensionContext?.inputItems ?? []).compactMap { $0 as? NSExtensionItem }
        let providers = items.flatMap { $0.attachments ?? [] }
        for provider in providers where provider.canLoadObject(ofClass: URL.self) {
            // Files are URLs too, so only web links count.
            if let url = await load(URL.self, from: provider), ["http", "https"].contains(url.scheme?.lowercased() ?? "") {
                return url.absoluteString
            }
        }
        for provider in providers where provider.canLoadObject(ofClass: String.self) {
            if let text = await load(String.self, from: provider), hasLink(text) { return text }
        }
        return items.compactMap { $0.attributedContentText?.string }.first(where: hasLink)
    }

    private func load<T: _ObjectiveCBridgeable>(_ type: T.Type, from provider: NSItemProvider) async -> T?
        where T._ObjectiveCType: NSItemProviderReading {
        await withCheckedContinuation { done in
            _ = provider.loadObject(ofClass: type) { value, _ in done.resume(returning: value) }
        }
    }

    private func hasLink(_ text: String) -> Bool {
        text.range(of: "https?://[^\\s]", options: .regularExpression) != nil
    }

    /// Adds the link to those waiting for Gym, so several can be shared before it's opened.
    private func save(_ text: String) -> Bool {
        // Without the App Group entitlement the defaults would be this extension's own, unseen by Gym.
        guard FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: Self.appGroup) != nil,
              let defaults = UserDefaults(suiteName: Self.appGroup) else { return false }
        var pending = defaults.stringArray(forKey: Self.pendingKey) ?? []
        if !pending.contains(text) { pending.append(text) }
        defaults.set(pending, forKey: Self.pendingKey)
        defaults.synchronize() // written before Gym opens and reads it
        return true
    }

    /// iOS has no official way for a share extension to open its app, so this may stop working in a
    /// future version. The link is already saved by now: if Gym doesn't open, say where it went.
    private func openGym() {
        let saved = say("Link saved. Open Gym to finish adding it.", "Enlace guardado. Abre Gym para terminar de añadirlo.")
        var responder: UIResponder? = self
        while let current = responder, !(current is UIApplication) { responder = current.next }
        guard let application = responder as? UIApplication else {
            finish(saying: saved)
            return
        }
        application.open(Self.appURL, options: [:]) { [weak self] opened in
            self?.finish(saying: opened ? nil : saved)
        }
        // In case iOS never answers.
        DispatchQueue.main.asyncAfter(deadline: .now() + 3) { [weak self] in self?.finish(saying: saved) }
    }

    /// Closes the share sheet, after showing `message` if there is one.
    private func finish(saying message: String?) {
        guard !finished else { return }
        finished = true
        guard let message else {
            extensionContext?.completeRequest(returningItems: nil)
            return
        }
        let alert = UIAlertController(title: "Gym", message: message, preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: "OK", style: .default) { [weak self] _ in
            self?.extensionContext?.completeRequest(returningItems: nil)
        })
        present(alert, animated: true)
    }

    private func say(_ english: String, _ spanish: String) -> String {
        Locale.preferredLanguages.first?.hasPrefix("es") == true ? spanish : english
    }
}
