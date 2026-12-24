package tsundoku.book

import android.content.pm.ActivityInfo
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import expo.modules.kotlin.records.Field
import expo.modules.kotlin.records.Record

/** What Blood wants to see. */
class BookValue : Record {
  /** The id of the open book, or nothing for the shelf. */
  @Field val book: String = ""
  /** The page to open it at. */
  @Field val page: Int = 0
  /** Goes up by one each time Blood moves the page. A [page] that changes alone is only the echo of our own news. */
  @Field val go: Int = 0
  /** It reads from right to left. */
  @Field val rtl: Boolean = true
  /** Its pages sit one side further on than usual. */
  @Field val shift: Boolean = false
  /** Bars with buttons lie over the open book. */
  @Field val menus: Boolean = false
  /** Reduce motion is on. */
  @Field val calm: Boolean = false
}

class BookModule : Module() {
  override fun definition() = ModuleDefinition {
    Name("Book")

    // Either way up, as long as the screen may turn. The manifest's "landscape" is only one of the two.
    OnActivityEntersForeground { appContext.currentActivity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE }

    View(BookView::class) {
      Events("onMessage")
      Prop("value") { view: BookView, value: BookValue -> view.show(value) }
      OnViewDestroys { view: BookView -> view.quit() }
    }
  }
}
