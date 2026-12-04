package ru.school.banner

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import ru.school.banner.data.BannerDatabase
import ru.school.banner.worker.SyncWorker
import ru.school.banner.widget.WidgetRefresher
import java.util.concurrent.TimeUnit

class BannerApp : Application() {
    val db: BannerDatabase by lazy { BannerDatabase.build(this) }

    override fun onCreate() {
        super.onCreate()
        // Тихое периодическое обновление расписания (раз в 6 часов, по сети)
        try {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                "banner_sync",
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        } catch (_: Exception) {
            // WorkManager не инициализировался — не критично
        }
        // Перерисовка виджета + будильники на границы уроков + утренний sync
        WidgetRefresher.refreshNow(this)
        WidgetRefresher.scheduleMorningSync(this)
    }
}

/** После перезагрузки телефона: будильники и виджет — снова на месте. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            WidgetRefresher.refreshNow(context)
            WidgetRefresher.scheduleMorningSync(context)
        }
    }
}

