package app.scriptable.android

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.clickable
import androidx.glance.appwidget.*
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.color.ColorProvider as DayNight
import androidx.glance.layout.*
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Home-screen widget: runs the chosen script, renders Script.setWidget() output natively with Glance. */
class ScriptWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val script = context.getSharedPreferences("widgets", 0).getString("script_$appId", null)
        val o = AppWidgetManager.getInstance(context).getAppWidgetOptions(appId)
        val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH); val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        val family = when { w < 180 && h < 180 -> "small"; h < 180 -> "medium"; else -> "large" }
        val res = script?.let { withTimeoutOrNull(25_000) { ScriptRunner.run(context, it, RunEnv(widget = true, family = family, interactive = false)) } }
        val root = res?.widgetJson?.let { JSONObject(it) }
        provideContent {
            if (root != null) Stack(root, true)
            else Box(GlanceModifier.fillMaxSize().padding(8.dp)) { Text(res?.error ?: "Tap and hold → reconfigure", maxLines = 6) }
        }
    }
}
class ScriptWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = ScriptWidget() }

private fun rgb(hex: String, a: Double): Color = try { Color(android.graphics.Color.parseColor("#$hex")).copy(alpha = a.toFloat()) } catch (e: Exception) { Color.Black }
private fun color(j: JSONObject, op: Double = 1.0): androidx.glance.unit.ColorProvider {
    val a = j.optDouble("a", 1.0) * op; val day = rgb(j.getString("l"), a)
    return DayNight(day, if (j.has("d")) rgb(j.getString("d"), a) else day)
}

private fun mod(n: JSONObject, root: Boolean = false): GlanceModifier {
    var m: GlanceModifier = GlanceModifier
    if (root) m = m.fillMaxSize()
    n.optJSONObject("bg")?.let { m = m.background(color(it)) }
    if (n.optInt("radius") > 0) m = m.cornerRadius(n.getInt("radius").dp)
    n.optJSONArray("pad")?.let { m = m.padding(top = it.getInt(0).dp, start = it.getInt(1).dp, bottom = it.getInt(2).dp, end = it.getInt(3).dp) }
    n.optJSONObject("size")?.let { s -> if (s.optInt("width") > 0) m = m.width(s.getInt("width").dp); if (s.optInt("height") > 0) m = m.height(s.getInt("height").dp) }
    n.optString("url").takeIf { it.isNotEmpty() }?.let { m = m.clickable(actionStartActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) }
    return m
}

@Composable private fun Stack(n: JSONObject, root: Boolean = false, extra: GlanceModifier = GlanceModifier) {
    val m = extra.then(mod(n, root))
    if (n.optBoolean("h")) Row(m, verticalAlignment = if (n.optString("align") == "c") Alignment.CenterVertically else Alignment.Top) {
        val w = GlanceModifier.defaultWeight(); Kids(n, true, w)
    } else Column(m, horizontalAlignment = if (n.optString("align") == "c") Alignment.CenterHorizontally else Alignment.Start) {
        val w = GlanceModifier.defaultWeight(); Kids(n, false, w)
    }
}

@Composable private fun Kids(n: JSONObject, horizontal: Boolean, weight: GlanceModifier) {
    val kids = n.optJSONArray("children") ?: return
    val gap = n.optInt("spacing")
    for (i in 0 until kids.length()) {
        if (i > 0 && gap > 0) Spacer(if (horizontal) GlanceModifier.width(gap.dp) else GlanceModifier.height(gap.dp))
        val k = kids.getJSONObject(i)
        when (k.getString("type")) {
            "stack" -> Stack(k)
            "spacer" -> if (k.has("len")) Spacer(if (horizontal) GlanceModifier.width(k.getInt("len").dp) else GlanceModifier.height(k.getInt("len").dp)) else Spacer(weight)
            "text" -> {
                val f = k.optJSONObject("font")
                Text(k.getString("text"), mod(k), maxLines = k.optInt("lines").takeIf { it > 0 } ?: Int.MAX_VALUE,
                    style = TextStyle(
                        color = k.optJSONObject("color")?.let { color(it, k.optDouble("op", 1.0)) } ?: DayNight(Color.Black, Color.White),
                        fontSize = (f?.optDouble("size", 16.0) ?: 16.0).sp,
                        fontWeight = when (f?.optString("w")) { "b" -> FontWeight.Bold; "s" -> FontWeight.Medium; else -> FontWeight.Normal },
                        textAlign = when (k.optString("align")) { "c" -> TextAlign.Center; "r" -> TextAlign.End; else -> TextAlign.Start }))
            }
            "image" -> {
                val raw = Base64.decode(k.getString("b64"), Base64.DEFAULT)
                BitmapFactory.decodeByteArray(raw, 0, raw.size)?.let { bmp ->
                    val s = 400f / maxOf(bmp.width, bmp.height, 400)  // keep RemoteViews small 控制位图大小
                    val b = if (s < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true) else bmp
                    var im: GlanceModifier = mod(k)
                    k.optJSONObject("size")?.let { sz -> im = im.width(sz.optInt("width", 40).dp).height(sz.optInt("height", 40).dp) }
                    Image(ImageProvider(b), null, im, contentScale = ContentScale.Fit)
                }
            }
        }
    }
}

/** Shown when the user places the widget: choose which script it runs. 添加小组件时选择脚本。 */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setResult(RESULT_CANCELED)
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        setContent {
            MaterialTheme { Surface(Modifier.fillMaxSize().systemBarsPadding()) {
                Column {
                    Text(stringResource(R.string.pick_script), Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
                    LazyColumn { items(ScriptStore.list(this@WidgetConfigActivity)) { n -> ListItem(headlineContent = { androidx.compose.material3.Text(n) }, modifier = Modifier.clickable { pick(id, n) }) } }
                }
            } }
        }
    }
    private fun pick(id: Int, n: String) {
        getSharedPreferences("widgets", 0).edit().putString("script_$id", n).apply()
        lifecycleScope.launch {
            ScriptWidget().update(this@WidgetConfigActivity, GlanceAppWidgetManager(this@WidgetConfigActivity).getGlanceIdBy(id))
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)); finish()
        }
    }
}
