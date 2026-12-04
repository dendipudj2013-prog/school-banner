package ru.school.banner.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ru.school.banner.BannerApp
import ru.school.banner.data.Lesson
import ru.school.banner.data.MySchoolException
import ru.school.banner.data.ApiPrefs
import ru.school.banner.logic.QuickSync
import ru.school.banner.widget.WidgetRefresher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class EditorViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = (app as BannerApp).db.lessonDao()

    val lessons: StateFlow<List<Lesson>> = dao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun save(lesson: Lesson) = viewModelScope.launch {
        dao.upsert(lesson)
        refreshWidget()
        kotlinx.coroutines.delay(300)
        refreshWidget()
    }

    fun delete(lesson: Lesson) = viewModelScope.launch {
        dao.delete(lesson)
        refreshWidget()
        kotlinx.coroutines.delay(300)
        refreshWidget()
    }

    /** Импорт расписания из «Моя Школа» (или другого источника). */
    fun importLessons(newLessons: List<Lesson>, clearExisting: Boolean) = viewModelScope.launch {
        if (clearExisting) dao.clearAll()
        newLessons.forEach { dao.upsert(it) }
        ApiPrefs.markSynced(getApplication())
        refreshWidget()
        kotlinx.coroutines.delay(300)
        refreshWidget()
    }

    /** Немедленная перерисовка виджета (данные уже в базе). */
    fun refreshWidget() = viewModelScope.launch {
        WidgetRefresher.refreshNow(getApplication())
    }

    /** Идёт быстрое обновление расписания (кнопка ⟳ / настройки). */
    val refreshing = MutableStateFlow(false)

    /** Сообщение-результат (для тоста). */
    val refreshMessage = MutableStateFlow<String?>(null)

    /** Быстрое обновление «Моя Школа» в один тап: без входа и подтверждений. */
    fun quickRefresh() = viewModelScope.launch {
        if (refreshing.value) return@launch
        refreshing.value = true
        refreshMessage.value = try {
            val n = QuickSync.refreshAndReplace(getApplication())
            // учителя догружаем фоном: сначала сегодня, потом последующие дни
            launch {
                try {
                    QuickSync.enrichTeachers(getApplication())
                } catch (_: Exception) {
                    // фоновая догрузка тихая — основной результат уже показан
                }
            }
            "Обновлено: $n уроков · учителя догружаются"
        } catch (e: MySchoolException) {
            when (e.httpCode) {
                401 -> "Вход истёк — открой «Импорт» и перелогинься один раз"
                in 500..599 -> "«Моя Школа» недоступна (HTTP ${e.httpCode}) — попробуй позже"
                else -> "«Моя Школа»: HTTP ${e.httpCode}"
            }
        } catch (e: Exception) {
            e.message?.take(160) ?: "Не удалось обновить"
        }
        refreshing.value = false
    }

    fun clearRefreshMessage() {
        refreshMessage.value = null
    }
}
