import ExpoModulesCore

// PROTOTYPE: does a view of our own appear, does a value come in, does a message get out?
public final class BookModule: Module {
  public func definition() -> ModuleDefinition {
    Name("Book")

    View(BookView.self) {
      Events("onMessage")
      Prop("value") { (view: BookView, value: [String: Any]) in view.show(value) }
    }
  }
}
