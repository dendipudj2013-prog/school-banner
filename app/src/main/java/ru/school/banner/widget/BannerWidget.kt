package ru.school.banner.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import ru.school.banner.BannerApp
import ru.school.banner.data.Lesson
import ru.school.banner.logic.NextLessonCalculator
import ru.school.banner.logic.ScheduleState
import ru.school.banner.ui.MainActivity
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Баннер расписания на домашнем экране: тонкая чёрная полоса (или карточка),
 * где видно текущее состояние — какой урок идёт, через сколько начнётся
 * следующий, или «на сегодня всё». Чисто чёрно-белый, без цветовых шумов.
 */
class BannerWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            DpSize(180.dp, 60.dp),
            DpSize(280.dp, 70.dp),
            DpSize(320.dp, 180.dp),
        ),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val dao = (context.applicationContext as BannerApp).db.lessonDao()
        val lessons = dao.getAll()
        val now = LocalDateTime.now()
        val state = NextLessonCalculator.compute(lessons, now.toLocalDate(), now.toLocalTime())

        provideContent {
            WidgetRoot(state, lessons)
        }
    }

    @Composable
    private fun WidgetRoot(state: ScheduleState, allLessons: List<Lesson>) {
        val isWide = LocalSize.current.width >= 240.dp
        val isTall = LocalSize.current.height >= 150.dp

        val ui = when (state) {
            is ScheduleState.BeforeLessons -> WidgetUi(
                status = "через ${state.minutesUntil} мин",
                headline = state.next.subject,
                detail = describe(state.next),
            )
            is ScheduleState.DuringLesson -> WidgetUi(
                status = if (state.minutesToEnd <= 1) "скоро звонок" else "идёт · до конца ${state.minutesToEnd} мин",
                headline = state.current.subject,
                detail = describe(state.current) +
                    (state.next?.let {
                        val room = if (it.room.isBlank()) "" else " в ${it.room}"
                        " · далее: ${it.subject}$room"
                    } ?: ""),
                progress = state.current.progressAt(LocalDateTime.now().toLocalTime()),
            )
            is ScheduleState.DuringBreak -> WidgetUi(
                status = "перемена · осталось ${state.minutesUntil} мин",
                headline = state.next.subject,
                detail = describe(state.next),
            )
            is ScheduleState.AfterLessons -> WidgetUi(
                status = "на сегодня всё",
                headline = "Уроки закончились",
                detail = "Хорошего вечера",
            )
            ScheduleState.NothingPlanned -> WidgetUi(
                status = "нет данных",
                headline = "Расписание пусто",
                detail = "Открой приложение → Импорт",
            )
        }

        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(ColorProvider(C.bg))
                .cornerRadius(16.dp)
                .clickable(actionStartActivity<MainActivity>()),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .padding(10.dp),
            ) {
                Text(
                    text = ui.status.uppercase(),
                    style = TextStyle(
                        color = ColorProvider(C.dim),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.height(2.dp))
                Text(
                    text = ui.headline,
                    style = TextStyle(
                        color = ColorProvider(C.main),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                if (isWide) {
                    Spacer(GlanceModifier.height(1.dp))
                    Text(
                        text = ui.detail,
                        style = TextStyle(
                            color = ColorProvider(C.dim),
                            fontSize = 11.sp,
                        ),
                        maxLines = 1,
                    )
                }
                if (ui.progress != null) {
                    Spacer(GlanceModifier.height(4.dp))
                    LessonProgress(ui.progress)
                }
                if (isTall) {
                    Spacer(GlanceModifier.height(8.dp))
                    TodayList(allLessons)
                }
            }
        }
    }

    @Composable
    private fun TodayList(lessons: List<Lesson>) {
        val todayLessons = lessons
            .filter { it.weekday == LocalDate.now().dayOfWeek.value }
            .filter { NextLessonCalculator.parse(it.start) != null && NextLessonCalculator.parse(it.end) != null }
        if (todayLessons.isEmpty()) return

        val nowT = LocalDateTime.now().toLocalTime()
        Column(modifier = GlanceModifier.fillMaxWidth()) {
            todayLessons
                .sortedBy { NextLessonCalculator.parse(it.start) }
                .distinctBy { listOf(it.subject, it.start) }
                .take(8)
                .forEach { lesson ->
                    DayRow(lesson, nowT)
                }
        }
    }

    @Composable
    private fun DayRow(lesson: Lesson, nowT: LocalTime) {
        val startT = NextLessonCalculator.parse(lesson.start)!!
        val endT = NextLessonCalculator.parse(lesson.end)!!
        val isCurrent = !nowT.isBefore(startT) && nowT.isBefore(endT)
        val isPast = !nowT.isBefore(endT)

        val timeColor = if (isPast) C.dim else C.main
        val subjectColor = if (isPast) C.dim else C.main
        val roomColor = if (isPast) C.dim else C.accent

        val row: @Composable () -> Unit = {
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp)
                    .padding(vertical = 2.dp),
            ) {
                Text(
                    text = "${lesson.start}–${lesson.end}",
                    style = TextStyle(color = ColorProvider(timeColor), fontSize = 10.sp),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.width(6.dp))
                Text(
                    text = lesson.subject + (if (lesson.note != null) " *замена" else ""),
                    style = TextStyle(
                        color = ColorProvider(subjectColor),
                        fontSize = 10.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                    ),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.width(6.dp))
                Text(
                    text = lesson.room,
                    style = TextStyle(color = ColorProvider(roomColor), fontSize = 10.sp),
                    maxLines = 1,
                )
            }
        }

        if (isCurrent) {
            // «обводка» идущего урока — белая рамка на чёрном
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .padding(vertical = 1.dp)
                    .background(ColorProvider(C.accent))
                    .cornerRadius(8.dp),
            ) {
                Box(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .padding(2.dp)
                        .background(ColorProvider(C.bg))
                        .cornerRadius(6.dp),
                ) {
                    row()
                }
            }
        } else {
            row()
        }
    }

    @Composable
    private fun LessonProgress(fraction: Float) {
        // Glance не умеет fillMaxWidth(доля) — ширину считаем сами (паддинг 10dp с боков)
        val barWidth = LocalSize.current.width - 20.dp
        Box(
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(3.dp)
                .background(ColorProvider(C.track)),
        ) {
            Box(
                modifier = GlanceModifier
                    .width(barWidth * fraction)
                    .height(3.dp)
                    .background(ColorProvider(C.accent)),
            ) {}
        }
    }

    private fun describe(lesson: Lesson): String =
        "Каб. ${lesson.room}" +
            (lesson.floor?.let { " · $it этаж" } ?: "") +
            (lesson.teacher?.let { " · $it" } ?: "") +
            (lesson.note?.let { " · *замена" } ?: "")

    private fun Lesson.progressAt(now: LocalTime): Float? {
        val s = NextLessonCalculator.parse(start) ?: return null
        val e = NextLessonCalculator.parse(end) ?: return null
        val total = Duration.between(s, e).seconds
        if (total <= 0) return null
        val passed = Duration.between(s, now).seconds
        return (passed.toDouble() / total).coerceIn(0.05, 1.0).toFloat()
    }

    private data class WidgetUi(
        val status: String,
        val headline: String,
        val detail: String,
        val progress: Float? = null,
    )

    /** Чёрно-белая палитра. */
    private object C {
        val bg = Color(0xFF0E0E0E)
        val main = Color(0xFFF5F5F5)
        val dim = Color(0xFF8A8A8A)
        val accent = Color(0xFFFFFFFF)
        val track = Color(0xFF2E2E2E)
    }
}
