package ru.school.banner.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import ru.school.banner.data.ApiPrefs
import ru.school.banner.data.Lesson
import ru.school.banner.data.MySchoolApi
import ru.school.banner.data.MySchoolException
import ru.school.banner.logic.MySchoolParser
import ru.school.banner.logic.NextLessonCalculator
import ru.school.banner.logic.ParsedEvent
import ru.school.banner.logic.ParsedProfile
import ru.school.banner.logic.ParsedStudent
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

private val dayNames = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")

/**
 * Экран импорта из «Моя Школа» (вход через Госуслуги в WebView,
 * потом тихий импорт расписания). Чёрно-белый, в общем стиле приложения.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(viewModel: EditorViewModel, onBack: () -> Unit) {
    BackHandler { onBack() }

    var stage by remember { mutableStateOf(0) }
    // 0 приветствие, 1 WebView-вход, 2 выбор ребёнка, 3 предпросмотр
    var token by remember { mutableStateOf<String?>(null) }
    var profile by remember { mutableStateOf<ParsedProfile?>(null) }
    var lessons by remember { mutableStateOf<List<Lesson>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var rawJson by remember { mutableStateOf<String?>(null) }
    var showRaw by remember { mutableStateOf(false) }
    var clearExisting by remember { mutableStateOf(true) }
    var manualToken by remember { mutableStateOf("") }
    var manualHost by remember { mutableStateOf("") }
    var debugNote by remember { mutableStateOf<String?>(null) }
    var enrichInfo by remember { mutableStateOf<String?>(null) }
    var chosenStudent by remember { mutableStateOf<ParsedStudent?>(null) }
    var chosenProfileId by remember { mutableStateOf<Long?>(null) }
    var chosenRole by remember { mutableStateOf<String?>(null) }
    // Чистый вход: куки очищены, токен ловим только по новой кук-строке (не из localStorage)
    var freshStart by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    fun showError(e: Throwable) {
        error = when (e) {
            is MySchoolException ->
                if (e.httpCode == 401 || e.httpCode == 403) {
                    "Сервер отклонил токен (HTTP ${e.httpCode}). Либо вход истёк, либо адрес API не совпадает с твоим регионом — проверь Настройки → «Адреса платформы». Ниже — «Войти заново (очистить вход)»."
                } else e.message
            else -> e.message
        }
        val b = (e as? MySchoolException)?.body
        if (b != null) rawJson = b
    }

    /** Загружает профиль (children) по токену. */
    suspend fun loadProfile(tok: String) {
        loading = true
        try {
            val api = MySchoolApi(tok, ApiPrefs.webBase(context), ApiPrefs.apiBase(context))
            val webCookies = CookieManager.getInstance().getCookie(ApiPrefs.webBase(context))
                ?.takeIf { MySchoolApi.tokenFromCookie(it) != null }
            val apiCookies = CookieManager.getInstance().getCookie(ApiPrefs.apiBase(context))
                ?.takeIf { MySchoolApi.tokenFromCookie(it) != null }
            val raw: Any = try {
                api.profile(webCookies).also { debugNote = "профиль: web" }
            } catch (e: MySchoolException) {
                api.profileMobile(apiCookies).also { debugNote = "профиль: mobile (${e.httpCode})" }
            }
            rawJson = raw.toString().take(4000)
            val parsed = MySchoolParser.parseProfile(raw)
            if (parsed.students.isEmpty()) {
                error = "В профиле не найдено ни одного ученика. Смотри сырой ответ ниже."
            } else {
                var students = parsed.students
                if (students.all { s -> s.personId.isNullOrBlank() }) {
                    try {
                        val alt = MySchoolParser.parseChildrens(api.childrens(webCookies))
                        if (alt.isNotEmpty()) {
                            students = if (alt.size == students.size) {
                                students.mapIndexed { i, s -> s.copy(personId = alt[i].personId) }
                            } else {
                                alt
                            }
                            debugNote = (debugNote ?: "") + "; UUID — из childrens"
                        }
                    } catch (e: Exception) {
                        debugNote = (debugNote ?: "") + "; childrens: ${e.message?.take(120)}"
                    }
                }
                profile = ParsedProfile(parsed.profileId, students, parsed.role)
            }
        } catch (e: Exception) {
            showError(e)
        } finally {
            loading = false
        }
    }

    /** Загружает расписание: уроки из eventcalendar-events; запасной путь — periods_schedules. */
    suspend fun loadTimetable(tok: String, student: ParsedStudent, profileId: Long?, role: String?): List<Lesson> {
        val api = MySchoolApi(tok, ApiPrefs.webBase(context), ApiPrefs.apiBase(context))
        val monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val from = monday.minusDays(7)
        val to = monday.plusDays(21)
        val webCookies = CookieManager.getInstance().getCookie(ApiPrefs.webBase(context))
            ?.takeIf { MySchoolApi.tokenFromCookie(it) != null }
        val apiCookies = CookieManager.getInstance().getCookie(ApiPrefs.apiBase(context))
            ?.takeIf { MySchoolApi.tokenFromCookie(it) != null }

        val notes = StringBuilder()
        val root: Any = if (!student.personId.isNullOrBlank()) {
            try {
                api.events(student.personId!!, role, from, to, webCookies).also { notes.append("путь: events ✓ ") }
            } catch (e: Exception) {
                notes.append("путь: events сбой (${e.message?.take(80)}) → periods_schedules ")
                api.periodsSchedules(student.userId, profileId, from, to, apiCookies)
            }
        } else {
            notes.append("путь: UUID не найден → periods_schedules ")
            api.periodsSchedules(student.userId, profileId, from, to, apiCookies)
        }
        rawJson = root.toString().take(9000)
        notes.append("ответ: ").append(
            when (root) {
                is JSONObject -> "total_count=${root.opt("total_count")}, длина response=${root.optJSONArray("response")?.length()}"
                is JSONArray -> "массив длиной ${root.length()}"
                else -> "неизвестный тип"
            },
        ).append(' ')

        val events = MySchoolParser.parseEvents(root)
            .filter { it.lesson.weekday <= 5 }
        if (events.isEmpty()) {
            throw IllegalStateException("Расписание на $from…$to не вернуло событий. ${notes}Смотри сырой ответ ниже.")
        }

        val best = LinkedHashMap<String, Lesson>()
        val lessonIds = LinkedHashMap<String, Long>()
        val lessonTypes = LinkedHashMap<String, String?>()
        val roomCounts = LinkedHashMap<String, LinkedHashMap<String, Int>>()
        val replacedAny = LinkedHashMap<String, Boolean>()
        val templates = LinkedHashMap<String, ParsedEvent>()
        for (e in events) {
            val key = listOf(e.lesson.weekday, e.lesson.subject, e.lesson.start).joinToString("|")
            val cur = templates[key]
            if (cur == null || MySchoolParser.isNewerEvent(e, cur, LocalDate.now())) templates[key] = e
            if (e.replaced && e.date in monday..monday.plusDays(6)) replacedAny[key] = true
            e.lesson.room.takeIf { it.isNotBlank() }?.let { room ->
                roomCounts.getOrPut(key) { LinkedHashMap() }.merge(room, 1, Int::plus)
            }
        }
        for ((key, e) in templates) {
            best[key] = e.lesson
            e.eventId?.let { id ->
                lessonIds[key] = id
                lessonTypes[key] = e.source
            }
        }

        // дотягиваем учителя (мягко: сбой не мешает импорту)
        val enriched = best.toMutableMap()
        val enrichedKeys = lessonIds.entries.take(80).map { it.key }
        var okCount = 0
        var failCount = 0
        var firstFail: String? = null
        var firstSample: String? = null
        for (key in enrichedKeys) {
            val eventId = lessonIds.getValue(key)
            val type = lessonTypes[key] ?: "PLAN"
            val itemUrl = api.lessonItemUrl(eventId, student.userId, type)
            val variants: List<Triple<String, Long?, String?>> = listOf(
                Triple(itemUrl, profileId, apiCookies),
                Triple(itemUrl, null, apiCookies),
                Triple(api.lessonItemUrl(eventId, profileId ?: student.userId, type), profileId, apiCookies),
                Triple(itemUrl, profileId, webCookies),
            )
            var raw: Any? = null
            var failDesc: String? = null
            for ((url, pid, cookies) in variants) {
                try {
                    raw = api.rawGet(url, pid, null, cookies)
                    break
                } catch (e: MySchoolException) {
                    failDesc = "HTTP ${e.httpCode}: ${e.body.take(250)}"
                } catch (e: Exception) {
                    failDesc = e.message ?: e.javaClass.simpleName
                }
            }
            if (raw == null) {
                failCount++
                if (firstFail == null) firstFail = failDesc
                continue
            }
            if (firstSample == null) firstSample = raw.toString().take(3000)
            val detail = MySchoolParser.parseLessonItem(raw) ?: continue
            val existing = enriched[key] ?: continue
            enriched[key] = existing.copy(
                teacher = detail.teacher ?: existing.teacher,
                room = existing.room.ifBlank { detail.room },
            )
            okCount++
        }
        if (failCount > 0 || okCount == 0) {
            enrichInfo = "учителя: ok=$okCount, fail=$failCount; ${firstFail ?: "ответ без известных полей"}"
            rawJson = (firstFail?.let { "ОШИБКА: $it\n\n" } ?: "") +
                (firstSample?.let { "ПРИМЕР ОТВЕТА:\n$it" } ?: "ответов нет")
        }

        // кабинеты, чередующиеся по неделям, склеиваем; пустой — подставляем известный
        for (key in best.keys) {
            val lesson = enriched[key] ?: continue
            val counts = roomCounts[key]
            val joined = counts?.entries
                ?.sortedByDescending { it.value }
                ?.joinToString(" / ") { it.key }
                ?.takeIf { it.isNotBlank() }
            when {
                joined != null && counts.size > 1 ->
                    enriched[key] = lesson.copy(room = joined)
                lesson.room.isBlank() -> {
                    val single = counts?.keys?.firstOrNull()
                    if (single != null) enriched[key] = lesson.copy(room = single)
                }
            }
        }

        for ((key, _) in replacedAny) {
            val existing = enriched[key] ?: continue
            if (existing.note.isNullOrBlank()) {
                enriched[key] = existing.copy(note = "Замена учителя")
            }
        }

        return enriched.values.toList().sortedBy {
            it.weekday * 10_000 + (NextLessonCalculator.parse(it.start)?.toSecondOfDay() ?: 0)
        }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Импорт из «Моя Школа»") }) }) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ---------------- 0: начало ----------------
            if (stage == 0) {
                Text("Как войти:", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "1. Откроется встроенный браузер на " + ApiPrefs.loginUrl(context) + "\n" +
                        "2. Войди через Госуслуги как обычно — капча и СМС обрабатывает сам сайт.\n" +
                        "3. После входа приложение тихо возьмёт куку aupdtoken — это и есть доступ к API.\n" +
                        "4. Токен хранится только в этом приложении (в куксах WebView).",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(modifier = Modifier.fillMaxWidth(), onClick = { freshStart = false; stage = 1 }) {
                    Text("Войти в «Моя Школа»")
                }
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        // Чистим старую/протухшую куку, чтобы повторный вход начался чисто
                        ApiPrefs.clearAuthCookies(context)
                        error = null
                        profile = null
                        token = null
                        freshStart = true
                        stage = 1
                    },
                ) { Text("Очистить сохранённый вход и перелогиниться") }
                Text(
                    "…или вставь токен ИЗ ПРИЛОЖЕНИЯ «Моя Школа» (без сайта):\n" +
                        "1) Открой HTTP Canary, запусти перехват\n" +
                        "2) В приложении «Моя Школа» открой Расписание (оно подгрузится)\n" +
                        "3) В Canary найди запросы этого приложения: скопируй адрес (https://api.…) и токен из заголовка Authorization (после «Bearer »)\n" +
                        "4) Вставь сюда оба значения — виджет будет брать данные из того же места, что и приложение.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = manualHost,
                    onValueChange = { manualHost = it },
                    label = { Text("Адрес API приложения (например, https://api.myschool.mosreg.ru)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = manualToken,
                    onValueChange = { manualToken = it },
                    label = { Text("Токен (строка из заголовка Authorization / кука aupdtoken)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val tok = manualToken.trim()
                        if (tok.length < 20) {
                            error = "Это не похоже на токен"
                        } else {
                            manualHost.trim().takeIf { it.isNotBlank() }?.let { ApiPrefs.setHosts(context, it) }
                            ApiPrefs.saveManualToken(context, tok)
                            token = tok
                            scope.launch { loadProfile(tok) }
                            stage = 2
                        }
                    },
                ) { Text("Использовать токен вручную") }
                OutlinedButton(onClick = { onBack() }) { Text("К расписанию") }
            }

            // ---------------- 1: WebView-вход ----------------
            if (stage == 1) {
                WebViewAuth(
                    context = context,
                    onToken = { tok ->
                        token = tok
                        stage = 2
                        scope.launch { loadProfile(tok) }
                    },
                    onCancel = { stage = 0 },
                    freshStart = freshStart,
                )
            }

            // ---------------- 2: выбор ребёнка ----------------
            if (stage == 2) {
                if (loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Загружаю профиль...")
                }
                profile?.let { pr ->
                    Text("Чьё расписание загрузить?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    pr.students.forEach { st ->
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                                scope.launch {
                                    chosenStudent = st
                                    chosenProfileId = pr.profileId
                                    chosenRole = pr.role
                                    loading = true
                                    error = null
                                    try {
                                        // Токен в памяти мог потеряться (выход из приложения),
                                        // но куки переживают перезапуск — восстанавливаем из них
                                        // (или из вручную введённого токена).
                                        val activeTok = token
                                            ?: pollForToken(ApiPrefs.cookieDomains(context))
                                            ?: ApiPrefs.manualToken(context)
                                        if (activeTok == null) {
                                            error = "Токен потерян. Ниже — «Войти заново (очистить вход)»."
                                            return@launch
                                        }
                                        token = activeTok
                                        val result = loadTimetable(activeTok, st, pr.profileId, pr.role)
                                        if (result.isEmpty()) {
                                            error = "Расписание пустое — смотри сырой ответ ниже."
                                        } else {
                                            lessons = result
                                            stage = 3
                                        }
                                    } catch (e: Exception) {
                                        showError(e)
                                    } finally {
                                        loading = false
                                    }
                                }
                            }) {
                                Column {
                                    Text(st.label, fontWeight = FontWeight.SemiBold)
                                    st.className?.let { cls ->
                                        Text(cls, style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (st.personId.isNullOrBlank()) {
                                        Text("Без UUID — попробует запасной путь", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
                debugNote?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (!loading && rawJson != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { showRaw = !showRaw }) {
                            Text(if (showRaw) "Скрыть сырой ответ" else "Показать сырой ответ")
                        }
                        if (showRaw) {
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(rawJson.orEmpty()))
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Сырой ответ", rawJson.orEmpty()))
                                Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
                            }) { Text("Копировать") }
                        }
                    }
                    if (showRaw) {
                        SelectionContainer {
                            Text(
                                rawJson.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier
                                    .heightIn(max = 260.dp)
                                    .verticalScroll(rememberScrollState()),
                            )
                        }
                    }
                }
                TextButton(onClick = {
                    ApiPrefs.clearAuthCookies(context)
                    ApiPrefs.clearManualToken(context)
                    stage = 0; profile = null; error = null; token = null
                }) { Text("Другой аккаунт") }
            }

            // ---------------- 3: предпросмотр ----------------
            if (stage == 3) {
                Text("Найдено уроков: ${lessons.size}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                enrichInfo?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "Список «сложен» из 4 недель реального расписания без дублей; учителя подтянуты по каждому уроку.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = clearExisting, onCheckedChange = { clearExisting = it })
                    Text("Очистить текущее расписание перед импортом")
                }
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(lessons) { l ->
                        Text(
                            "${dayNames.getOrElse(l.weekday - 1) { "?" }} ${l.start}–${l.end}  ${l.subject}" +
                                (if (l.room.isNotBlank()) " · каб. ${l.room}" else "") +
                                (l.teacher?.let { " · $it" } ?: "") +
                                (l.note?.let { "  *замена" } ?: ""),
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { stage = 2 }) { Text("Назад") }
                    Button(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            // Сохраняем аккаунт для автообновления замен и QuickSync
                            ApiPrefs.saveAccount(context, chosenStudent, chosenProfileId, chosenRole)
                            viewModel.importLessons(lessons, clearExisting)
                            onBack()
                        },
                    ) { Text("Добавить в расписание") }
                }
            }

            // ---------------- ошибка ----------------
            error?.let { msg ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        SelectionContainer {
                            Text(
                                "⚠️ $msg",
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(msg))
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Ошибка импорта", msg))
                            Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
                        }) { Text("Копировать ошибку") }
                        Button(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                // Ключевой выход из цикла: чистим старую куку и открываем чистый вход
                                ApiPrefs.clearAuthCookies(context)
                                error = null
                                profile = null
                                token = null
                                freshStart = true
                                stage = 1
                            },
                        ) { Text("Войти заново (очистить вход)") }
                    }
                }
            }
        }
    }
}

