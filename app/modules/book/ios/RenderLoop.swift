import QuartzCore

/// Draws one frame per refresh, and only while something moves. It runs on the main thread, and its frames go to the screen together with
/// what UIKit changes there. CAMetalDisplayLink can't do that: it shows its frames a refresh later than UIKit's changes, and the simulator
/// gives it only three refreshes out of four.
final class RenderLoop: NSObject {
  private let layer: CAMetalLayer
  private let reader: Reader
  /// What this changes goes to the screen together with the frame just drawn. The one before is there already.
  private let drawn: () -> Void
  private var queue: MTLCommandQueue?
  private var link: CADisplayLink?
  /// From then on a frame is sure to be seen. iPadOS drops the first ones of an app that comes back, without a word.
  private var sure = 0.0

  /// There is something to draw on.
  var runs: Bool { link != nil }

  init(_ layer: CAMetalLayer, _ reader: Reader, drawn: @escaping () -> Void) {
    self.layer = layer
    self.reader = reader
    self.drawn = drawn
    layer.isOpaque = false
    layer.colorspace = CGColorSpace(name: CGColorSpace.sRGB)
    layer.presentsWithTransaction = true
  }

  /// The GPU is ready.
  func created(_ device: MTLDevice) {
    layer.device = device
    queue = device.makeCommandQueue()
  }

  func start() {
    if link != nil || queue == nil { return }
    let link = CADisplayLink(target: self, selector: #selector(draw))
    link.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 120, preferred: 120)
    link.add(to: .main, forMode: .common)
    self.link = link
    sure = CACurrentMediaTime() + 1
  }

  /// Something has changed, so the next refresh has something to draw.
  func wake() { link?.isPaused = false }

  func stop() {
    link?.invalidate()
    link = nil
  }

  @objc func draw() {
    guard let link else { return wake() }
    draw(at: link.timestamp)
  }

  /// Draws outside a display-link tick (such as on a resize), where `link.timestamp` is stale or zero.
  func drawNow() { draw(at: CACurrentMediaTime()) }

  private func draw(at now: Double) {
    guard let link, let drawable = layer.nextDrawable(), let commands = queue?.makeCommandBuffer() else { return wake() }
    link.isPaused = !reader.draw(now, into: drawable.texture, with: commands) && now > sure
    // The GPU may refuse a frame, for one when it had to be reset. A book that lies still would get no other.
    commands.addCompletedHandler { [weak self] done in
      if done.status == .error { DispatchQueue.main.async { self?.wake() } }
    }
    commands.commit()
    commands.waitUntilScheduled()
    drawable.present()
    drawn()
    reader.shown()
  }
}
