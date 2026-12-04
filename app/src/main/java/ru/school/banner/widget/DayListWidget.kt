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
import ru.school.banner.ui.MainActivity
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Второй виджет — «карточка дня»: список всех уроков на сегодня,
 * идущий выделен белой рамкой. Чёрно-белый, как баннер.
 */
class DayListWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            DpSize(220.dp, 200.dp),
            DpSize(320.dp, 320.dp),
        ),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val dao = (context.applicationContext as BannerApp).db.lessonDao()
        val lessons = dao.getAll()

        provideContent {
            DayRoot(lessons)
        }
    }

    @Composable
    private fun DayRoot(all: List<Lesson>) {
        val today = LocalDate.now()
        val todayLessons = all
            .filter { it.weekday == today.dayOfWeek.value }
            .filter { NextLessonCalculator.parse(it.start) != null && NextLessonCalculator.parse(it.end) != null }
            .sortedBy { NextLessonCalculator.parse(it.start) }
            .distinctBy { listOf(it.subject, it.start) }
            .take(12)

        val nowT = LocalDateTime.now().toLocalTime()
        val dayTitle = when (today.dayOfWeek.value) {
            1 -> "Понедельник"; 2 -> "Вторник"; 3 -> "Среда"
            4 -> "Четверг"; 5 -> "Пятница"; 6 -> "Суббота"; else -> "Воскресенье"
        }
        val dateLine = today.format(DateTimeFormatter.ofPattern("dd.MM"))

        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(ColorProvider(C.bg))
                .cornerRadius(16.dp)
                .clickable(actionStartActivity<MainActivity>()),
        ) {
            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .padding(12.dp),
            ) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = dayTitle.uppercase(),
                        style = TextStyle(
                            color = ColorProvider(C.main),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    Text(
                        text = dateLine,
                        style = TextStyle(color = ColorProvider(C.dim), fontSize = 12.sp),
                    )
                }
                Spacer(GlanceModifier.height(8.dp))
                if (todayLessons.isEmpty()) {
                    Text(
                        text = if (today.dayOfWeek.value in 1..5)
                            "На сегодня уроков нет"
                        else
                            "Выходной — уроков нет",
                        style = TextStyle(color = ColorProvider(C.dim), fontSize = 12.sp),
                    )
                }
                todayLessons.forEach { lesson ->
                    Row(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                    ) {
                        Text(
                            text = "${lesson.start}–${lesson.end}",
                            style = TextStyle(
                                color = ColorProvider(lessonStateColor(lesson, nowT, isTime = true)),
                                fontSize = 10.sp,
                            ),
                            modifier = GlanceModifier.width(72.dp),
                        )
                        Text(
                            text = lesson.subject +
                                (if (lesson.note != null) " *замена" else ""),
                            style = TextStyle(
                                color = ColorProvider(lessonStateColor(lesson, nowT, isTime = false)),
                                fontSize = 12.sp,
                                fontWeight = if (isNow(lesson, nowT)) FontWeight.Bold else FontWeight.Normal,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }

    private fun isNow(lesson: Lesson, nowT: LocalTime): Boolean {
        val s = NextLessonCalculator.parse(lesson.start) ?: return false
        val e = NextLessonCalculator.parse(lesson.end) ?: return false
        return !nowT.isBefore(s) && nowT.isBefore(e)
    }

    private fun lessonStateColor(lesson: Lesson, nowT: LocalTime, isTime: Boolean): Color {
        val s = NextLessonCalculator.parse(lesson.start) ?: return C.dim
        val e = NextLessonCalculator.parse(lesson.end) ?: return C.dim
        val past = !nowT.isBefore(e)
        val current = !nowT.isBefore(s) && nowT.isBefore(e)
        return when {
            current -> if (isTime) C.dim else C.accent
            past -> C.dim
            else -> C.main
        }
    }

    private object C {
        val bg = Color(0xFF0E0E0E)
        val main = Color(0xFFF5F5F5)
        val dim = Color(0xFF8A8A8A)
        val accent = Color(0xFFFFFFFF)
    }
}
