package ru.school.banner.ui

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ru.school.banner.data.ApiPrefs
import ru.school.banner.widget.WidgetRefresher

/**
 * Настройки: адрес платформы «Моя Школа» (регион), обновление расписания
 * в один тап, состояние автообновления. Чёрно-белый стиль.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var webBase by remember { mutableStateOf(ApiPrefs.webBase(context)) }
    var apiBase by remember { mutableStateOf(ApiPrefs.apiBase(context)) }
    var loginUrl by remember { mutableStateOf(ApiPrefs.loginUrl(context)) }
    var cookieDomains by remember { mutableStateOf(ApiPrefs.cookieDomains(context).joinToString("\n")) }
    var saved by remember { mutableStateOf(false) }
    var syncBusy by remember { mutableStateOf(false) }
    var syncMsg by remember { mutableStateOf<String?>(null) }

    var lastText by remember {
        val ts = ApiPrefs.lastSynced(context)
        mutableStateOf(if (ts == 0L) "ещё не обновлялось" else java.text.DateFormat.getDateTimeInstance().format(java.util.Date(ts)))
    }

    LaunchedEffect(syncBusy) {
        if (syncBusy) {
            scope.launch {
                val app = context.applicationContext
                try {
                    val n = ru.school.banner.logic.QuickSync.refreshAndReplace(app)
                    syncMsg = "Обновлено: $n уроков"
                } catch (e: Exception) {
                    syncMsg = e.message?.take(160) ?: "Не удалось обновить"
                } finally {
                    syncBusy = false
                    lastText = if (ApiPrefs.lastSynced(context) > 0)
                        java.text.DateFormat.getDateTimeInstance().format(java.util.Date(ApiPrefs.lastSynced(context)))
                    else "ещё не обновлялось"
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Настройки") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ---------- Обновление ----------
            Card(
                modifier = Modifier.fillMaxWidth(),
                enabled = !syncBusy,
                onClick = { syncBusy = true },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(16.dp),
                ) {
                    Text("Обновить расписание сейчас", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (syncBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(start = 8.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                }
            }
            syncMsg?.let {
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "Последнее обновление: $lastText",
                style = MaterialTheme.typography.bodySmall,
            )

            // ---------- Адреса платформы ----------
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Адреса платформы (твой регион)", fontWeight = FontWeight.SemiBold)
                    Text(
                        "«Моя Школа» деплоится по регионам. Если адреса по умолчанию не работают — " +
                            "запиши сюда те, что у твоей школы (обычно их подскажет школа или приложение).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = webBase,
                        onValueChange = { webBase = it },
                        label = { Text("Web-API (веб)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = apiBase,
                        onValueChange = { apiBase = it },
                        label = { Text("Мобильный API") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = loginUrl,
                        onValueChange = { loginUrl = it },
                        label = { Text("Страница входа (WebView)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = cookieDomains,
                        onValueChange = { cookieDomains = it },
                        label = { Text("Домены кук (по строке на домен; пусто = вывести из адресов)") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(
                        onClick = {
                            ApiPrefs.saveConfig(
                                context,
                                webBase, apiBase, loginUrl,
                                cookieDomains.ifBlank { null },
                            )
                            WidgetRefresher.refreshNow(context)
                            saved = true
                            Toast.makeText(context, "Сохранено", Toast.LENGTH_SHORT).show()
                        },
                    ) { Text("Сохранить адреса") }
                    if (saved) {
                        Text("Готово. Теперь «Импорт» и обновление будут ходить по этим адресам.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            // ---------- Как устроено ----------
            Card(modifier = Modifier.fillMaxWidth()) {
                SelectionContainer {
                    Text(
                        "• Виджеты: «Баннер расписания» — полоса на домашнем экране; " +
                            "«Сегодня (список)» — список уроков дня.\n" +
                        "• Утренний sync в 6:45 и фоновое обновление раз в 6 часов подтягивают " +
                            "замены учителей и переносы.\n" +
                        "• Кнопка ⟳ в редакторе — быстрое обновление без повторного входа.\n" +
                        "• Токен не хранится в открытом виде — живёт в куксах WebView приложения.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }

            val version = remember {
                runCatching {
                    val pi = context.packageManager.getPackageInfo(context.packageName, 0)
                    val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
                    "V$code"
                }.getOrDefault("V?")
            }
            Text(
                "Школьный баннер — $version",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
        }
    }
}
