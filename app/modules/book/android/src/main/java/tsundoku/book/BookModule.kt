package tsundoku.book

import android.content.pm.ActivityInfo
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

class BookModule : Module() {
  override fun definition() = ModuleDefinition {
    Name("Book")

    // Either way up, as long as the screen may turn. The manifest's "landscape" is only one of the two.
    OnActivityEntersForeground { appContext.currentActivity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE }

    View(BookView::class) {
      Events("onMessage")
      Prop("value") { view: BookView, value: Map<String, Any?> -> view.show(Wish.of(value)) }
      OnViewDestroys { view: BookView -> view.quit() }
    }
  }
}
