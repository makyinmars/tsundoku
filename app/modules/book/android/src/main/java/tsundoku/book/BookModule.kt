package tsundoku.book

import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import expo.modules.kotlin.records.Field
import expo.modules.kotlin.records.Record

/** What Blood wants to see. */
class BookValue : Record {
  /** The number of the open book, or 0 for the shelf. */
  @Field val book: Int = 0
  /** The leaf to open it at. */
  @Field val place: Int = 0
  @Field val leaves: Int = 24
  /** How many times as high as wide its pages are. */
  @Field val tall: Double = 1.5
  /** Bars with buttons lie over the open book. */
  @Field val menus: Boolean = false
  @Field val paper: Int = 0
  @Field val pace: Int = 0
}

class BookModule : Module() {
  override fun definition() = ModuleDefinition {
    Name("Book")

    View(BookView::class) {
      Events("onMessage")
      Prop("value") { view: BookView, value: BookValue -> view.show(value) }
      OnViewDestroys { view: BookView -> view.quit() }
    }
  }
}
