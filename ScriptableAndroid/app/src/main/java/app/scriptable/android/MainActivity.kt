@file:OptIn(ExperimentalMaterial3Api::class)
package app.scriptable.android

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private var external by mutableStateOf<Pair<String, Map<String, String>>?>(null)
    private var shared by mutableStateOf<List<String>>(emptyList())

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        UiBridge.perm.value?.result?.complete(res.values.any { it })
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ScriptStore.ensureSamples(this)
        handle(intent)
        lifecycleScope.launch { UiBridge.perm.filterNotNull().collect { permLauncher.launch(it.perms) } }
        setContent { App() }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); handle(i) }

    private fun handle(i: Intent) {
        when (i.action) {
            Intent.ACTION_VIEW -> i.data?.takeIf { it.scheme == "scriptable" && it.host == "run" }?.let { u ->
                val n = u.getQueryParameter("scriptName") ?: return
                external = n to u.queryParameterNames.filter { it != "scriptName" }.associateWith { u.getQueryParameter(it) ?: "" }
            }
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)?.let { shared = listOf(it) }
        }
    }

    private fun publishShortcuts(names: List<String>) {
        ShortcutManagerCompat.setDynamicShortcuts(this, names.take(4).map { n ->
            ShortcutInfoCompat.Builder(this, "run_$n").setShortLabel(n)
                .setIntent(Intent(Intent.ACTION_VIEW, Uri.parse("scriptable://run?scriptName=" + Uri.encode(n)), this, MainActivity::class.java)).build()
        })
    }

    @Composable private fun App() {
        val ctx = LocalContext.current; val dark = isSystemInDarkTheme()
        val scheme = when { Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)  // Material You 动态取色
            dark -> darkColorScheme(); else -> lightColorScheme() }
        MaterialTheme(colorScheme = scheme) { Surface(Modifier.fillMaxSize()) { Root(dark); AlertHost(); ExternalDialog() } }
    }

    @Composable private fun Root(dark: Boolean) {
        val ctx = LocalContext.current; val scope = rememberCoroutineScope()
        var scripts by remember { mutableStateOf(ScriptStore.list(ctx)) }
        var open by remember { mutableStateOf<String?>(null) }
        val running by ScriptRunner.running.collectAsState()
        fun refresh() { scripts = ScriptStore.list(ctx); publishShortcuts(scripts) }
        fun run(n: String) { if (!running) scope.launch { ScriptRunner.runUi(ctx, n, shared) } }
        LaunchedEffect(Unit) { publishShortcuts(scripts) }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(open ?: stringResource(R.string.app_name)) },
                    navigationIcon = { if (open != null) TextButton({ open = null; refresh() }) { Text("←") } },
                    actions = { open?.let { n ->
                        TextButton({ ctx.getSharedPreferences("app", 0).edit().putString("tile_script", n).apply(); Toast.makeText(ctx, "✓ ${ctx.getString(R.string.tile)}", Toast.LENGTH_SHORT).show() }) { Text(stringResource(R.string.tile)) }
                        TextButton({ run(n) }) { Text(stringResource(R.string.run)) }
                    } })
            },
            floatingActionButton = { if (open == null) ExtendedFloatingActionButton(onClick = {
                var i = 1; while (ScriptStore.read(ctx, "Untitled $i") != null) i++
                ScriptStore.write(ctx, "Untitled $i", "// 新脚本 / New script\n"); refresh(); open = "Untitled $i"
            }) { Text("+ " + stringResource(R.string.new_script)) } }
        ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    val n = open
                    if (n == null) LazyColumn { items(scripts) { s ->
                        ListItem(headlineContent = { Text(s) }, modifier = Modifier.clickable { open = s },
                            trailingContent = { Row {
                                TextButton({ run(s) }) { Text(stringResource(R.string.run)) }
                                TextButton({ ScriptStore.delete(ctx, s); refresh() }) { Text(stringResource(R.string.delete)) }
                            } })
                    } } else key(n) { Editor(n, dark) }
                }
                ConsolePanel()
            }
        }
    }

    @Composable private fun Editor(name: String, dark: Boolean) {
        val ctx = LocalContext.current
        var tf by remember { mutableStateOf(TextFieldValue(ScriptStore.read(ctx, name) ?: "")) }
        BasicTextField(tf, { tf = it; ScriptStore.write(ctx, name, it.text) },
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            visualTransformation = remember(dark) { JsHighlight(dark) })
    }

    @Composable private fun ConsolePanel() {
        val logs by ScriptRunner.logs.collectAsState()
        if (logs.isEmpty()) return
        Column(Modifier.fillMaxWidth().heightIn(max = 180.dp).background(MaterialTheme.colorScheme.surfaceVariant).padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.console), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                TextButton({ ScriptRunner.logs.value = emptyList() }) { Text(stringResource(R.string.clear)) }
            }
            Column(Modifier.verticalScroll(rememberScrollState())) { logs.forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp) } }
        }
    }

    /** Renders Alert from scripts as a native dialog. 将脚本中的 Alert 渲染为原生对话框。 */
    @Composable private fun AlertHost() {
        val req by UiBridge.alertState.collectAsState()
        val r = req ?: return
        val spec = r.spec; val fs = spec.getJSONArray("fields"); val acts = spec.getJSONArray("actions")
        val values = remember(r) { mutableStateListOf<String>().apply { for (i in 0 until fs.length()) add(fs.getJSONObject(i).optString("t")) } }
        fun done(i: Int) = r.result.complete(JSONObject().put("index", i).put("fields", JSONArray(values.toList())))
        AlertDialog(onDismissRequest = { done(-1) }, confirmButton = {},
            title = { Text(spec.optString("title")) },
            text = { Column {
                Text(spec.optString("message"))
                for (i in 0 until fs.length()) { val f = fs.getJSONObject(i)
                    OutlinedTextField(values[i], { values[i] = it }, placeholder = { Text(f.optString("p")) }, singleLine = true,
                        visualTransformation = if (f.optBoolean("s")) PasswordVisualTransformation() else VisualTransformation.None) }
                if (acts.length() == 0) TextButton({ done(0) }) { Text("OK") }
                var idx = 0
                for (i in 0 until acts.length()) { val a = acts.getJSONObject(i); val cancel = a.getString("k") == "c"; val mine = if (cancel) -1 else idx++
                    TextButton({ done(mine) }) { Text(a.getString("t"), color = if (a.getString("k") == "d") MaterialTheme.colorScheme.error else Color.Unspecified) } }
            } })
    }

    /** External URL-scheme runs need explicit consent. 外部链接调用需用户确认,防止恶意网页触发脚本。 */
    @Composable private fun ExternalDialog() {
        external?.let { (name, q) ->
            AlertDialog(onDismissRequest = { external = null },
                title = { Text(stringResource(R.string.ext_title)) }, text = { Text(stringResource(R.string.ext_msg, name)) },
                confirmButton = { TextButton({ external = null; lifecycleScope.launch { ScriptRunner.runUi(this@MainActivity, name, emptyList(), q) } }) { Text(stringResource(R.string.allow)) } },
                dismissButton = { TextButton({ external = null }) { Text(stringResource(R.string.deny)) } })
        }
    }
}

/** Minimal JavaScript syntax highlighting. 简易 JS 语法高亮。 */
class JsHighlight(private val dark: Boolean) : VisualTransformation {
    private val re = Regex("""(//.*)|("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|`[^`]*`)|\b(const|let|var|function|return|if|else|for|while|await|async|new|class|try|catch|throw|import|true|false|null|undefined)\b|(\b\d+(?:\.\d+)?\b)""")
    override fun filter(text: AnnotatedString): TransformedText {
        val b = AnnotatedString.Builder(text.text)
        val cols = if (dark) listOf(0xFF8E8E93, 0xFFA5D6A7, 0xFFFF8A65, 0xFF90CAF9) else listOf(0xFF6B6B6B, 0xFF2E7D32, 0xFFC62828, 0xFF1565C0)
        for (m in re.findAll(text.text)) {
            val g = (1..4).first { m.groups[it] != null }
            b.addStyle(SpanStyle(color = Color(cols[g - 1])), m.range.first, m.range.last + 1)
        }
        return TransformedText(b.toAnnotatedString(), OffsetMapping.Identity)
    }
}
