package ru.school.banner.data

import android.content.Context
import ru.school.banner.logic.ParsedStudent

/**
 * Настройки источника данных («Моя Школа» / ТОР «Моя Школа») и сохранённый
 * аккаунт для фонового обновления. Токен не храним: куки остаются в
 * хранилище WebView приложения.
 *
 * Платформа «Моя Школа» деплоится по регионам, поэтому адреса настраиваются:
 * - loginUrl — сайт, где пользователь входит через Госуслуги (WebView);
 * - webBase  — веб-API (profile, childrens, eventcalendar);
 * - apiBase  — мобильный API (periods_schedules, lesson_schedule_items).
 * По умолчанию стоит федеральная ГИС «Моя школа» (myschool.edu.ru) — она
 * обслуживает регионы, у которых нет своего инстанса (Белгородская обл. и др.).
 * Региональные ТОР (например, Московская область) — подставляй свои адреса
 * в Настройках.
 */
object ApiPrefs {
    const val FILE = "banner_prefs"

    private const val KEY_WEB = "web_base"
    private const val KEY_API = "api_base"
    private const val KEY_LOGIN = "login_url"
    private const val KEY_COOKIE_DOMAINS = "cookie_domains"

    private const val KEY_PERSON = "person_id"
    private const val KEY_USER = "user_id"
    private const val KEY_PROFILE = "profile_id"
    private const val KEY_ROLE = "role"

    const val KEY_VARIANT = "enrich_variant"
    private const val KEY_SYNCED = "last_sync"

    // ---------- Адреса ----------

    private fun pref(ctx: Context, key: String): String =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(key, "") ?: ""

    fun webBase(ctx: Context): String =
        pref(ctx, KEY_WEB).ifBlank { "https://myschool.edu.ru" }.trim().removeSuffix("/")

    fun apiBase(ctx: Context): String =
        pref(ctx, KEY_API).ifBlank { "https://myschool.edu.ru" }.trim().removeSuffix("/")

    fun loginUrl(ctx: Context): String =
        pref(ctx, KEY_LOGIN).ifBlank { "https://myschool.edu.ru/" }.trim()

    /** Домены WebView, на которых ищем токен-куку (по одному на строку). */
    fun cookieDomains(ctx: Context): List<String> {
        val custom = pref(ctx, KEY_COOKIE_DOMAINS).lines().map { it.trim() }.filter { it.isNotBlank() }
        if (custom.isNotEmpty()) return custom
        // выводим из настроенных адресов: host login › host web › host api
        return listOfNotNull(loginUrl(ctx), webBase(ctx), apiBase(ctx))
            .map { it.substringAfter("://").substringBefore("/") }
            .distinct()
            .map { "https://$it" }
    }

    fun saveConfig(ctx: Context, web: String, api: String, login: String, cookieDomains: String?) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_WEB, web.trim())
            .putString(KEY_API, api.trim())
            .putString(KEY_LOGIN, login.trim())
            .putString(KEY_COOKIE_DOMAINS, cookieDomains)
            .apply()
    }

    /**
     * Полностью чистит кук-хранилище WebView этого приложения, чтобы повторный
     * вход начался с чистого листа (старая/протухшая aupdtoken не перехватывается).
     * Косается только кук WebView данного приложения, системные браузеры не трогаем.
     */
    fun clearAuthCookies(ctx: Context) {
        val cm = android.webkit.CookieManager.getInstance()
        cm.removeAllCookies(null)
        cm.flush()
    }

    // ---------- Сохранённый аккаунт ----------

    // ---------- Ручной токен (взят из приложения «Моя Школа») ----------

    private const val KEY_MANUAL_TOKEN = "manual_token"

    fun saveManualToken(ctx: Context, token: String) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_MANUAL_TOKEN, token.trim())
            .apply()
    }

    fun manualToken(ctx: Context): String? =
        pref(ctx, KEY_MANUAL_TOKEN).takeIf { it.length > 20 }

    fun clearManualToken(ctx: Context) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .remove(KEY_MANUAL_TOKEN)
            .apply()
    }

    /** Ставит один адрес за оба хоста (веб-API и мобильный API) — как в приложении. */
    fun setHosts(ctx: Context, host: String) {
        val h = normalizeHost(host)
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_WEB, h)
            .putString(KEY_API, h)
            .apply()
    }

    fun normalizeHost(s: String): String {
        var h = s.trim().removeSuffix("/")
        if (!h.startsWith("http://") && !h.startsWith("https://")) h = "https://$h"
        return h
    }

    data class SavedAccount(
        val personId: String,
        val userId: Long,
        val profileId: Long?,
        val role: String?,
    )

    fun saveAccount(ctx: Context, student: ParsedStudent?, profileId: Long?, role: String?) {
        if (student == null) return
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_PERSON, student.personId)
            .putLong(KEY_USER, student.userId)
            .putLong(KEY_PROFILE, profileId ?: -1L)
            .putString(KEY_ROLE, role)
            .apply()
    }

    fun loadAccount(ctx: Context): SavedAccount? {
        val prefs = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val person = prefs.getString(KEY_PERSON, null) ?: return null
        return SavedAccount(
            personId = person,
            userId = prefs.getLong(KEY_USER, 0L),
            profileId = prefs.getLong(KEY_PROFILE, -1L).takeIf { it > 0 },
            role = prefs.getString(KEY_ROLE, null),
        )
    }

    /** «Рабочий вариант» запроса деталей урока (0..3); −1 — ещё не найден. */
    fun loadVariant(ctx: Context): Int =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getInt(KEY_VARIANT, -1)

    fun saveVariant(ctx: Context, variant: Int) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putInt(KEY_VARIANT, variant)
            .apply()
    }

    // ---------- Время последней синхронизации ----------

    fun markSynced(ctx: Context) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putLong(KEY_SYNCED, System.currentTimeMillis())
            .apply()
    }

    fun lastSynced(ctx: Context): Long =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getLong(KEY_SYNCED, 0L)
}
