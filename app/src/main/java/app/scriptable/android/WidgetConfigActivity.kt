package app.scriptable.android

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/** Shown when the user places the widget: choose which script it runs. 添加小组件时选择脚本。 */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setResult(RESULT_CANCELED)
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize().systemBarsPadding()) {
                    Column {
                        Text(stringResource(R.string.pick_script), Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
                        LazyColumn {
                            items(ScriptStore.list(this@WidgetConfigActivity)) { n ->
                                ListItem(headlineContent = { Text(n) }, modifier = Modifier.clickable { pick(id, n) })
                            }
                        }
                    }
                }
            }
        }
    }

    private fun pick(id: Int, n: String) {
        getSharedPreferences("widgets", 0).edit().putString("script_$id", n).apply()
        lifecycleScope.launch {
            val gid = GlanceAppWidgetManager(this@WidgetConfigActivity).getGlanceIdBy(id)
            ScriptWidget().update(this@WidgetConfigActivity, gid)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
            finish()
        }
    }
}
