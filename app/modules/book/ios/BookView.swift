import ExpoModulesCore
internal import React
import UIKit.UIGestureRecognizerSubclass
import os

private let log = Logger(subsystem: "tsundoku", category: "view")

/// Lies over the shelf. Every touch goes through to that, except while a book is open. Everything here runs on the main thread.
final class BookView: ExpoView {
  let onMessage = EventDispatcher()
  private lazy var reader: Reader = Reader(
    Book(dp: scale, slop: 8 * scale), rate: { [weak self] in Double(self?.window?.screen.maximumFramesPerSecond ?? 60) },
    wake: { [weak self] in self?.loop.wake() }, tell: { [weak self] in self?.heard($0) })
  // The picture on the screen has the book in it, still over its slot. So the cover may go. Should this new one be late, nobody sees a gap.
  private lazy var loop: RenderLoop = RenderLoop(layer as! CAMetalLayer, reader) { [weak self] in
    if let self { find()?.isHidden = reader.seen }
  }
  private let desk = Desk()
  private let glass = Glass()

  /// The shelf's own picture of the book that is out. It hides as soon as the book itself is on the screen.
  private var cover: UIView? {
    didSet {
      if oldValue === cover { return }
      oldValue?.isHidden = false
      list?.scrollsToTop = true
      list = cover.flatMap { sequence(first: $0, next: \.superview).first { $0 is UIScrollView } as? UIScrollView }
      list?.scrollsToTop = false
    }
  }
  /// The list it is in. A tap near the upper edge of the screen is the book's now, but UIKit would roll this to its beginning as well.
  private weak var list: UIScrollView?
  /// Where it was last.
  private var place = Slot(x: 0, y: 0, wide: 1, tall: 1.5)

  /// When a book last set off for home.
  private var folded = -Double.infinity

  /// Pixels per point.
  private var scale: Double { Double((window?.screen ?? .main).nativeScale) }

  override static var layerClass: AnyClass { CAMetalLayer.self }

