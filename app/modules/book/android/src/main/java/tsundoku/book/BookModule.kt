package tsundoku.book

import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

class BookModule : Module() {
  override fun definition() = ModuleDefinition {
    Name("Book")

    View(BookView::class) {
      Events("onMessage")
      Prop("value") { view: BookView, value: Map<String, Any?> -> view.show(Wish.of(value)) }
      OnViewDestroys { view: BookView -> view.quit() }
    }
  }
}
