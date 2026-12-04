package ru.school.banner.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import ru.school.banner.data.MySchoolException
import ru.school.banner.logic.QuickSync
import ru.school.banner.data.ApiPrefs

/**
 * Тихий фон: обновляет расписание за текущую неделю (замены учителей и
 * переносы), не трогая личные заметки. Запускается раз в 6 часов (минимум
 * для WorkManager) при наличии сети; без сохранённого аккаунта — noop.
 */
class SyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val appCtx = applicationContext
        if (ApiPrefs.loadAccount(appCtx) == null) return Result.success()
        return try {
            QuickSync.refreshAndReplace(appCtx)
            try {
                QuickSync.enrichTeachers(appCtx)
            } catch (_: Exception) {
                // догрузка учителей — не критична
            }
            Result.success()
        } catch (e: MySchoolException) {
            if (e.httpCode == 401) Result.failure() else Result.retry()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
