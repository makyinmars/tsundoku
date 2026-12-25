import Foundation

/// Loads the pages the view wants, most wanted first.
///
/// `want` replaces the whole list each time the view moves. A worker always takes its next page from the newest list,
/// so pages that nobody wants any more are never started. One that is already being decoded can't be stopped, and its
/// result is dropped. A page that leaves the list is loaded again when it comes back.
///
/// Both functions run on the workers. `ready` gets one page at a time, and only ones that are still on the list. It has to
/// return at once.
final class PageLoader<T> {
  private let load: (Int) -> T
  private let ready: (Int, T) -> Void
  private let workers: [DispatchQueue]
  private let lock = NSLock()
  private var wanted: [Int] = []
  private var busy: Set<Int> = []
  private var done: Set<Int> = []

  init(workers: Int, load: @escaping (Int) -> T, ready: @escaping (Int, T) -> Void) {
    self.workers = (0..<workers).map { _ in DispatchQueue(label: "pages", qos: .userInitiated) }
    self.load = load
    self.ready = ready
  }

  /// Cheap when nothing changed, so it may be called on every frame.
  func want(_ pages: [Int]) {
    lock.withLock {
      if pages == wanted { return }
      wanted = pages
      done.formIntersection(pages)
      for worker in workers { worker.async { self.work() } }
    }
  }

  func close() { want([]) }

  /// Loads until nothing on the list is left.
  private func work() {
    while let next = lock.withLock({ wanted.first { !busy.contains($0) && !done.contains($0) }.map { busy.insert($0).memberAfterInsert } }) {
      let page = autoreleasepool { load(next) }  // or what it was decoded from stays until the list is done
      lock.withLock {
        busy.remove(next)
        guard wanted.contains(next) else { return }
        done.insert(next)
        ready(next, page)
      }
    }
  }
}
