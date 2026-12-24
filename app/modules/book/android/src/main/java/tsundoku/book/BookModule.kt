package tsundoku.book

import android.view.ViewConfiguration
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

class BookModule : Module() {
  override fun definition() = ModuleDefinition {
    Name("Book")

    OnActivityEntersForeground {
      appContext.currentActivity?.run { if (window.callback !is Hands) window.callback = Hands(window.callback, ViewConfiguration.get(this).scaledTouchSlop) }
    }

    View(BookView::class) {
      Events("onMessage")
      Prop("value") { view: BookView, value: Map<String, Any?> -> view.show(Wish.of(value)) }
      OnViewDestroys { view: BookView -> view.quit() }
    }
  }
}
