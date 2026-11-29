package app.scriptable.android

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/** Lets background script code ask the foreground UI for dialogs/permissions. 脚本与前台界面的桥。 */
object UiBridge {
    class AlertReq(val spec: JSONObject, val result: CompletableDeferred<JSONObject>)
    class PermReq(val perms: Array<String>, val result: CompletableDeferred<Boolean>)

    val alertState = MutableStateFlow<AlertReq?>(null)
    val perm = MutableStateFlow<PermReq?>(null)

    suspend fun alert(spec: JSONObject): JSONObject {
        val d = CompletableDeferred<JSONObject>()
        alertState.value = AlertReq(spec, d)
        try { return d.await() } finally { alertState.value = null }
    }

    suspend fun permission(vararg p: String): Boolean {
        val d = CompletableDeferred<Boolean>()
        perm.value = PermReq(arrayOf(*p), d)
        try { return d.await() } finally { perm.value = null }
    }
}
