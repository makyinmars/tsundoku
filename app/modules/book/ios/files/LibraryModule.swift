import ExpoModulesCore
import UniformTypeIdentifiers
import os

private let log = Logger(subsystem: "tsundoku", category: "library")

/// What Blood can ask about books. Every function answers with JSON text, which blood-native hands over as it is.
public final class LibraryModule: Module {
  /// The right to read a file comes with the URL from the picker, and Blood keeps only its text.
  @MainActor private var picked: [String: URL] = [:]
  @MainActor private var picking: Picking?
  @MainActor private weak var line: UIView?

  public func definition() -> ModuleDefinition {
    Name("Library")

    // Plain functions run one after the other. So saves can't overtake each other, and a book goes only after the save that leaves it out.
    // Blood doesn't wait for their answer.
    AsyncFunction("load") { () -> String in
      let library = Library.shared, text = try library.load()
      return json(["root": library.root, "library": text, "found": json(library.found(text))])
    }
    AsyncFunction("save") { (text: String) in
      do { try Library.shared.save(text) } catch {
        log.error("The library was not saved: \(error, privacy: .public)")
        DispatchQueue.main.async { self.say("This could not be saved. Is there no space left?") }
      }
    }

    AsyncFunction("pick") { (promise: Promise) in MainActor.assumeIsolated { self.pick(promise) } }.runOnQueue(.main)
    AsyncFunction("add") { (address: String, coverWidth: Int, promise: Promise) in
      MainActor.assumeIsolated { self.add(address, coverWidth, promise) }
    }.runOnQueue(.main)
    AsyncFunction("remove") { (id: String) -> String in
      try Library.shared.remove(id)
      return "{}"
    }
  }

  @MainActor private func pick(_ promise: Promise) {
    picking = Picking(over: appContext?.utilities?.currentViewController()) { files in
      for file in files { self.picked[file.absoluteString] = file }
      promise.resolve(json(files.map(\.absoluteString)))
    }
  }

  @MainActor private func add(_ address: String, _ coverWidth: Int, _ promise: Promise) {
    // It stays in there, because Blood asks again when the window gets another width.
    guard let file = picked[address] else { return promise.resolve(json(["error": "This file can't be opened."])) }
    // A hundred books take minutes, and an iPad that falls asleep would stop halfway. Each call has its own token in case a resize overlaps two.
    let token = UUID()
    Awake.reasons.insert(token)
    // If the app goes to the background, this gives the book at hand time to finish.
    var time = UIBackgroundTaskIdentifier.invalid
    let finish: @MainActor () -> Void = {
      guard time != .invalid else { return }
      let id = time
      time = .invalid
      UIApplication.shared.endBackgroundTask(id)
    }
    time = UIApplication.shared.beginBackgroundTask { MainActor.assumeIsolated(finish) }
    DispatchQueue.global(qos: .userInitiated).async {
      do {
        promise.resolve(json(try Library.shared.add(file, coverWidth: coverWidth)))
      } catch let e as NotABook {
        promise.resolve(json(["error": e.message]))
      } catch {
        promise.reject(error)
      }
      // Not between two books, and Blood still has to save this one.
      DispatchQueue.main.asyncAfter(deadline: .now() + 1) {
        Awake.reasons.remove(token)
        finish()
      }
    }
  }

  /// A line of text that takes no touches and goes by itself, as a toast does on Android. Never two at once.
  @MainActor private func say(_ text: String) {
    guard line == nil, let window = Utilities.keyWindow() else { return }
    var look = UIButton.Configuration.filled()  // a label has no margins of its own
    look.title = text
    look.cornerStyle = .capsule
    look.baseBackgroundColor = .darkGray
    let line = UIButton(configuration: look)
    line.isUserInteractionEnabled = false
    line.translatesAutoresizingMaskIntoConstraints = false
    window.addSubview(line)
    NSLayoutConstraint.activate([
      line.centerXAnchor.constraint(equalTo: window.centerXAnchor),
      line.bottomAnchor.constraint(equalTo: window.safeAreaLayoutGuide.bottomAnchor, constant: -40),
      line.widthAnchor.constraint(lessThanOrEqualTo: window.widthAnchor, constant: -40),
    ])
    self.line = line
    UIView.animate(withDuration: 0.5, delay: 4) { line.alpha = 0 } completion: { _ in line.removeFromSuperview() }
  }
}

/// The system's own file picker. It answers exactly once, with nothing if it is closed or can't be shown.
private final class Picking: NSObject, UIDocumentPickerDelegate, UIAdaptivePresentationControllerDelegate {
  private var done: (([URL]) -> Void)?

  init(over: UIViewController?, done: @escaping ([URL]) -> Void) {
    self.done = done
    super.init()
    // Every type, because .cbz is a stranger to iPadOS and would be greyed out. The files themselves, not copies: iPadOS would copy a whole
    // series before the first book shows, and then the library would copy it again.
    let picker = UIDocumentPickerViewController(forOpeningContentTypes: [.item])
    picker.allowsMultipleSelection = true
    picker.delegate = self
    picker.presentationController?.delegate = self
    // Asked before: another process draws the picker, so it isn't there yet when `present` returns.
    if let over, over.presentedViewController == nil { over.present(picker, animated: true) } else { finish([]) }
  }

  func documentPicker(_ picker: UIDocumentPickerViewController, didPickDocumentsAt files: [URL]) { finish(files) }

  func documentPickerWasCancelled(_ picker: UIDocumentPickerViewController) { finish([]) }

  /// Swiped away, which the picker itself doesn't tell.
  func presentationControllerDidDismiss(_ controller: UIPresentationController) { finish([]) }

  private func finish(_ files: [URL]) {
    done?(files)
    done = nil
  }
}
