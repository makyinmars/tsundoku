import ExpoModulesCore

public final class BookModule: Module {
  public func definition() -> ModuleDefinition {
    Name("Book")

    View(BookView.self) {
      Events("onMessage")
      Prop("value") { (view: BookView, value: [String: Any]) in view.show(value) }
    }
  }
}
