package ru.school.banner.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.runBlocking

/**
 * Провайдер баннера-виджета. Получает ACTION_REFRESH (от будильников) и
 * сразу перерисовывает оба типа виджетов — они лёгкие.
 */
class BannerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = BannerWidget()

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        WidgetRefresher.scheduleNext(context.applicationContext)
        WidgetRefresher.scheduleMorningSync(context.applicationContext)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == WidgetRefresher.ACTION_REFRESH) {
            val app = context.applicationContext
            runBlocking {
                try {
                    BannerWidget().updateAll(app)
                    DayListWidget().updateAll(app)
                } finally {
                    WidgetRefresher.scheduleNext(app)
                    WidgetRefresher.scheduleMorningSync(app)
                }
            }
        }
    }
}
