package tsundoku.book.files

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import expo.modules.kotlin.activityresult.AppContextActivityResultContract
import expo.modules.kotlin.activityresult.AppContextActivityResultLauncher
import expo.modules.kotlin.functions.Coroutine
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** What Blood can ask about books. Every function answers with JSON text, which blood-native hands over as it is. */
class LibraryModule : Module() {
  private val library get() = Library.of(appContext.reactContext!!)
  private lateinit var picker: AppContextActivityResultLauncher<String, List<Uri>>
  private val ui = Handler(Looper.getMainLooper())
  private val asleep = Runnable { awake(false) }

  override fun definition() = ModuleDefinition {
    Name("Library")

    RegisterActivityContracts { picker = registerForActivityResult(Picker()) }

    // Plain functions run one after the other, so saves can't overtake each other. Blood doesn't wait for their answer.
    AsyncFunction("load") { JSONObject().put("root", library.root).put("library", library.load()).toString() }
    AsyncFunction("save") { text: String ->
      try { library.save(text) } catch (e: IOException) {
        Log.e("tsundoku", "The library was not saved", e)
        ui.post { Toast.makeText(appContext.reactContext, "This could not be saved. Is there no space left?", Toast.LENGTH_LONG).show() }
      }
    }

    // Every type, because .cbz has a different one on each Android version and a wrong guess greys the file out.
    AsyncFunction("pick") Coroutine { ->
      val files = try { picker.launch("*/*") } catch (_: ActivityNotFoundException) { emptyList() }
      JSONArray(files.map { it.toString() }).toString()
    }
    AsyncFunction("add") Coroutine { address: String, coverWidth: Int ->
      ui.removeCallbacks(asleep)
      ui.post { awake(true) }
      try {
        withContext(Dispatchers.IO) {
          try { library.add(Uri.parse(address), coverWidth) } catch (e: NotABook) { JSONObject().put("error", e.message) }.toString()
        }
      } finally {
        ui.postDelayed(asleep, 1000) // not between two books: every change costs a frame, and somebody may be reading
      }
    }
    AsyncFunction("list") Coroutine { -> withContext(Dispatchers.IO) { library.list().toString() } }
    AsyncFunction("remove") Coroutine { id: String -> withContext(Dispatchers.IO) { library.remove(id); "{}" } }
  }

  /** A hundred books take minutes, and a tablet that falls asleep would stop halfway. */
  private fun awake(on: Boolean) {
    appContext.currentActivity?.window?.decorView?.keepScreenOn = on
  }
}

/** The system's own file picker. Its input is a MIME type. */
private class Picker : AppContextActivityResultContract<String, List<Uri>> {
  override fun createIntent(context: Context, input: String): Intent =
    Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(input).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)

  // Runs inside onActivityResult: anything thrown here closes the app.
  override fun parseResult(input: String, resultCode: Int, intent: Intent?): List<Uri> {
    if (resultCode != Activity.RESULT_OK || intent == null) return emptyList()
    val several = intent.clipData ?: return listOfNotNull(intent.data)
    return (0 until several.itemCount).mapNotNull { several.getItemAt(it).uri }
  }
}
