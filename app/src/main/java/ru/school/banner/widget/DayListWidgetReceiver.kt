package ru.school.banner.widget

import androidx.glance.appwidget.GlanceAppWidgetReceiver

/** Провайдер «карточки дня». Обновления приходят через BannerWidgetReceiver. */
class DayListWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = DayListWidget()
}
