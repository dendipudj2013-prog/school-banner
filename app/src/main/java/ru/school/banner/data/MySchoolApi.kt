package ru.school.banner.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/**
 * Клиент API платформы «Моя Школа» (ТОР «Моя Школа», регион — любой).
 *
 * Токен — кука aupd_token (в некоторых региональных сборках aupdtoken),
 * которую выдаёт сайт после входа через Госуслуги в WebView.
 * Заголовки повторяют официальное приложение/сайт (OctoDiary-py, MIT):
 * Authorization: Bearer *** Auth-Token + Cookie,
 * плюс x-mes-subsystem / client-type / x-mes-role / profile-id.
 *
 * Базовые адреса приходят из [ApiPrefs] — платформа деплоится по регионам.
 */
class MySchoolApi(
    private val token: String,
    val webBase: String,
    val apiBase: String,
) {

    private suspend fun get(fullUrl: String, profileId: Long?, role: String?, cookieHeader: String?): Any =
        withContext(Dispatchers.IO) {
            val conn = URL(fullUrl).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = 15_000
                conn.readTimeout = 25_000
                conn.setRequestProperty("Authorization", "Bearer $token")
                conn.setRequestProperty("Auth-Token", token)
                val cookie = cookieHeader?.takeIf { it.isNotBlank() }
                    ?: "aupd_token=$token; aupdtoken=$token"
                conn.setRequestProperty("Cookie", cookie)
                conn.setRequestProperty("Accept", "application/json, text/plain, */*")
                conn.setRequestProperty("x-mes-subsystem", "familymp")
                conn.setRequestProperty("client-type", "diary-mobile")
                if (!role.isNullOrBlank()) conn.setRequestProperty("x-mes-role", role)
                profileId?.let { conn.setRequestProperty("profile-id", it.toString()) }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                if (code !in 200..299) throw MySchoolException(code, body)
                val trimmed = body.trim()
                if (trimmed.startsWith("[")) JSONArray(trimmed)
                else if (trimmed.startsWith("{")) JSONObject(trimmed)
                else JSONObject()
            } finally {
                conn.disconnect()
            }
        }

    /** Профиль семьи: profile + children[].contingent_guid (веб-API). */
    suspend fun profile(cookieHeader: String? = null): Any =
        get("$webBase/api/family/web/v1/profile", null, null, cookieHeader)

    /** Запасной путь — мобильный API. */
    suspend fun profileMobile(cookieHeader: String? = null): Any =
        get("$apiBase/family/mobile/v1/profile", null, null, cookieHeader)

    /** /v1/user/childrens — запасной источник детей (uuid). */
    suspend fun childrens(cookieHeader: String? = null): Any =
        get("$webBase/v1/user/childrens", null, null, cookieHeader)

    /** Уроки (события) по ученику: главный источник расписания; пробуем два хоста. */
    suspend fun events(
        personId: String,
        role: String?,
        from: LocalDate,
        to: LocalDate,
        cookieHeader: String? = null,
    ): Any {
        var lastError: MySchoolException? = null
        for (base in listOfNotNull(webBase, apiBase).distinct()) {
            try {
                return get(
                    "$base/api/eventcalendar/v1/api/events" +
                        "?person_ids=$personId&begin_date=$from&end_date=$to",
                    profileId = null,
                    role = role,
                    cookieHeader = cookieHeader,
                )
            } catch (e: MySchoolException) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("events: нет ответа")
    }

    /** Каркас дней (тип дня/модуль) — запасной источник. */
    suspend fun periodsSchedules(
        studentUserId: Long,
        profileId: Long?,
        from: LocalDate,
        to: LocalDate,
        cookieHeader: String? = null,
    ): Any = get(
        "$apiBase/family/mobile/v1/periods_schedules?student_id=$studentUserId&from=$from&to=$to",
        profileId,
        null,
        cookieHeader,
    )

    /** URL одного урока — учитель и точное время (type = source события). */
    fun lessonItemUrl(lessonId: Long, studentId: Long, type: String?): String =
        "$apiBase/family/mobile/v1/lesson_schedule_items/$lessonId" +
            "?student_id=$studentId&type=${type ?: "PLAN"}"

    /** Свободный GET — для перебора вариантов урока-деталей. */
    suspend fun rawGet(
        url: String,
        profileId: Long? = null,
        role: String? = null,
        cookieHeader: String? = null,
    ): Any = get(url, profileId, role, cookieHeader)

    companion object {
        /** Ищет aupdtoken/aupd_token в строке кук; null — если нет. */
        fun tokenFromCookie(cookieString: String?): String? = cookieString?.let {
            Regex("""(?:aupd_token|aupdtoken)=([^;]+)""").find(it)?.groupValues?.get(1)
        }?.takeIf { it.length > 40 }
    }
}

class MySchoolException(val httpCode: Int, val body: String) :
    Exception("HTTP $httpCode: ${body.take(300)}")
