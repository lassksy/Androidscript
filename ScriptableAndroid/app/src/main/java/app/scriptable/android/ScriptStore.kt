package app.scriptable.android

import android.content.Context
import java.io.File

/** Scripts live in app-private storage (filesDir/Scripts). 脚本存放在应用私有目录。 */
object ScriptStore {
    fun dir(c: Context) = File(c.filesDir, "Scripts").apply { mkdirs() }
    private fun file(c: Context, n: String) = File(dir(c), n.replace(Regex("[/\\\\]"), "_") + ".js")
    fun list(c: Context): List<String> = dir(c).listFiles { f -> f.extension == "js" }?.map { it.nameWithoutExtension }?.sorted() ?: emptyList()
    fun read(c: Context, n: String): String? = file(c, n).takeIf { it.exists() }?.readText()
    fun write(c: Context, n: String, t: String) = file(c, n).writeText(t)
    fun delete(c: Context, n: String) { file(c, n).delete() }

    fun ensureSamples(c: Context) {
        if (list(c).isNotEmpty()) return
        write(c, "Hello", """
// 你好 / Hello
const a = new Alert();
a.title = "Hello 你好";
a.message = "Running natively on Android";
a.addAction("OK");
await a.presentAlert();
const j = await new Request("https://httpbin.org/json").loadJSON();
console.log(JSON.stringify(j).slice(0, 80));
console.log(Device.systemName() + " " + Device.systemVersion());
""".trimIndent())
        write(c, "Widget", """
// Add the "Scriptable Android" widget to the home screen and pick this script.
// 在主屏幕添加小组件并选择此脚本。
const w = new ListWidget();
w.backgroundColor = Color.dynamic(new Color("FFFFFF"), new Color("1C1B1F"));
w.setPadding(12, 12, 12, 12);
const t = w.addText("Hello 你好");
t.font = Font.boldSystemFont(18);
t.textColor = Color.dynamic(new Color("000000"), new Color("FFFFFF"));
w.addSpacer(6);
w.addDate(new Date());
Script.setWidget(w);
""".trimIndent())
    }
}