  required init(appContext: AppContext? = nil) {
    super.init(appContext: appContext)
    glass.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    glass.addGestureRecognizer(Touches(self))
    for name in [UIApplication.didEnterBackgroundNotification, UIApplication.didBecomeActiveNotification, UIAccessibility.reduceMotionStatusDidChangeNotification] {
      NotificationCenter.default.addObserver(self, selector: #selector(look), name: name, object: nil)
    }
    registerForTraitChanges([UITraitDisplayScale.self]) { (view: BookView, _) in view.setNeedsLayout() }  // another screen
    // Its programs take a tenth of a second to compile. The shelf appears meanwhile.
    DispatchQueue.global(qos: .userInitiated).async { [weak self] in
      guard let device = MTLCreateSystemDefaultDevice() else { return log.error("There is no GPU") }
      do {
        let painter = try Painter(device: device)
        DispatchQueue.main.async { self?.created(device, painter) }
      } catch {
        log.error("Nothing can be drawn: \(error, privacy: .public)")
      }
    }
  }

  private func created(_ device: MTLDevice, _ painter: Painter) {
    reader.created(device, painter)
    loop.created(device)
    look()
  }

  /// Page flip motion preference from Blood: "system", "bend", or "instant". Kept during close so a fold honors it.
  private var flip = "system"

  // ---------- what the desk hears ----------

  /// Anything odd leaves the old wish as it is.
  func show(_ value: [String: Any]) {
    do {
      let wish = try Wish.of(value)
      if let wish {
        flip = wish.flip
        reader.edgeTaps = wish.taps
        reader.swapTaps = wish.swap
        look()
      }
      go(desk.show(wish))
    } catch { log.error("Not a wish: \(error, privacy: .public)") }
  }

  /// Whether anybody is to see a motion now. In the background iPadOS lets nobody draw.
  @objc private func look() {
    if window != nil && UIApplication.shared.applicationState != .background { loop.start() } else { loop.stop() }
    let systemCalm = UIAccessibility.isReduceMotionEnabled
    let calm = flip == "bend" ? false : flip == "instant" ? true : systemCalm
    reader.calm = calm
    go(desk.still(calm || !loop.runs))
  }

  private func heard(_ news: News) {
    switch news {
    case .opened: break
    case .place(let leaf): go(desk.went(leaf))
    case .middle: go(desk.middle())
    case .home: go(desk.home())  // the frame at hand still shows the book over its slot, so the two covers never leave a gap
    }
  }

  // ---------- what the desk wants ----------

  private func go(_ acts: [Act]) {
    for act in acts {
      switch act {
      case .read(let book): read(book)
      case .lift:
        guard case .open(let open) = desk.out else { break }
        place = middle
        reader.lift(open, { [weak self, place] in self?.slot() ?? place }, find().flatMap(copy))
      case .lie:
        guard case .open(let open) = desk.out else { break }
        reader.lie(open)
      case .fold:
        folded = CACurrentMediaTime()
        place = middle
        reader.fold { [weak self, place] in self?.slot() ?? place }
      case .away:
        cover = nil
        reader.away()
      case .say(let word): onMessage(["data": word.text])
      }
    }
    if !acts.isEmpty { loop.wake() }
    bare = desk.hidesBars && window != nil
    awake()
  }

  /// Reads the book's list of pages off the main thread. The cover stays where it is until then.
  private func read(_ book: String) {
    BookView.disk.async { [weak self] in
      let pages = Library.shared.open(book)
      DispatchQueue.main.async {
        guard let self else { return }
        let acts = self.desk.read(book, wide: pages.wide)
        if acts.isEmpty { return }
        self.reader.take(pages)
        self.go(acts)
      }
    }
  }

  /// The cover may be another view than a moment ago: the shelf may have made it anew, and React Native uses its views again for others.
  private func find() -> UIView? {
    guard let window, let book = desk.out?.book else { return nil }
    func shows(_ view: UIView) -> Bool {
      view.responds(to: NATIVE_ID) && view.perform(NATIVE_ID)?.takeUnretainedValue() as? String == "cover-\(book)" && view.bounds.width > 0
    }
    func search(_ view: UIView) -> UIView? {
      if shows(view) { return view }
      for inner in view.subviews { if let found = search(inner) { return found } }
      return nil
    }
    if let cover, cover.window != nil, shows(cover) { return cover }
    cover = search(window)
    return cover
  }

  /// Where the cover is seen now, or was before it scrolled out of reach. A view itself knows only where it will be once it stands still.
  private func slot() -> Slot {
    if let cover = find() {
      let (seen, here) = (cover.layer.presentation() ?? cover.layer, layer.presentation() ?? layer)
      let at = seen.convert(seen.bounds, to: here)
      place = Slot(x: at.minX * scale, y: at.minY * scale, wide: at.width * scale, tall: at.height * scale)
    }
    return place
  }

  /// This has to do if the shelf doesn't have the cover.
  private var middle: Slot {
    let (wide, high) = (bounds.width * scale, bounds.height * scale)
    return Slot(x: wide * 0.45, y: high * 0.4, wide: wide * 0.1, tall: wide * 0.15)
  }

  /// The cover exactly as the shelf shows it, so that nobody can see one take the other's place.
  private func copy(_ view: UIView) -> CGImage? {
    let format = UIGraphicsImageRendererFormat()
    format.scale = scale
    format.preferredRange = .standard
    return UIGraphicsImageRenderer(bounds: view.bounds, format: format).image { _ in view.drawHierarchy(in: view.bounds, afterScreenUpdates: false) }.cgImage
  }

  // ---------- the window ----------

  /// iPadOS's bars are away, and the whole screen belongs to the book.
  private var bare = false {
    didSet {
      if bare == oldValue { return }
      RCTStatusBarAppearance.setHidden(bare, with: .fade)
      window?.rootViewController?.setNeedsUpdateOfScreenEdgesDeferringSystemGestures()
    }
  }

  /// The screen stays on while a book is out.
  private func awake() {
    NSObject.cancelPreviousPerformRequests(withTarget: self, selector: #selector(sleep), object: nil)
    if desk.out == nil || window == nil { return sleep() }
    Awake.reasons.insert(READING)
    perform(#selector(sleep), with: nil, afterDelay: LONG)
  }

  /// Nobody has touched the book for a long time, so the screen may go dark as it does anywhere else.
  @objc private func sleep() { Awake.reasons.remove(READING) }

  /// The bars come back while there is still a window to say so to.
  override func willMove(toWindow new: UIWindow?) {
    super.willMove(toWindow: new)
    if new == nil { bare = false }
  }

  override func didMoveToWindow() {
    super.didMoveToWindow()
    glass.removeFromSuperview()
    if let window {
      glass.frame = window.bounds
      window.addSubview(glass)
    }
    look()
  }

  override func layoutSubviews() {
    super.layoutSubviews()
    reader.scale(scale)
    let surface = layer as! CAMetalLayer
    let size = CGSize(width: (bounds.width * scale).rounded(), height: (bounds.height * scale).rounded())
    if size == surface.drawableSize || size.width == 0 || size.height == 0 { return }
    surface.drawableSize = size
    reader.resized(Int(size.width), Int(size.height))
    loop.drawNow()  // at once, or the old picture would be seen stretched to the new size
  }

  // ---------- touches ----------

  /// The covers get a touch only if this view lets it through. Not at once: Close lies over the covers, and the second tap of a double one
  /// must not open the book under it.
  override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
    if desk.takesTouches || CACurrentMediaTime() - folded < DOUBLE_TAP { return self }
    if let event { reader.tapped = event.timestamp }
    return nil
  }

  fileprivate func grab(_ touch: UITouch) {
    if !desk.takesTouches { return }
    awake()
    let (x, y) = at(touch)
    change { $0.down(x, y, touch.timestamp) }
  }

  fileprivate func move(_ touch: UITouch) {
    let (x, y) = at(touch)
    change { $0.move(x, y, touch.timestamp) }
  }

  fileprivate func release(_ touch: UITouch, lost: Bool) { change { lost ? $0.cancel(touch.timestamp) : $0.up(touch.timestamp) } }

  private func at(_ touch: UITouch) -> (Double, Double) {
    let at = touch.preciseLocation(in: self)
    return (at.x * scale, at.y * scale)
  }

  private func change(_ change: (Book) -> Void) {
    reader.touch(change)
    loop.wake()
  }

  private static let disk = DispatchQueue(label: "book list", qos: .userInitiated)
}

/// Longer than anybody looks at two pages, in seconds.
private let LONG = 600.0
private let DOUBLE_TAP = 0.3
private let READING = "a book is out"
/// React Native keeps a view's nativeID in a property that Swift can't see.
private let NATIVE_ID = NSSelectorFromString("nativeId")

/// Takes the touches on the book and lets all others through. It lies in the window, above React Native's own view, because that hears of every
/// touch on what is in it and would send them all to Blood.
private final class Glass: UIView {
  override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
    window?.rootViewController?.view.hitTest(point, with: event) is BookView ? self : nil
  }
}

/// Hands every touch on the glass to the book. UIKit keeps those near the edges of the screen from views for a while, but not from this.
private final class Touches: UIGestureRecognizer {
  private weak var book: BookView?
  /// The newest finger has the page.
  private var finger: UITouch?

