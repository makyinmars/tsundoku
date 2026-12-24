package tsundoku.book

import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import expo.modules.kotlin.records.Field
import expo.modules.kotlin.records.Record

class BookValue : Record {
  @Field
  val turn: Float = 0f
}

class BookModule : Module() {
  override fun definition() = ModuleDefinition {
    Name("Book")

    View(BookView::class) {
      Events("onMessage")
      Prop("value") { view: BookView, value: BookValue -> view.show(value) }
    }
  }
}
