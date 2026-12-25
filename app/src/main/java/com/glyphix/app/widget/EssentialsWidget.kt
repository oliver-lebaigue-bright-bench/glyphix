package com.glyphix.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import android.widget.RemoteViews
import com.glyphix.app.R
import com.glyphix.app.logic.device.DeviceReading
import com.glyphix.app.logic.terms.TermsStore
import com.glyphix.app.ui.MainActivity
import java.util.Date

/** A launcher-managed, low-frequency widget. No service, network or wake lock. */
class EssentialsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.essentials_widget)
            if (TermsStore.hasAccepted(context)) {
                val reading = runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
                val percent = DeviceReading.percent(reading?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)?.toLong() ?: -1, reading?.getIntExtra(BatteryManager.EXTRA_SCALE, -1)?.toLong() ?: -1)
                views.setTextViewText(R.id.essentials_widget_value, if (percent >= 0) "$percent%" else "—")
                views.setTextViewText(R.id.essentials_widget_detail, if (percent >= 0) "Battery · ${DateFormat.getTimeFormat(context).format(Date())}" else "Battery not reported")
            } else {
                views.setTextViewText(R.id.essentials_widget_value, "Glyphix")
                views.setTextViewText(R.id.essentials_widget_detail, "Tap to finish setup")
            }
            val open = Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_DEVICE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            views.setOnClickPendingIntent(R.id.essentials_widget_root, PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            manager.updateAppWidget(id, views)
        }
    }
}
