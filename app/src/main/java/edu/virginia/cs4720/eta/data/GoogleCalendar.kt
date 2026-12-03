package edu.virginia.cs4720.eta.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Reads your Google Calendar with the Google Calendar API (read-only).
 *
 * Google Identity's Authorization API asks once for permission to read your calendar
 * ("ETA wants to see your calendars"), then hands back a short-lived access token whenever
 * we ask again. The token is kept in memory only. Shared by the Calendar and Import screens.
 */
object GoogleCalendar {
    private const val SCOPE = "https://www.googleapis.com/auth/calendar.readonly"

    /** Off = not checked yet; Disconnected = you turned it off in Settings. */
    enum class Status { Off, Loading, NeedsConsent, Connected, Failed, Disconnected }

    val status = MutableStateFlow(Status.Off)
    val events = MutableStateFlow<List<CalendarEvent>>(emptyList())
    val error = MutableStateFlow<String?>(null)

    /** The "Allow ETA to see your calendar" screen, when Google needs to show it. */
    var consentIntent: PendingIntent? = null
        private set

    /** So the consent screen opens on its own at most once per app session. */
    var autoAsked = false

    private fun request() = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(SCOPE)))
        .build()

    /**
     * Gets a fresh token without any UI if you've already said yes; otherwise marks NeedsConsent.
     * [userAsked] = you tapped Connect (turns Calendar back on); otherwise it respects "Disconnect".
     */
    suspend fun refresh(context: Context, userAsked: Boolean = false) {
        val settings = SettingsRepository(context)
        if (userAsked) {
            settings.setCalendarOn(true)
        } else if (!settings.settings.first().calendarOn) {
            events.value = emptyList()
            status.value = Status.Disconnected
            return
        }
        if (status.value != Status.Connected) status.value = Status.Loading
        try {
            val result = Identity.getAuthorizationClient(context).authorize(request()).await()
            if (result.hasResolution()) {
                consentIntent = result.pendingIntent
                status.value = Status.NeedsConsent
                return
            }
            load(result.accessToken ?: throw IllegalStateException("Google didn't return an access token."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(e)
        }
    }

    /** Called with the result of the consent screen. */
    suspend fun finishConsent(context: Context, data: Intent?) {
        status.value = Status.Loading
        SettingsRepository(context).setCalendarOn(true)
        try {
            val result = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
            load(result.accessToken ?: throw IllegalStateException("Google didn't return an access token."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(e)
        }
    }

    /**
     * Stops showing your calendar and stops loading it. (Google keeps the grant until you remove
     * ETA at myaccount.google.com/connections; Settings links there.)
     */
    suspend fun disconnect(context: Context) {
        SettingsRepository(context).setCalendarOn(false)
        events.value = emptyList()
        error.value = null
        consentIntent = null
        status.value = Status.Disconnected
    }

    fun declined() {
        status.value = Status.NeedsConsent
    }

    fun clear() {
        status.value = Status.Off
        events.value = emptyList()
        error.value = null
        consentIntent = null
        autoAsked = false
    }

    private suspend fun load(token: String) {
        events.value = fetch(token)
        error.value = null
        status.value = Status.Connected
    }

    private fun fail(e: Exception) {
        error.value = "Google Calendar: ${e.message ?: e.javaClass.simpleName}"
        status.value = Status.Failed
    }

    /** Timed events on your primary calendar, from 2 weeks ago to 3 months ahead. */
    private suspend fun fetch(token: String): List<CalendarEvent> = withContext(Dispatchers.IO) {
        val now = Instant.now()
        val from = now.minus(14, ChronoUnit.DAYS).toString()
        val to = now.plus(90, ChronoUnit.DAYS).toString()
        val zone = ZoneId.systemDefault()
        val out = mutableListOf<CalendarEvent>()
        var pageToken: String? = null
        var pages = 0
        do {
            val url = buildString {
                append("https://www.googleapis.com/calendar/v3/calendars/primary/events")
                append("?singleEvents=true&orderBy=startTime&maxResults=250")
                append("&timeMin=").append(enc(from))
                append("&timeMax=").append(enc(to))
                pageToken?.let { append("&pageToken=").append(enc(it)) }
            }
            val body = get(url, token)
            val items = body.optJSONArray("items")
            if (items != null) {
                for (i in 0 until items.length()) {
                    val e = items.getJSONObject(i)
                    if (e.optString("status") == "cancelled") continue
                    val start = e.optJSONObject("start")?.optString("dateTime").orEmpty()
                    val end = e.optJSONObject("end")?.optString("dateTime").orEmpty()
                    if (start.isBlank() || end.isBlank()) continue   // all-day event: no time to leave by
                    out += CalendarEvent(
                        id = e.getString("id"),
                        title = e.optString("summary").ifBlank { "(No title)" },
                        begin = OffsetDateTime.parse(start).atZoneSameInstant(zone).toLocalDateTime(),
                        end = OffsetDateTime.parse(end).atZoneSameInstant(zone).toLocalDateTime(),
                        location = e.optString("location").trim(),
                        calendarName = "Google Calendar",
                        source = CalendarEvent.GOOGLE,
                    )
                }
            }
            pageToken = body.optString("nextPageToken").ifBlank { null }
            pages++
        } while (pageToken != null && pages < 4)
        out
    }

    private fun get(url: String, token: String): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                // Google explains the problem in error.message (e.g. "Calendar API has not been used in project…").
                val msg = runCatching { JSONObject(text).getJSONObject("error").getString("message") }
                    .getOrDefault("HTTP $code")
                throw IllegalStateException(msg)
            }
            return JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
