package ru.school.banner.logic

import android.content.Context
import android.webkit.CookieManager
import ru.school.banner.BannerApp
import ru.school.banner.data.Lesson
import ru.school.banner.data.MySchoolApi
import ru.school.banner.data.MySchoolException
import ru.school.banner.data.ApiPrefs
import ru.school.banner.widget.WidgetRefresher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.atomic.AtomicInteger

/**
 * Быстрое обновление «в один тап» и фоном, без повторного входа.
 *
 * Ход 1 (быстро, ~1–2 сек): один запрос событий за окно Пн−7 … Пн+21,
 * те же правила, что у импорта — без субботы, склейка чередующихся
 * кабинетов, пометки замен; расписание молча заменяется целиком.
 * Учителя и собственные заметки переживают обновление.
 *
 * Ход 2 (фоном): дотягиваем учителя свежими запросами в порядке дней
 * «сегодня → завтра → …». Рабочий вариант запроса запоминается в ApiPrefs.
 */
object QuickSync {

    private data class Session(
        val api: MySchoolApi,
        val apiCookies: String?,
        val webCookies: String?,
        val account: ApiPrefs.SavedAccount,
    )

    /** Авторизация из сохранённого аккаунта: куки WebView или вручную введённый токен. */
    private suspend fun auth(context: Context): Session {
        val app = context.applicationContext as BannerApp
        val account = ApiPrefs.loadAccount(app)
            ?: throw IllegalStateException(
                "Сначала один раз открой «Импорт» и войди — потом расписание обновляется само",
            )
        // Куки считаем только свежие (с валидным токеном), иначе старый aupdtoken
        // в заголовке Cookie может перебить свежий токен из Authorization.
        val webCookies = withContext(Dispatchers.Main) {
            CookieManager.getInstance().getCookie(ApiPrefs.webBase(app))
                ?.takeIf { MySchoolApi.tokenFromCookie(it) != null }
        }
        val apiCookies = withContext(Dispatchers.Main) {
            CookieManager.getInstance().getCookie(ApiPrefs.apiBase(app))
                ?.takeIf { MySchoolApi.tokenFromCookie(it) != null }
        }
        val token = MySchoolApi.tokenFromCookie(webCookies)
            ?: MySchoolApi.tokenFromCookie(apiCookies)
            ?: ApiPrefs.manualToken(app)
            ?: throw MySchoolException(
                401,
                "Вход в «Моя Школа» истёк — открой «Импорт» и перелогинься один раз",
            )
        return Session(
            MySchoolApi(token, ApiPrefs.webBase(app), ApiPrefs.apiBase(app)),
            apiCookies,
            webCookies,
            account,
        )
    }

    private fun window(): Pair<LocalDate, LocalDate> {
        val monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return monday.minusDays(7) to monday.plusDays(21)
    }

    /** События за окно (один запрос), суббота выкинута. */
    private suspend fun fetchEvents(s: Session): List<ParsedEvent> {
        val (from, to) = window()
        val root = s.api.events(s.account.personId, s.account.role, from, to, s.webCookies)
        val events = MySchoolParser.parseEvents(root).filter { it.lesson.weekday <= 5 }
        if (events.isEmpty()) throw IllegalStateException("Сервер не вернул событий на $from…$to")
        return events
    }

    /**
     * Ход 1: заменяет расписание сеткой недели (без учителей — но старые
     * учителя переносятся по ключу день+предмет+время, как и свои заметки).
     * Возвращает число уроков.
     */
    suspend fun refreshAndReplace(context: Context): Int {
        val app = context.applicationContext as BannerApp
        val s = auth(context)
        val dao = app.db.lessonDao()
        val old = dao.getAll()

        val oldNotes = old
            .filter { !it.note.isNullOrBlank() && it.note != "Замена учителя" }
            .associateBy({ key(it) }) { it.note!! }
        val oldTeachers = old
            .filter { !it.teacher.isNullOrBlank() }
            .associateBy({ key(it) }) { it.teacher!! }

        val events = fetchEvents(s)
        val today = LocalDate.now()

        val best = LinkedHashMap<String, Lesson>()
        val roomCounts = LinkedHashMap<String, LinkedHashMap<String, Int>>()
        val replacedAny = LinkedHashMap<String, Boolean>()
        // замены считаем только по текущей неделе (Пн…Вс): иначе замена из
        // прошлой/будущей недели «прилипает» к такому же уроку на весь месяц
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekEnd = monday.plusDays(6)
        val templates = LinkedHashMap<String, ParsedEvent>()
        for (e in events) {
            val key = key(e.lesson)
            val cur = templates[key]
            if (cur == null || MySchoolParser.isNewerEvent(e, cur, today)) templates[key] = e
            e.lesson.room.takeIf { it.isNotBlank() }?.let { room ->
                roomCounts.getOrPut(key) { LinkedHashMap() }.merge(room, 1, Int::plus)
            }
            if (e.replaced && e.date in monday..weekEnd) replacedAny[key] = true
        }
        for ((key, e) in templates) best[key] = e.lesson

        for (key in best.keys) {
            val lesson = best[key] ?: continue
            val counts = roomCounts[key]
            val joined = counts?.entries
                ?.sortedByDescending { it.value }
                ?.joinToString(" / ") { it.key }
                ?.takeIf { it.isNotBlank() }
            when {
                joined != null && counts.size > 1 ->
                    best[key] = lesson.copy(room = joined)
                lesson.room.isBlank() -> {
                    val single = counts?.keys?.firstOrNull()
                    if (single != null) best[key] = lesson.copy(room = single)
                }
            }
        }
        for ((key, _) in replacedAny) {
            val existing = best[key] ?: continue
            if (existing.note.isNullOrBlank()) {
                best[key] = existing.copy(note = "Замена учителя")
            }
        }

        val fresh = best.values.toList()
            .sortedBy { it.weekday * 10_000 + (NextLessonCalculator.parse(it.start)?.toSecondOfDay() ?: 0) }
            .map {
                it.copy(
                    note = it.note ?: oldNotes[key(it)],
                    teacher = it.teacher ?: oldTeachers[key(it)],
                )
            }

        dao.clearAll()
        fresh.forEach { dao.upsert(it) }
        ApiPrefs.markSynced(app)
        WidgetRefresher.refreshNow(app)
        return fresh.size
    }