/**
 * Экран входа: WebView на личном кабинете «Моя Школа», после входа ловим
 * куку aupdtoken и возвращаем её. Куки опрашиваем каждую секунду
 * (сайт — SPA, токен может появиться позже загрузки страницы).
 */
@Composable
private fun WebViewAuth(context: Context, onToken: (String) -> Unit, onCancel: () -> Unit, freshStart: Boolean) {
    BackHandler { onCancel() }
    var finishedCapture by remember { mutableStateOf(false) }
    var webRef by remember { mutableStateOf<WebView?>(null) }
    val scope = rememberCoroutineScope()
    val domains = remember { ApiPrefs.cookieDomains(context) }

    Column {
        Box(Modifier.fillMaxWidth()) {
            TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.CenterStart)) { Text("← Назад") }
            Text(
                "Вход в «Моя Школа»",
                modifier = Modifier.align(Alignment.Center),
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            if (freshStart) {
                "Сохранённый вход очищен. Пройди вход через Госуслуги до конца — новую куку подхватим автоматически."
            } else {
                "После входа через Госуслуги токен подхватится автоматически; дальше — просто «Готово» не нажимай, всё само."
            },
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        // Опрос: куки каждую секунду. Из localStorage страницы добиваем токен
        // только в обычном режиме — после очистки хранилище может хранить старое значение.
        LaunchedEffect(Unit, freshStart) {
            var tick = 0
            while (isActive && !finishedCapture) {
                kotlinx.coroutines.delay(1_000L)
                tick++
                var tok = pollForToken(domains)
                if (tok == null && !freshStart && tick % 2 == 0) {
                    tok = firstTokenCandidate(runHarvest(webRef))
                }
                if (tok != null) {
                    finishedCapture = true
                    onToken(tok)
                }
            }
        }

        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.userAgentString =
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        private fun checkCookies() {
                            if (finishedCapture) return
                            val tok = pollForToken(domains)
                            if (tok != null) {
                                finishedCapture = true
                                onToken(tok)
                            }
                        }

                        override fun onPageFinished(view: WebView, url: String) = checkCookies()
                        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) = checkCookies()
                    }
                    loadUrl(ApiPrefs.loginUrl(ctx))
                }.also { webRef = it }
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )
    }
}

