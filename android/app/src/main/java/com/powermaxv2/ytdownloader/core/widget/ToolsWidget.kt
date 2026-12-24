package com.powermaxv2.ytdownloader.core.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import com.powermaxv2.ytdownloader.R
import com.powermaxv2.ytdownloader.core.entry.QuickTool
import com.powermaxv2.ytdownloader.core.entry.ToolEntry
import com.powermaxv2.ytdownloader.core.i18n.Lang

/** Widget "Outils Gulp": the logo and up to four tools, each opened by a touch. Chosen in WidgetConfigActivity. */
class ToolsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = ids.forEach { update(context, manager, it) }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        update(context, manager, id)

    override fun onDeleted(context: Context, ids: IntArray) {
        prefs(context).edit().apply { ids.forEach { remove(key(it)) } }.apply()
    }

    companion object {
        private val buttons = intArrayOf(R.id.widget_button_1, R.id.widget_button_2, R.id.widget_button_3, R.id.widget_button_4)
        private val icons = intArrayOf(R.id.widget_icon_1, R.id.widget_icon_2, R.id.widget_icon_3, R.id.widget_icon_4)
        private val texts = intArrayOf(R.id.widget_text_1, R.id.widget_text_2, R.id.widget_text_3, R.id.widget_text_4)

        /** Android refuses more than 16 sizes in one RemoteViews. */
        private const val MAX_SIZES = 16

        fun tools(context: Context, id: Int): List<QuickTool> = WidgetTools.decode(prefs(context).getString(key(id), null))

        fun saveTools(context: Context, id: Int, tools: List<QuickTool>) {
            prefs(context).edit().putString(key(id), WidgetTools.encode(tools)).apply()
        }

        /** True when [id] is a widget of this provider (the setup screen is exported: its id can be anything). */
        fun owns(context: Context, manager: AppWidgetManager, id: Int): Boolean =
            id != AppWidgetManager.INVALID_APPWIDGET_ID &&
                runCatching { manager.getAppWidgetInfo(id)?.provider }.getOrNull() == ComponentName(context, ToolsWidget::class.java)

        fun update(context: Context, manager: AppWidgetManager, id: Int) {
            manager.updateAppWidget(id, views(context, tools(context, id), manager.getAppWidgetOptions(id) ?: Bundle.EMPTY))
        }

        /** Every widget drawn again, after a change of language. */
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            manager.getAppWidgetIds(ComponentName(context, ToolsWidget::class.java)).forEach { update(context, manager, it) }
        }

        /** The widget at the size(s) the launcher gives it: exact ones on Android 12+, the portrait one before. */
        internal fun views(context: Context, tools: List<QuickTool>, options: Bundle): RemoteViews {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                @Suppress("DEPRECATION")
                val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty().distinct().take(MAX_SIZES)
                if (sizes.isNotEmpty()) return RemoteViews(sizes.associateWith { render(context, WidgetPlan.of(tools, it.width, it.height)) })
            }
            val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).toFloat()
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat()
            return render(
                context,
                if (width > 0 && height > 0) WidgetPlan.of(tools, width, height) else WidgetPlan.of(tools, WidgetPlan.DEFAULT_WIDTH, WidgetPlan.DEFAULT_HEIGHT),
            )
        }

        /** [plan] drawn; [live] false for the preview of the setup screen, whose buttons do nothing. */
        fun render(context: Context, plan: WidgetPlan, live: Boolean = true): RemoteViews {
            val views = RemoteViews(context.packageName, if (plan.grid) R.layout.widget_tools_grid else R.layout.widget_tools)
            views.setViewVisibility(R.id.widget_logo, if (plan.logo) View.VISIBLE else View.GONE)
            if (live) homeIntent(context)?.let { views.setOnClickPendingIntent(R.id.widget_logo, it) }
            val translated = Lang.wrap(context)
            buttons.forEachIndexed { i, button ->
                val tool = plan.tools.getOrNull(i)
                views.setViewVisibility(button, if (tool != null) View.VISIBLE else View.GONE)
                if (tool == null) return@forEachIndexed
                val name = translated.getString(tool.label)
                views.setImageViewResource(icons[i], tool.icon)
                views.setTextViewText(texts[i], name)
                views.setViewVisibility(texts[i], if (plan.labels) View.VISIBLE else View.GONE)
                views.setContentDescription(button, name)
                if (live) views.setOnClickPendingIntent(button, ToolEntry.pendingIntent(context, tool))
            }
            return views
        }

        private fun homeIntent(context: Context): PendingIntent? =
            context.packageManager.getLaunchIntentForPackage(context.packageName)
                ?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }

        private fun prefs(context: Context) = context.getSharedPreferences("widget-tools", Context.MODE_PRIVATE)

        private fun key(id: Int) = "tools_$id"
    }
}
