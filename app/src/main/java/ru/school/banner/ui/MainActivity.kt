package ru.school.banner.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import ru.school.banner.data.ApiPrefs

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            // Чисто чёрно-белая тема — без акцентных цветов, в любом режиме системы
            MaterialTheme(colorScheme = MonoColors, typography = MonoTypography) {
                Surface(color = Color(0xFF0E0E0E)) {
                    Root()
                }
            }
        }
    }
}

val MonoColors = darkColorScheme(
    primary = Color(0xFFFAFAFA),
    onPrimary = Color(0xFF0E0E0E),
    secondary = Color(0xFF8C8C8C),
    onSecondary = Color(0xFFFAFAFA),
    background = Color(0xFF0E0E0E),
    onBackground = Color(0xFFF5F5F5),
    surface = Color(0xFF161616),
    onSurface = Color(0xFFF5F5F5),
    surfaceVariant = Color(0xFF242424),
    onSurfaceVariant = Color(0xFFBDBDBD),
    outline = Color(0xFF3A3A3A),
)

val MonoTypography = Typography().copy()

@Composable
fun Root() {
    // Импорт | Редактор | Настройки
    val vm = androidx.lifecycle.viewmodel.compose.viewModel<EditorViewModel>()
    var screen by remember { mutableStateOf("editor") }
    when (screen) {
        "import" -> ImportScreen(viewModel = vm, onBack = { screen = "editor" })
        "editor" -> EditorScreen(
            viewModel = vm,
            onImport = { screen = "import" },
            onSettings = { screen = "settings" },
        )
        "settings" -> SettingsScreen(onBack = { screen = "editor" })
    }
}