    /**
     * Ход 2: дотягивает учителя фоновой догрузкой — в порядке дней
     * «сегодня, завтра, …». Параллелизм умеренный (4).
     * Возвращает число обновлённых уроков.
     */
    suspend fun enrichTeachers(context: Context): Int {
        val app = context.applicationContext as BannerApp
        val s = auth(context)
        val dao = app.db.lessonDao()
        val events = fetchEvents(s)

        val today = LocalDate.now()
        val templates = LinkedHashMap<String, ParsedEvent>()
        for (e in events) {
            val key = key(e.lesson)
            val cur = templates[key]
            if (cur == null || MySchoolParser.isNewerEvent(e, cur, today)) templates[key] = e
        }
        val slots = LinkedHashMap<String, Pair<Long, String?>>()
        for ((key, e) in templates) {
            e.eventId?.let { id -> slots[key] = id to e.source }
        }
        if (slots.isEmpty()) return 0

        val todayWd = today.dayOfWeek.value
        // сегодня → завтра → … → позавчера (цикл из 5 дней)
        val dayOrder = (0..4).map { ((todayWd - 1 + it) % 5) + 1 }

        val variantHolder = AtomicInteger(ApiPrefs.loadVariant(app))
        var enrichedCount = 0

        for (wd in dayOrder) {
            val dayLessons = dao.getAll()
                .filter {
                    it.weekday == wd &&
                        NextLessonCalculator.parse(it.start) != null &&
                        NextLessonCalculator.parse(it.end) != null &&
                        slots.containsKey(key(it))
                }
            if (dayLessons.isEmpty()) continue

            val sem = Semaphore(4)
            val results = withContext(Dispatchers.IO) {
                dayLessons.map { lesson ->
                    async {
                        sem.withPermit {
                            enrichOne(s, slots, variantHolder, lesson)
                        }
                    }
                }.awaitAll()
            }

            dayLessons.forEachIndexed { index, oldLesson ->
                (results.getOrNull(index))?.let { fresh ->
                    dao.upsert(fresh)
                    enrichedCount++
                }
            }
            // группа дня готова — виджет показывает учителей сразу
            WidgetRefresher.refreshNow(app)
        }

        variantHolder.get().takeIf { it in 0..3 }?.let {
            ApiPrefs.saveVariant(app, it)
        }
        return enrichedCount
    }

    /** Один урок: 1 запрос по запомненному варианту, при сбое — лестница из 4. */
    private suspend fun enrichOne(
        s: Session,
        slots: Map<String, Pair<Long, String?>>,
        variantHolder: AtomicInteger,
        lesson: Lesson,
    ): Lesson? {
        val (eventId, type) = slots.getValue(key(lesson))
        val urlType = type ?: "PLAN"
        val cached = variantHolder.get()
        val order = buildList {
            if (cached in 0..3) add(cached)
            for (i in 0 until 4) if (i != cached) add(i)
        }
        for (variant in order) {
            val url = variantUrl(variant, s, eventId, urlType)
            try {
                val raw = s.api.rawGet(url.first, url.second, null, url.third)
                val detail = MySchoolParser.parseLessonItem(raw) ?: continue
                // этот вариант рабочий — запоминаем
                variantHolder.set(variant)
                return lesson.copy(
                    teacher = detail.teacher ?: lesson.teacher,
                    room = lesson.room.ifBlank { detail.room },
                )
            } catch (_: Exception) {
                // пробуем следующий вариант
            }
        }
        return null
    }

    private fun variantUrl(
        variant: Int,
        s: Session,
        eventId: Long,
        type: String,
    ): Triple<String, Long?, String> {
        val url = s.api.lessonItemUrl(eventId, s.account.userId, type)
        return when (variant) {
            0 -> Triple(url, s.account.profileId, s.apiCookies ?: "")
            1 -> Triple(url, null, s.apiCookies ?: "")
            2 -> Triple(
                s.api.lessonItemUrl(eventId, s.account.profileId ?: s.account.userId, type),
                s.account.profileId,
                s.apiCookies ?: "",
            )
            else -> Triple(url, s.account.profileId, s.webCookies ?: "")
        }
    }

    private fun key(l: Lesson): String =
        // конец времени не включаем: у «факт»-событий (EC) он иногда на пару
        // минут отличается от планового — иначе один урок раздваивается
        listOf(l.weekday, l.subject, l.start).joinToString("|")
}
