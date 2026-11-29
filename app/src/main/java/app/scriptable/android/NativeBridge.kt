package app.scriptable.android

import android.annotation.SuppressLint
import android.content.*
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Native implementations behind the JS API. JS API 背后的原生实现。 */
class NativeBridge(private val ctx: Context, private val name: String, private val env: RunEnv) {
    var widgetJson: String? = null
    var output: String? = null

    private fun ok(v: Any?) = JSONObject().put("v", v ?: JSONObject.NULL).toString()
    private fun err(e: Throwable) = JSONObject().put("e", e.message ?: e.toString()).toString()

    fun sync(m: String, j: String): String = try { ok(syncImpl(m, JSONObject(j))) } catch (e: Throwable) { err(e) }

    private fun syncImpl(m: String, a: JSONObject): Any? = when (m) {
        "env" -> JSONObject().put("name", name).put("widget", env.widget).put("family", env.family ?: JSONObject.NULL)
            .put("query", JSONObject(env.query)).put("texts", JSONArray(env.texts)).put("urls", JSONArray(env.urls))
        "log" -> { ScriptRunner.log(a.getString("l"), a.getString("m")); null }
        "b64" -> if (a.getString("op") == "enc") Base64.encodeToString(a.getString("s").toByteArray(), Base64.NO_WRAP)
                 else String(Base64.decode(a.getString("s"), Base64.DEFAULT))
        "fm" -> fm(a)
        "pb" -> pb(a)
        "kc" -> kc(a)
        "module" -> ScriptStore.read(ctx, a.getString("n")) ?: error("Module not found: ${a.getString("n")}")
        "widget" -> { widgetJson = a.getString("json"); null }
        "output" -> { output = a.optString("v"); null }
        "device" -> {
            val bm = ctx.getSystemService(BatteryManager::class.java); val dm = ctx.resources.displayMetrics
            JSONObject().put("model", Build.MODEL).put("name", Build.DEVICE).put("ver", Build.VERSION.RELEASE)
                .put("locale", Locale.getDefault().toLanguageTag())
                .put("battery", bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) / 100.0).put("charging", bm.isCharging)
                .put("w", dm.widthPixels / dm.density).put("h", dm.heightPixels / dm.density)
        }
        else -> error("Unknown method $m")
    }

    // File access is sandboxed to app-private dirs. 文件访问限制在应用私有目录内。
    private fun safe(p: String): File {
        val f = File(p).canonicalFile
        val roots = listOf(ctx.filesDir, ctx.cacheDir).map { it.canonicalPath }
        require(roots.any { f.path == it || f.path.startsWith(it + File.separator) }) { "Path outside sandbox: $p" }
        return f
    }

    private fun fm(a: JSONObject): Any? {
        val op = a.getString("op")
        if (op == "dirs") return JSONObject().put("docs", ScriptStore.dir(ctx).path)
            .put("lib", File(ctx.filesDir, "Library").apply { mkdirs() }.path).put("tmp", ctx.cacheDir.path)
        val f = safe(a.getString("p"))
        return when (op) {
            "read" -> Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
            "write" -> { f.parentFile?.mkdirs(); f.writeBytes(Base64.decode(a.getString("b64"), Base64.DEFAULT)); null }
            "exists" -> f.exists()
            "isDir" -> f.isDirectory
            "list" -> JSONArray((f.list() ?: emptyArray<String>()).sorted())
            "remove" -> f.deleteRecursively()
            "mkdir" -> f.mkdirs()
            "move" -> f.renameTo(safe(a.getString("to")))
            "copy" -> { f.copyTo(safe(a.getString("to")), true); null }
            else -> error("Unknown fm op")
        }
    }

    private fun pb(a: JSONObject): Any? {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        return if (a.getString("op") == "set") { cm.setPrimaryClip(ClipData.newPlainText("s", a.getString("s"))); null }
        else cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
    }

    private fun kc(a: JSONObject): Any? {
        val p = EncryptedSharedPreferences.create(ctx, "keychain", MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV, EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
        val k = a.getString("k")
        return when (a.getString("op")) {
            "has" -> p.contains(k); "get" -> p.getString(k, null)
            "set" -> { p.edit().putString(k, a.getString("v")).apply(); null }
            "del" -> { p.edit().remove(k).apply(); null }
            else -> error("Unknown kc op")
        }
    }

    suspend fun async(m: String, j: String): String = try { ok(asyncImpl(m, JSONObject(j))) }
        catch (e: CancellationException) { throw e } catch (e: Throwable) { err(e) }

    private fun granted(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private suspend fun asyncImpl(m: String, a: JSONObject): Any? = when (m) {
        "sleep" -> { delay(a.getLong("ms")); null }
        "request" -> withContext(Dispatchers.IO) { request(a) }
        "alert" -> { check(env.interactive) { "Alert requires the app to be in the foreground" }; UiBridge.alert(a) }
        "notify" -> {
            if (env.interactive && Build.VERSION.SDK_INT >= 33 && !granted(android.Manifest.permission.POST_NOTIFICATIONS))
                UiBridge.permission(android.Manifest.permission.POST_NOTIFICATIONS)
            Notifier.schedule(ctx, a); null
        }
        "open" -> { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.getString("url"))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); null }
        "share" -> {
            val i = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, a.getString("text")), null)
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); null
        }
        "location" -> {
            val fine = android.Manifest.permission.ACCESS_FINE_LOCATION; val coarse = android.Manifest.permission.ACCESS_COARSE_LOCATION
            if (!granted(fine) && !granted(coarse)) {
                check(env.interactive) { "Location permission not granted" }
                check(UiBridge.permission(fine, coarse)) { "Location permission denied" }
            }
            val lm = ctx.getSystemService(LocationManager::class.java)
            val loc = lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time } ?: error("No location available")
            JSONObject().put("latitude", loc.latitude).put("longitude", loc.longitude).put("altitude", loc.altitude)
        }
        else -> error("Unknown method $m")
    }

    private fun request(a: JSONObject): JSONObject {
        val url = URL(a.getString("url"))
        require(url.protocol == "http" || url.protocol == "https") { "Only http/https is allowed" }
        val t = (a.optInt("timeout", 60)) * 1000
        val c = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = a.optString("method", "GET"); connectTimeout = t; readTimeout = t
            a.optJSONObject("headers")?.let { h -> h.keys().forEach { setRequestProperty(it, h.getString(it)) } }
            a.optJSONObject("body")?.let { b ->
                doOutput = true
                outputStream.use { it.write(if (b.has("b64")) Base64.decode(b.getString("b64"), Base64.DEFAULT) else b.getString("s").toByteArray()) }
            }
        }
        val code = c.responseCode
        val bytes = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes() } ?: ByteArray(0)
        val hs = JSONObject(); c.headerFields.forEach { (k, v) -> if (k != null) hs.put(k, v.joinToString(",")) }
        return JSONObject().put("status", code).put("headers", hs).put("mime", c.contentType ?: JSONObject.NULL)
            .put("b64", Base64.encodeToString(bytes, Base64.NO_WRAP))
    }
}
