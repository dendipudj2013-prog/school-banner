package ru.school.banner.widget

import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidget
import kotlinx.coroutines.runBlocking

/**
 * Получает ACTION_REFRESH (от будильников/системного update) и сразу
 * перерисовывает оба типа виджетов — они лёгкие.
 */
class BannerWidgetReceiver : GlanceAppWidget() {
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == WidgetRefresher.ACTION_REFRESH) {
            runBlocking {
                BannerWidget().updateAll(context)
                DayListWidget().updateAll(context)
                WidgetRefresher.scheduleNext(context)
                WidgetRefresher.scheduleMorningSync(context)
            }
        }
    }
}
