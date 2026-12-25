import UIKit

/// Keeps the screen on for as long as anybody has a reason, each their own. UIKit has one switch for the whole app, so nobody else may touch it.
@MainActor enum Awake {
  static var reasons: Set<AnyHashable> = [] {
    didSet { UIApplication.shared.isIdleTimerDisabled = !reasons.isEmpty }
  }
}
