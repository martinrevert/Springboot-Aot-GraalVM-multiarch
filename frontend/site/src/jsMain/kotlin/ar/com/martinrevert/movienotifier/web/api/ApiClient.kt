package ar.com.martinrevert.movienotifier.web.api

import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.await
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.w3c.fetch.Headers
import org.w3c.fetch.RequestInit

@JsName("EventSource")
private external class BrowserEventSource(url: String) {
    var onopen: (() -> Unit)?
    var onerror: (() -> Unit)?
    fun addEventListener(type: String, listener: (dynamic) -> Unit)
    fun close()
}

private external fun encodeURIComponent(str: String): String

object ApiClient {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * Uses same-origin requests in production (behind Nginx reverse proxy + Cloudflare Access,
     * exposed on port 5000 by default in docker-compose.web.yml), allows an explicit
     * `<meta name="mn-api-base" content="...">` override (injected by frontend/Dockerfile for
     * same-origin proxying even on localhost:5000), and falls back to http://localhost:10000
     * during local Kobweb dev on port 5000.
     */
    private fun apiBase(): String {
        val metaOverride = document.querySelector("meta[name='mn-api-base']")
            ?.getAttribute("content")
            ?.trim()
            ?.trimEnd('/')
        if (metaOverride != null) {
            return metaOverride
        }
        val host = window.location.hostname
        val port = window.location.port
        return if ((host == "localhost" || host == "127.0.0.1") && port == "5000") {
            "http://localhost:10000"
        } else {
            ""
        }
    }

    suspend fun getDashboard(): DashboardSummaryDto {
        val body = fetchText("${apiBase()}/api/dashboard")
        return json.decodeFromString(body)
    }

    suspend fun updateMinRating(minRating: Double): MinRatingConfigDto {
        val payload = json.encodeToString(UpdateMinRatingRequestDto(minRating))
        val headers = Headers().apply {
            append("Content-Type", "application/json")
            append("Accept", "application/json")
        }
        val body = fetchText(
            url = "${apiBase()}/api/config/min-rating",
            init = RequestInit(
                method = "PUT",
                headers = headers,
                body = payload
            )
        )
        return json.decodeFromString(body)
    }

    suspend fun getAppConfig(): AppConfigDto {
        val body = fetchText("${apiBase()}/api/config")
        return json.decodeFromString(body)
    }

    suspend fun updateAppConfig(request: UpdateAppConfigRequestDto): AppConfigDto {
        val payload = json.encodeToString(request)
        val headers = Headers().apply {
            append("Content-Type", "application/json")
            append("Accept", "application/json")
        }
        val body = fetchText(
            url = "${apiBase()}/api/config",
            init = RequestInit(
                method = "PUT",
                headers = headers,
                body = payload
            )
        )
        return json.decodeFromString(body)
    }

    suspend fun resetAppConfig(): AppConfigDto {
        val body = fetchText(
            url = "${apiBase()}/api/config/reset",
            init = RequestInit(method = "POST")
        )
        return json.decodeFromString(body)
    }

    suspend fun rerunBackfill(): AppConfigDto {
        val body = fetchText(
            url = "${apiBase()}/api/config/backfill/rerun",
            init = RequestInit(method = "POST")
        )
        return json.decodeFromString(body)
    }

    suspend fun runCleanupNow(): AppConfigDto {
        val body = fetchText(
            url = "${apiBase()}/api/config/cleanup/run",
            init = RequestInit(method = "POST")
        )
        return json.decodeFromString(body)
    }

    suspend fun getRecentLogs(limit: Int = 200): List<LogEntryDto> {
        val body = fetchText("${apiBase()}/api/logs/recent?limit=$limit")
        return json.decodeFromString(body)
    }

    suspend fun getMovies(
        page: Int,
        size: Int,
        status: String,
        query: String,
        sortBy: String,
        sortDir: String
    ): PagedMoviesDto {
        val qs = buildString {
            append("page=").append(page)
            append("&size=").append(size)
            append("&status=").append(encodeURIComponent(status))
            if (query.isNotBlank()) {
                append("&q=").append(encodeURIComponent(query.trim()))
            }
            append("&sortBy=").append(encodeURIComponent(sortBy))
            append("&sortDir=").append(encodeURIComponent(sortDir))
        }
        val body = fetchText("${apiBase()}/api/movies?$qs")
        return json.decodeFromString(body)
    }

    fun openLogStream(
        onConnected: () -> Unit,
        onLog: (LogEntryDto) -> Unit,
        onDisconnected: () -> Unit
    ): () -> Unit {
        val source = BrowserEventSource("${apiBase()}/api/logs/stream")
        source.onopen = { onConnected() }
        source.onerror = { onDisconnected() }
        source.addEventListener("log") { event ->
            val rawData = event.data as? String
            if (!rawData.isNullOrBlank()) {
                runCatching { json.decodeFromString<LogEntryDto>(rawData) }
                    .onSuccess(onLog)
            }
        }
        return { source.close() }
    }

    private suspend fun fetchText(url: String, init: RequestInit = RequestInit(method = "GET")): String {
        val response = window.fetch(url, init).await()
        val text = response.text().await()
        if (!response.ok) {
            val message = runCatching { json.decodeFromString<ApiErrorDto>(text).message }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: "HTTP ${response.status} ${response.statusText}"
            throw IllegalStateException(message)
        }
        return text
    }
}
