package app.scriptable.android

import android.content.Context
import com.dokar.quickjs.binding.asyncFunction
import com.dokar.quickjs.binding.function
import com.dokar.quickjs.evaluate
import com.dokar.quickjs.quickJs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

class RunEnv(
    val query: Map<String, String> = emptyMap(),
    val texts: List<String> = emptyList(),
    val urls: List<String> = emptyList(),
    val widget: Boolean = false,
    val family: String? = null,
    val interactive: Boolean = true,
)
class RunResult(val output: String?, val widgetJson: String?, val error: String?)

object ScriptRunner {
    val logs = MutableStateFlow<List<String>>(emptyList())
    val running = MutableStateFlow(false)

    fun log(level: String, msg: String) = logs.update { it + (if (level == "log") msg else "[$level] $msg") }

    /** Run from the app UI: clears the console and shows output. 在应用内运行。 */
    suspend fun runUi(ctx: Context, name: String, texts: List<String> = emptyList(), query: Map<String, String> = emptyMap()) {
        logs.value = emptyList(); running.value = true
        try { run(ctx, name, RunEnv(query = query, texts = texts)).output?.let { log("log", "→ $it") } }
        finally { running.value = false }
    }

    suspend fun run(ctx: Context, name: String, env: RunEnv): RunResult = withContext(Dispatchers.Default) {
        val src = ScriptStore.read(ctx, name) ?: return@withContext RunResult(null, null, "Script not found: $name")
        val app = ctx.applicationContext
        val bridge = NativeBridge(app, name, env)
        val prelude = app.assets.open("prelude.js").bufferedReader().readText()
        var error: String? = null
        try {
            quickJs(Dispatchers.Default) {
                function("__sync") { a -> bridge.sync(a[0] as String, a[1] as String) }
                asyncFunction("__async") { a -> bridge.async(a[0] as String, a[1] as String) }
                evaluate<Any?>(prelude, "prelude.js")
                // async wrapper gives scripts top-level await / return. 包一层 async 以支持顶层 await。
                evaluate<Any?>("await (async () => {\n$src\n})();", "$name.js")
            }
        } catch (e: CancellationException) { throw e
        } catch (e: Throwable) { if (e.message?.contains("__SCRIPT_COMPLETE__") != true) error = e.message ?: e.toString() }
        error?.let { log("error", it) }
        RunResult(bridge.output, bridge.widgetJson, error)
    }
}