/** Ищет aupdtoken среди кук всех доменов; null — если нет. */
private fun pollForToken(domains: List<String>): String? {
    val cm = CookieManager.getInstance()
    for (url in domains) {
        val tok = MySchoolApi.tokenFromCookie(cm.getCookie(url))
        if (tok != null) return tok
    }
    return null
}

/** JS: собирает localStorage/sessionStorage и текущий адрес страницы. */
private const val HARVEST_JS =
    "(function(){var ls={},ss={};for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);ls[k]=(localStorage.getItem(k)||'').slice(0,3000);}" +
        "for(var j=0;j<sessionStorage.length;j++){var k2=sessionStorage.key(j);ss[k2]=sessionStorage.getItem(k2)||'';}" +
        "return JSON.stringify({href:location.href,cookie:document.cookie,ls:ls,ss:ss});})()"

@Suppress("UNCHECKED_CAST")
private fun parseHarvest(raw: String?): JSONObject? = runCatching {
    JSONTokener(raw ?: "").nextValue().let { v ->
        when (v) {
            is String -> JSONObject(v)
            is JSONObject -> v
            else -> null
        }
    }
}.getOrNull()

/** Читает JS-хранилища открытой страницы (suspend — ждёт ответ WebView). */
private suspend fun runHarvest(web: WebView?): JSONObject? = suspendCancellableCoroutine { cont ->
    if (web == null) {
        cont.resumeWith(Result.success(null))
        return@suspendCancellableCoroutine
    }
    web.post {
        web.evaluateJavascript(HARVEST_JS) { raw ->
            cont.resumeWith(Result.success(parseHarvest(raw as? String)))
        }
    }
}

private fun storeToPairs(store: JSONObject): List<Pair<String, String>> {
    val out = mutableListOf<Pair<String, String>>()
    val keys = store.keys()
    while (keys.hasNext()) {
        val k = keys.next()
        out += k to store.optString(k)
    }
    return out
}

/** Первый похожий на токен кандидат из localStorage/sessionStorage. */
private fun firstTokenCandidate(obj: JSONObject?): String? {
    if (obj == null) return null
    val stores = listOfNotNull(obj.optJSONObject("ls"), obj.optJSONObject("ss"))
    for (store in stores) {
        val pairs = storeToPairs(store)
        // JWT начинается с «eyJ» (base64 от «{"») и содержит точки
        for ((_, v) in pairs) {
            if (v.length > 40 && v.startsWith("eyJ") && v.count { it == '.' } >= 2) return v
        }
        // иначе — любое значение >30 символов у ключа со словом «token»
        for ((k, v) in pairs) {
            if (v.length > 30 && k.lowercase().contains("token")) return v
        }
    }
    return null
}