  init(_ book: BookView) {
    self.book = book
    super.init(target: nil, action: nil)
    requiresExclusiveTouchType = false  // or a Pencil would count for nothing while a finger rests on the page
  }

  /// Or UIKit would drop the finger without a word, in the middle of a page, as soon as any other recognizer in the window has seen its gesture.
  override func canBePrevented(by other: UIGestureRecognizer) -> Bool { false }

  override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
    for touch in touches {
      finger = touch
      book?.grab(touch)
    }
  }

  override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent) {
    guard let finger, touches.contains(finger) else { return }
    for touch in event.coalescedTouches(for: finger) ?? [finger] { book?.move(touch) }
  }

  override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) { release(touches, lost: false) }

  override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) { release(touches, lost: true) }

  private func release(_ touches: Set<UITouch>, lost: Bool) {
    if let finger, touches.contains(finger) {
      self.finger = nil
      book?.release(finger, lost: lost)
    }
    if touches.count == numberOfTouches { state = .failed }  // UIKit wants every recognizer to come to an end
  }
}

/// While the status bar is away for a book, the first swipe from any edge belongs to the page, and the home indicator is so faint that it can
/// hardly be seen. prefersHomeIndicatorAutoHidden would undo both.
extension ExpoRootViewController {
  open override var preferredScreenEdgesDeferringSystemGestures: UIRectEdge { prefersStatusBarHidden ? .all : [] }
}
