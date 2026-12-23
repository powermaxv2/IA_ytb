package com.powermaxv2.ytdownloader

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.widget.ToolsWidget
import com.powermaxv2.ytdownloader.core.widget.WidgetTools
import com.powermaxv2.ytdownloader.ui.AppTheme
import com.powermaxv2.ytdownloader.ui.skin.SkinBackground
import com.powermaxv2.ytdownloader.ui.skin.tokensFor
import com.powermaxv2.ytdownloader.ui.widget.WidgetConfigScreen

/**
 * Chooses the tools of one "Outils Gulp" widget: when it is placed (optional on Android 12+) and later from its
 * "Reconfigurer" button. Launchers start it, so it is exported: an id that is not one of Gulp's widgets is refused.
 */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val skin = App.instance.prefs.settings.value.skin
        val bars = if (tokensFor(skin).isLight) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) else SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        super.onCreate(savedInstanceState)
        val id = runCatching { intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) }
            .getOrDefault(AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        // Leaving without a choice: the launcher does not place the widget.
        setResult(Activity.RESULT_CANCELED, result)
        val manager = AppWidgetManager.getInstance(this)
        if (manager == null || !ToolsWidget.owns(this, manager, id)) {
            finish()
            return
        }
        setContent {
            var chosen by rememberSaveable { mutableStateOf(WidgetTools.encode(ToolsWidget.tools(this@WidgetConfigActivity, id))) }
            AppTheme(Platform.YOUTUBE, skin) {
                Box(Modifier.fillMaxSize()) {
                    SkinBackground()
                    WidgetConfigScreen(
                        tools = WidgetTools.decode(chosen),
                        onToggle = { chosen = WidgetTools.encode(WidgetTools.toggle(WidgetTools.decode(chosen), it)) },
                        onDone = {
                            ToolsWidget.saveTools(this@WidgetConfigActivity, id, WidgetTools.decode(chosen))
                            ToolsWidget.update(this@WidgetConfigActivity, manager, id)
                            setResult(Activity.RESULT_OK, result)
                            finish()
                        },
                    )
                }
            }
        }
    }
}
