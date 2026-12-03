package ar.com.martinrevert.movienotifier.web.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import ar.com.martinrevert.movienotifier.web.api.ApiClient
import ar.com.martinrevert.movienotifier.web.api.AppConfigDto
import ar.com.martinrevert.movienotifier.web.api.SettingMetaDto
import ar.com.martinrevert.movienotifier.web.api.UpdateAppConfigRequestDto
import ar.com.martinrevert.movienotifier.web.components.AppLayout
import ar.com.martinrevert.movienotifier.web.components.StatusPill
import ar.com.martinrevert.movienotifier.web.theme.Palette
import ar.com.martinrevert.movienotifier.web.theme.formatDateTime
import ar.com.martinrevert.movienotifier.web.theme.formatRating
import com.varabyte.kobweb.core.Page
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.web.attributes.InputType
import org.jetbrains.compose.web.attributes.disabled
import org.jetbrains.compose.web.attributes.placeholder
import org.jetbrains.compose.web.css.AlignItems
import org.jetbrains.compose.web.css.Color
import org.jetbrains.compose.web.css.DisplayStyle
import org.jetbrains.compose.web.css.FlexDirection
import org.jetbrains.compose.web.css.FlexWrap
import org.jetbrains.compose.web.css.JustifyContent
import org.jetbrains.compose.web.css.alignItems
import org.jetbrains.compose.web.css.backgroundColor
import org.jetbrains.compose.web.css.color
import org.jetbrains.compose.web.css.display
import org.jetbrains.compose.web.css.flexDirection
import org.jetbrains.compose.web.css.flexWrap
import org.jetbrains.compose.web.css.fontSize
import org.jetbrains.compose.web.css.fontWeight
import org.jetbrains.compose.web.css.gap
import org.jetbrains.compose.web.css.justifyContent
import org.jetbrains.compose.web.css.margin
import org.jetbrains.compose.web.css.padding
import org.jetbrains.compose.web.css.percent
import org.jetbrains.compose.web.css.px
import org.jetbrains.compose.web.css.width
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.H1
import org.jetbrains.compose.web.dom.Input
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text
import kotlin.math.roundToInt

private data class ConfigDraft(
    val pollingEnabled: Boolean = true,
    val minRating: String = "6.5",
    val requiredLanguage: String = "en",
    val apiBaseUrl: String = "",
    val pollingIntervalSec: String = "60",
    val recentDaysWindow: String = "15",
    val backfillEnabled: Boolean = true,
    val backfillBatchSize: String = "15",
    val backfillIntervalSec: String = "30",
    val cleanupEnabled: Boolean = true,
    val cleanupRetentionDays: String = "30",
    val cleanupIntervalHours: String = "24",
    val logsBufferSize: String = "400",
    val logsMaxSseClients: String = "10",
    val logsSseHeartbeatSec: String = "20"
) {
    companion object {
        fun from(cfg: AppConfigDto): ConfigDraft = ConfigDraft(
            pollingEnabled = cfg.polling.enabled,
            minRating = formatRating(cfg.polling.minRating),
            requiredLanguage = cfg.polling.requiredLanguage,
            apiBaseUrl = cfg.polling.apiBaseUrl,
            pollingIntervalSec = (cfg.polling.intervalMs / 1000L).toString(),
            recentDaysWindow = cfg.polling.recentDaysWindow.toString(),
            backfillEnabled = cfg.backfill.enabled,
            backfillBatchSize = cfg.backfill.batchSize.toString(),
            backfillIntervalSec = (cfg.backfill.intervalMs / 1000L).toString(),
            cleanupEnabled = cfg.cleanup.enabled,
            cleanupRetentionDays = cfg.cleanup.retentionDays.toString(),
            cleanupIntervalHours = (cfg.cleanup.intervalMs / 3_600_000L).coerceAtLeast(1L).toString(),
            logsBufferSize = cfg.logs.bufferSize.toString(),
            logsMaxSseClients = cfg.logs.maxSseClients.toString(),
            logsSseHeartbeatSec = (cfg.logs.sseHeartbeatMs / 1000L).toString()
        )
    }
}

private val LANG_CODE_REGEX = Regex("^[a-zA-Z0-9_-]{1,16}$")

@Page("/config")
@Composable
fun ConfigPage() {
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf<AppConfigDto?>(null) }
    var draft by remember { mutableStateOf(ConfigDraft()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var bannerText by remember { mutableStateOf<String?>(null) }
    var bannerError by remember { mutableStateOf(false) }

    suspend fun loadConfig() {
        loading = true
        try {
            val loaded = ApiClient.getAppConfig()
            config = loaded
            draft = ConfigDraft.from(loaded)
            bannerText = null
            bannerError = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            bannerText = e.message ?: "No se pudo cargar la configuración"
            bannerError = true
        }
        loading = false
    }

    LaunchedEffect(Unit) {
        loadConfig()
    }

    val current = config
    val parsedRating = draft.minRating.trim().replace(',', '.').toDoubleOrNull()
    val validRating = parsedRating != null && parsedRating.isFinite() && parsedRating in 0.0..10.0
    val roundedRating = if (validRating) (parsedRating * 10.0).roundToInt() / 10.0 else null

    val trimmedLang = draft.requiredLanguage.trim()
    val normalizedLang = if (trimmedLang.isBlank() || trimmedLang == "*" || trimmedLang.equals("ALL", ignoreCase = true)) {
        "ALL"
    } else {
        trimmedLang.lowercase()
    }
    val validLang = normalizedLang == "ALL" || LANG_CODE_REGEX.matches(normalizedLang)

    val trimmedUrl = draft.apiBaseUrl.trim()
    val normalizedUrl = if (trimmedUrl.endsWith("/")) trimmedUrl else "$trimmedUrl/"
    val urlBody = trimmedUrl.substringAfter("://", "")
    val validUrl = (trimmedUrl.startsWith("http://", ignoreCase = true) || trimmedUrl.startsWith("https://", ignoreCase = true))
        && normalizedUrl.length <= 255
        && urlBody.isNotBlank()
        && !trimmedUrl.contains("?")
        && !trimmedUrl.contains("#")
        && !urlBody.substringBefore("/").contains("@")

    val pollingSec = draft.pollingIntervalSec.trim().toLongOrNull()
    val validPollingSec = pollingSec != null && pollingSec in 10L..3600L

    val recentDays = draft.recentDaysWindow.trim().toIntOrNull()
    val validRecentDays = recentDays != null && recentDays in 1..365

    val batchSize = draft.backfillBatchSize.trim().toIntOrNull()
    val validBatchSize = batchSize != null && batchSize in 1..50

    val backfillSec = draft.backfillIntervalSec.trim().toLongOrNull()
    val validBackfillSec = backfillSec != null && backfillSec in 5L..3600L

    val cleanupRetention = draft.cleanupRetentionDays.trim().toIntOrNull()
    val validCleanupRetention = cleanupRetention != null && cleanupRetention in 7..3650

    val cleanupHours = draft.cleanupIntervalHours.trim().toLongOrNull()
    val validCleanupHours = cleanupHours != null && cleanupHours in 1L..720L

    val bufferSize = draft.logsBufferSize.trim().toIntOrNull()
    val validBufferSize = bufferSize != null && bufferSize in 50..2000

    val maxClients = draft.logsMaxSseClients.trim().toIntOrNull()
    val validMaxClients = maxClients != null && maxClients in 1..50

    val heartbeatSec = draft.logsSseHeartbeatSec.trim().toLongOrNull()
    val validHeartbeatSec = heartbeatSec != null && heartbeatSec in 1L..120L

    val allValid = validRating && validLang && validUrl && validPollingSec && validRecentDays
        && validBatchSize && validBackfillSec && validCleanupRetention && validCleanupHours
        && validBufferSize && validMaxClients && validHeartbeatSec

    val pendingUpdate = remember(current, draft, allValid) {
        if (current == null || !allValid || pollingSec == null || recentDays == null || batchSize == null
            || backfillSec == null || cleanupRetention == null || cleanupHours == null
            || bufferSize == null || maxClients == null || heartbeatSec == null
        ) return@remember null
        val baseline = ConfigDraft.from(current)
        val req = UpdateAppConfigRequestDto(
            pollingEnabled = draft.pollingEnabled.takeIf { it != current.polling.enabled },
            minRating = roundedRating?.takeIf { it != ((current.polling.minRating * 10.0).roundToInt() / 10.0) },
            requiredLanguage = normalizedLang.takeIf { !it.equals(current.polling.requiredLanguage, ignoreCase = true) },
            apiBaseUrl = normalizedUrl.takeIf { it != current.polling.apiBaseUrl },
            pollingIntervalMs = (pollingSec * 1000L).takeIf {
                draft.pollingIntervalSec.trim() != baseline.pollingIntervalSec && it != current.polling.intervalMs
            },
            recentDaysWindow = recentDays.takeIf { it != current.polling.recentDaysWindow },
            backfillEnabled = draft.backfillEnabled.takeIf { it != current.backfill.enabled },
            backfillBatchSize = batchSize.takeIf { it != current.backfill.batchSize },
            backfillIntervalMs = (backfillSec * 1000L).takeIf {
                draft.backfillIntervalSec.trim() != baseline.backfillIntervalSec && it != current.backfill.intervalMs
            },
            cleanupEnabled = draft.cleanupEnabled.takeIf { it != current.cleanup.enabled },
            cleanupRetentionDays = cleanupRetention.takeIf { it != current.cleanup.retentionDays },
            cleanupIntervalMs = (cleanupHours * 3_600_000L).takeIf {
                draft.cleanupIntervalHours.trim() != baseline.cleanupIntervalHours && it != current.cleanup.intervalMs
            },
            logsBufferSize = bufferSize.takeIf { it != current.logs.bufferSize },
            logsMaxSseClients = maxClients.takeIf { it != current.logs.maxSseClients },
            logsSseHeartbeatMs = (heartbeatSec * 1000L).takeIf {
                draft.logsSseHeartbeatSec.trim() != baseline.logsSseHeartbeatSec && it != current.logs.sseHeartbeatMs
            }
        )
        val hasAny = req.pollingEnabled != null || req.minRating != null || req.requiredLanguage != null
            || req.apiBaseUrl != null || req.pollingIntervalMs != null || req.recentDaysWindow != null
            || req.backfillEnabled != null || req.backfillBatchSize != null || req.backfillIntervalMs != null
            || req.cleanupEnabled != null || req.cleanupRetentionDays != null || req.cleanupIntervalMs != null
            || req.logsBufferSize != null || req.logsMaxSseClients != null || req.logsSseHeartbeatMs != null
        if (hasAny) req else null
    }

    val overridesCount = current?.metadata?.values?.count { it.source == "DATABASE" } ?: 0
    val headerStatus = when {
        bannerError && current == null -> "DOWN"
        current != null -> "UP"
        loading -> "LOADING"
        else -> "DOWN"
    }

    AppLayout(
        serviceStatus = headerStatus,
        version = current?.bootstrap?.appVersion
    ) {
        Div({
            style {
                display(DisplayStyle.Flex)
                flexDirection(FlexDirection.Column)
                gap(20.px)
            }
        }) {
            // Page header & global actions
            Div({
                style {
                    display(DisplayStyle.Flex)
                    alignItems(AlignItems.Center)
                    justifyContent(JustifyContent.SpaceBetween)
                    flexWrap(FlexWrap.Wrap)
                    gap(12.px)
                }
            }) {
                Div({
                    style {
                        display(DisplayStyle.Flex)
                        flexDirection(FlexDirection.Column)
                        gap(4.px)
                    }
                }) {
                    H1({
                        style {
                            margin(0.px)
                            fontSize(24.px)
                            fontWeight(700)
                            property("letter-spacing", "-0.025em")
                            property("line-height", "1.25")
                        }
                    }) {
                        Text("Configuración")
                    }
                    Span({
                        style {
                            fontSize(14.px)
                            color(Color(Palette.TEXT_SECONDARY))
                        }
                    }) {
                        Text(
                            if (current != null) {
                                "Todos los cambios se persisten en MariaDB y se aplican en vivo sin reiniciar · $overridesCount override(s) activos"
                            } else if (loading) {
                                "Cargando parámetros del servicio..."
                            } else {
                                "No se pudo obtener la configuración del backend"
                            }
                        )
                    }
                }

                Div({
                    style {
                        display(DisplayStyle.Flex)
                        alignItems(AlignItems.Center)
                        flexWrap(FlexWrap.Wrap)
                        gap(8.px)
                    }
                }) {
                    Button({
                        classes("mn-btn")
                        if (loading || busy) disabled()
                        style { padding(7.px, 12.px) }
                        onClick {
                            confirmReset = false
                            scope.launch { loadConfig() }
                        }
                    }) {
                        Text("Recargar")
                    }

                    Button({
                        classes("mn-btn")
                        if (loading || busy || current == null || overridesCount == 0) disabled()
                        style {
                            padding(7.px, 12.px)
                            if (confirmReset) {
                                backgroundColor(Color(Palette.RED_BG))
                                color(Color(Palette.RED))
                                property("border-color", Palette.RED_BORDER)
                            }
                        }
                        onClick {
                            if (!confirmReset) {
                                confirmReset = true
                            } else {
                                confirmReset = false
                                scope.launch {
                                    busy = true
                                    try {
                                        val reset = ApiClient.resetAppConfig()
                                        config = reset
                                        draft = ConfigDraft.from(reset)
                                        bannerText = "Se restauraron todos los valores por defecto."
                                        bannerError = false
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Throwable) {
                                        bannerText = e.message ?: "Error al restaurar defaults"
                                        bannerError = true
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        }
                    }) {
                        Text(if (confirmReset) "Confirmar reset" else "Restaurar defaults")
                    }

                    Button({
                        classes("mn-btn")
                        if (loading || busy || pendingUpdate == null) disabled()
                        style {
                            padding(7.px, 14.px)
                            if (pendingUpdate != null && !busy) {
                                backgroundColor(Color(Palette.EMERALD_BG))
                                color(Color(Palette.EMERALD))
                                property("border-color", Palette.EMERALD_BORDER)
                            }
                        }
                        onClick {
                            val req = pendingUpdate ?: return@onClick
                            confirmReset = false
                            scope.launch {
                                busy = true
                                try {
                                    val saved = ApiClient.updateAppConfig(req)
                                    config = saved
                                    draft = ConfigDraft.from(saved)
                                    bannerText = "Configuración guardada y aplicada en vivo."
                                    bannerError = false
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Throwable) {
                                    bannerText = e.message ?: "Error al guardar la configuración"
                                    bannerError = true
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    }) {
                        Text(if (busy) "Guardando..." else "Guardar cambios")
                    }
                }
            }

            bannerText?.let { msg ->
                Div({
                    style {
                        backgroundColor(Color(if (bannerError) Palette.RED_BG else Palette.EMERALD_BG))
                        property("border", "1px solid ${if (bannerError) Palette.RED_BORDER else Palette.EMERALD_BORDER}")
                        property("border-radius", "8px")
                        padding(10.px, 14.px)
                        property("font-family", Palette.FONT_MONO)
                        fontSize(13.px)
                        color(Color(if (bannerError) Palette.RED else Palette.EMERALD))
                    }
                }) {
                    Text(msg)
                }
            }

            val meta = current?.metadata.orEmpty()

            // Section 1: Polling & Filters
            ConfigSection(
                title = "Polling & Filtros de Películas",
                subtitle = "Controla la consulta periódica a la API y los criterios para disparar notificaciones FCM."
            ) {
                Div({ classes("mn-grid-3") }) {
                    ToggleField(
                        label = "Polling activo",
                        description = "Pausa o reanuda la búsqueda automática de estrenos.",
                        enabled = draft.pollingEnabled,
                        activeLabel = "ACTIVO",
                        inactiveLabel = "PAUSADO",
                        meta = meta["polling_enabled"],
                        disabledInput = busy || current == null,
                        onToggle = { draft = draft.copy(pollingEnabled = !draft.pollingEnabled) }
                    )

                    TextField(
                        label = "Rating mínimo IMDb",
                        value = draft.minRating,
                        hint = "Rango: 0.0 – 10.0 (paso 0.1)",
                        error = if (!validRating) "Ingresá un número entre 0.0 y 10.0" else null,
                        meta = meta["min_rating"],
                        disabledInput = busy || current == null,
                        inputMode = "decimal",
                        onChange = { draft = draft.copy(minRating = it) }
                    )

                    TextField(
                        label = "Intervalo de polling (seg)",
                        value = draft.pollingIntervalSec,
                        hint = "Rango: 10 – 3600 segundos",
                        error = if (!validPollingSec) "Entero entre 10 y 3600 seg" else null,
                        meta = meta["polling_interval_ms"],
                        disabledInput = busy || current == null,
                        inputMode = "numeric",
                        onChange = { draft = draft.copy(pollingIntervalSec = it) }
                    )

                    Div({
                        style {
                            display(DisplayStyle.Flex)
                            flexDirection(FlexDirection.Column)
                            gap(6.px)
                        }
                    }) {
                        TextField(
                            label = "Idioma requerido",
                            value = draft.requiredLanguage,
                            hint = "Código ISO (ej. en, es) o ALL para cualquier idioma",
                            error = if (!validLang) "Usá 'ALL' o código alfanumérico (1–16)" else null,
                            meta = meta["required_language"],
                            disabledInput = busy || current == null,
                            onChange = { draft = draft.copy(requiredLanguage = it) }
                        )
                        Div({
                            style {
                                display(DisplayStyle.Flex)
                                gap(6.px)
                                flexWrap(FlexWrap.Wrap)
                            }
                        }) {
                            listOf("en" to "Inglés (en)", "es" to "Español (es)", "ALL" to "Todos (ALL)").forEach { (code, title) ->
                                val selected = normalizedLang.equals(code, ignoreCase = true)
                                Button({
                                    classes("mn-btn")
                                    if (busy || current == null) disabled()
                                    style {
                                        padding(4.px, 9.px)
                                        fontSize(12.px)
                                        property("font-family", Palette.FONT_MONO)
                                        if (selected) {
                                            backgroundColor(Color(Palette.SKY_BG))
                                            color(Color(Palette.SKY))
                                            property("border-color", Palette.SKY_BORDER)
                                        }
                                    }
                                    onClick { draft = draft.copy(requiredLanguage = code) }
                                }) {
                                    Text(title)
                                }
                            }
                        }
                    }

                    TextField(
                        label = "Ventana recientes (días)",
                        value = draft.recentDaysWindow,
                        hint = "Días devueltos por /api/movies/recent (1 – 365)",
                        error = if (!validRecentDays) "Entero entre 1 y 365 días" else null,
                        meta = meta["recent_days_window"],
                        disabledInput = busy || current == null,
                        inputMode = "numeric",
                        onChange = { draft = draft.copy(recentDaysWindow = it) }
                    )

                    TextField(
                        label = "URL base API películas",
                        value = draft.apiBaseUrl,
                        hint = "Endpoint YTS v2 (http:// o https://)",
                        error = if (!validUrl) "URL http(s) válida requerida (máx. 255)" else null,
                        meta = meta["api_base_url"],
                        disabledInput = busy || current == null,
                        placeholderText = "https://movies-api.accel.li/api/v2/",
                        onChange = { draft = draft.copy(apiBaseUrl = it) }
                    )
                }
            }

            // Section 2: Historical Backfill
            ConfigSection(
                title = "Backfill Histórico de Metadata",
                subtitle = "Completa rating, idioma, géneros y estado legacy de filas viejas; se auto-detiene al terminar.",
                headerExtra = {
                    if (current != null) {
                        val (fg, bg, border, label) = when {
                            !current.backfill.enabled -> Quad(Palette.TEXT_MUTED, Palette.BG_ELEVATED, Palette.BORDER_SUBTLE, "PAUSADO")
                            current.backfill.completed -> Quad(Palette.EMERALD, Palette.EMERALD_BG, Palette.EMERALD_BORDER, "COMPLETADO")
                            else -> Quad(Palette.SKY, Palette.SKY_BG, Palette.SKY_BORDER, "ACTIVO")
                        }
                        Div({
                            style {
                                display(DisplayStyle.Flex)
                                alignItems(AlignItems.Center)
                                gap(8.px)
                            }
                        }) {
                            StatusPill(text = label, fg = fg, bg = bg, border = border)
                            Button({
                                classes("mn-btn")
                                if (busy || !current.backfill.enabled) disabled()
                                style { padding(4.px, 10.px) }
                                onClick {
                                    scope.launch {
                                        busy = true
                                        try {
                                            val updated = ApiClient.rerunBackfill()
                                            config = updated
                                            bannerText = "Backfill reiniciado: escaneará filas pendientes en el próximo ciclo."
                                            bannerError = false
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Throwable) {
                                            bannerText = e.message ?: "Error al reiniciar backfill"
                                            bannerError = true
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            }) {
                                Text("Re-ejecutar ahora")
                            }
                        }
                    }
                }
            ) {
                Div({ classes("mn-grid-3") }) {
                    ToggleField(
                        label = "Backfill activo",
                        description = "Activa o desactiva el job de completado histórico.",
                        enabled = draft.backfillEnabled,
                        activeLabel = "ACTIVO",
                        inactiveLabel = "DESACTIVADO",
                        meta = meta["backfill_enabled"],
                        disabledInput = busy || current == null,
                        onToggle = { draft = draft.copy(backfillEnabled = !draft.backfillEnabled) }
                    )

                    TextField(
                        label = "Tamaño de lote",
                        value = draft.backfillBatchSize,
                        hint = "Películas procesadas por ciclo (1 – 50)",
                        error = if (!validBatchSize) "Entero entre 1 y 50" else null,
                        meta = meta["backfill_batch_size"],
                        disabledInput = busy || current == null,
                        inputMode = "numeric",
                        onChange = { draft = draft.copy(backfillBatchSize = it) }
                    )

                    TextField(
                        label = "Intervalo de backfill (seg)",
                        value = draft.backfillIntervalSec,
                        hint = "Rango: 5 – 3600 segundos",
                        error = if (!validBackfillSec) "Entero entre 5 y 3600 seg" else null,
                        meta = meta["backfill_interval_ms"],
                        disabledInput = busy || current == null,
                        inputMode = "numeric",
                        onChange = { draft = draft.copy(backfillIntervalSec = it) }
                    )
                }
            }

            // Section 3: Daily Retention Cleanup
            ConfigSection(
                title = "Limpieza Automática de Películas",
                subtitle = "Borra diariamente las filas de notified_movies cuyo timestamp supera la ventana de retención.",
                headerExtra = {
                    if (current != null) {
                        val (fg, bg, border, label) = if (current.cleanup.enabled) {
                            Quad(Palette.EMERALD, Palette.EMERALD_BG, Palette.EMERALD_BORDER, "ACTIVA")
                        } else {
                            Quad(Palette.TEXT_MUTED, Palette.BG_ELEVATED, Palette.BORDER_SUBTLE, "PAUSADA")
                        }
                        Div({
                            style {
                                display(DisplayStyle.Flex)
                                alignItems(AlignItems.Center)
                                gap(8.px)
                            }
                        }) {
                            StatusPill(text = label, fg = fg, bg = bg, border = border)
                            Button({
                                classes("mn-btn")
                                if (busy) disabled()
                                style { padding(4.px, 10.px) }
                                onClick {
                                    scope.launch {
                                        busy = true
                                        try {
                                            val updated = ApiClient.runCleanupNow()
                                            config = updated
                                            bannerText = "Limpieza ejecutada: ${updated.cleanup.lastDeletedCount} película(s) vencida(s) eliminada(s)."
                                            bannerError = false
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Throwable) {
                                            bannerText = e.message ?: "Error al ejecutar limpieza"
                                            bannerError = true
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            }) {
                                Text("Ejecutar limpieza ahora")
                            }
                        }
                    }
                }
            ) {
                Div({ classes("mn-grid-3") }) {
                    ToggleField(
                        label = "Limpieza diaria activa",
                        description = "Activa o pausa el borrado periódico de registros viejos.",
                        enabled = draft.cleanupEnabled,
                        activeLabel = "ACTIVA",
                        inactiveLabel = "PAUSADA",
                        meta = meta["cleanup_enabled"],
                        disabledInput = busy || current == null,
                        onToggle = { draft = draft.copy(cleanupEnabled = !draft.cleanupEnabled) }
                    )

                    TextField(
                        label = "Retención (días)",
                        value = draft.cleanupRetentionDays,
                        hint = "Borra películas con más de N días (7 – 3650)",
                        error = if (!validCleanupRetention) "Entero entre 7 y 3650 días" else null,
                        meta = meta["cleanup_retention_days"],
                        disabledInput = busy || current == null,
                        inputMode = "numeric",
                        onChange = { draft = draft.copy(cleanupRetentionDays = it) }
                    )

                    TextField(
                        label = "Frecuencia (horas)",
                        value = draft.cleanupIntervalHours,
                        hint = "Intervalo entre ejecuciones (1 – 720 horas)",
                        error = if (!validCleanupHours) "Entero entre 1 y 720 horas" else null,
                        meta = meta["cleanup_interval_ms"],
                        disabledInput = busy || current == null,
                        inputMode = "numeric",
                        onChange = { draft = draft.copy(cleanupIntervalHours = it) }
                    )
                }
                if (current != null) {
                    val lastRun = current.cleanup.lastRunAt
                    Span({
                        style {
                            property("font-family", Palette.FONT_MONO)
                            fontSize(12.px)
                            color(Color(Palette.TEXT_MUTED))
                        }
                    }) {
                        Text(
                            if (lastRun != null) {
                                "Última limpieza: ${formatDateTime(lastRun)} · ${current.cleanup.lastDeletedCount} película(s) eliminada(s)"
                            } else {
                                "Última limpieza: sin ejecuciones registradas desde el arranque"
                            }
                        )
                    }
                }
            }

            // Section 4: Live Log Console & SSE
            ConfigSection(
                title = "Consola de Logs & SSE",
                subtitle = "Límites del buffer circular en memoria y del stream de eventos hacia navegadores."
            ) {
                Div({ classes("mn-grid-3") }) {
                    TextField(
                        label = "Buffer en memoria (líneas)",
                        value = draft.logsBufferSize,
                        hint = "Rango: 50 – 2000 líneas retenidas",
                        error = if (!validBufferSize) "Entero entre 50 y 2000" else null,
                        meta = meta["logs_buffer_size"],
                        disabledInput = busy || current == null,
                        inputMode = "numeric",
                        onChange = { draft = draft.copy(logsBufferSize = it) }
                    )

                    TextField(
                        label = "Máximo clientes SSE",
                        value = draft.logsMaxSseClients,
                        hint = "Conexiones simultáneas al stream (1 – 50)",
                        error = if (!validMaxClients) "Entero entre 1 y 50" else null,
                        meta = meta["logs_max_sse_clients"],
                        disabledInput = busy || current == null,
                        inputMode = "numeric",
                        onChange = { draft = draft.copy(logsMaxSseClients = it) }
                    )

                    TextField(
                        label = "Heartbeat SSE (seg)",
                        value = draft.logsSseHeartbeatSec,
                        hint = "Keep-alive ping anti-timeout (1 – 120 seg)",
                        error = if (!validHeartbeatSec) "Entero entre 1 y 120 seg" else null,
                        meta = meta["logs_sse_heartbeat_ms"],
                        disabledInput = busy || current == null,
                        inputMode = "numeric",
                        onChange = { draft = draft.copy(logsSseHeartbeatSec = it) }
                    )
                }
            }

            // Section 4: Bootstrap / Read-only environment parameters
            if (current != null) {
                val boot = current.bootstrap
                ConfigSection(
                    title = "Parámetros de Arranque (Solo lectura)",
                    subtitle = "Configurados por variables de entorno al iniciar el contenedor; requieren reinicio para cambiar.",
                    headerExtra = {
                        StatusPill(
                            text = "ENV / BOOTSTRAP",
                            fg = Palette.TEXT_MUTED,
                            bg = Palette.BG_ELEVATED,
                            border = Palette.BORDER_SUBTLE
                        )
                    }
                ) {
                    Div({ classes("mn-grid-4") }) {
                        ReadOnlyItem("Versión", boot.appVersion)
                        ReadOnlyItem("Puerto HTTP", boot.serverPort.toString())
                        ReadOnlyItem("HTTP Connect Timeout", "${boot.apiConnectTimeoutMs} ms")
                        ReadOnlyItem("HTTP Read Timeout", "${boot.apiReadTimeoutMs} ms")
                        ReadOnlyItem("Scheduler Pool Size", boot.schedulingPoolSize.toString())
                        ReadOnlyItem("Hikari Max Pool", boot.hikariMaxPoolSize.toString())
                        ReadOnlyItem("Hikari Min Idle", boot.hikariMinIdle.toString())
                        ReadOnlyItem("Backfill Initial Delay", "${boot.backfillInitialDelayMs} ms")
                        ReadOnlyItem("Cleanup Initial Delay", "${boot.cleanupInitialDelayMs} ms")
                    }
                    Div({
                        style {
                            property("margin-top", "12px")
                            padding(10.px, 12.px)
                            backgroundColor(Color(Palette.BG_CANVAS))
                            property("border", "1px solid ${Palette.BORDER_SUBTLE}")
                            property("border-radius", "6px")
                            display(DisplayStyle.Flex)
                            flexDirection(FlexDirection.Column)
                            gap(4.px)
                        }
                    }) {
                        Span({
                            style {
                                fontSize(12.px)
                                fontWeight(600)
                                color(Color(Palette.TEXT_MUTED))
                                property("text-transform", "uppercase")
                                property("letter-spacing", "0.05em")
                            }
                        }) {
                            Text("CORS Allowed Origins")
                        }
                        Span({
                            style {
                                property("font-family", Palette.FONT_MONO)
                                fontSize(13.px)
                                color(Color(Palette.TEXT_SECONDARY))
                                property("word-break", "break-all")
                            }
                        }) {
                            Text(boot.corsAllowedOrigins.ifBlank { "—" })
                        }
                    }
                }
            }
        }
    }
}

private data class Quad(val fg: String, val bg: String, val border: String, val label: String)

@Composable
private fun ConfigSection(
    title: String,
    subtitle: String,
    headerExtra: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Div({
        classes("mn-card")
        style {
            padding(18.px, 20.px)
            display(DisplayStyle.Flex)
            flexDirection(FlexDirection.Column)
            gap(16.px)
        }
    }) {
        Div({
            style {
                display(DisplayStyle.Flex)
                alignItems(AlignItems.Center)
                justifyContent(JustifyContent.SpaceBetween)
                flexWrap(FlexWrap.Wrap)
                gap(10.px)
                property("padding-bottom", "12px")
                property("border-bottom", "1px solid ${Palette.BORDER_SUBTLE}")
            }
        }) {
            Div({
                style {
                    display(DisplayStyle.Flex)
                    flexDirection(FlexDirection.Column)
                    gap(3.px)
                }
            }) {
                Span({
                    style {
                        fontSize(16.px)
                        fontWeight(600)
                        property("letter-spacing", "-0.015em")
                        color(Color(Palette.TEXT_PRIMARY))
                    }
                }) {
                    Text(title)
                }
                Span({
                    style {
                        fontSize(13.px)
                        color(Color(Palette.TEXT_SECONDARY))
                    }
                }) {
                    Text(subtitle)
                }
            }
            headerExtra?.invoke()
        }
        content()
    }
}

@Composable
private fun TextField(
    label: String,
    value: String,
    hint: String,
    error: String?,
    meta: SettingMetaDto?,
    disabledInput: Boolean,
    inputMode: String? = null,
    placeholderText: String? = null,
    onChange: (String) -> Unit
) {
    Div({
        style {
            display(DisplayStyle.Flex)
            flexDirection(FlexDirection.Column)
            gap(6.px)
        }
    }) {
        FieldLabelRow(label = label, meta = meta)
        Input(type = InputType.Text) {
            classes("mn-input")
            value(value)
            if (inputMode != null) attr("inputmode", inputMode)
            if (placeholderText != null) placeholder(placeholderText)
            if (disabledInput) disabled()
            style {
                width(100.percent)
                padding(9.px, 11.px)
                property("font-family", Palette.FONT_MONO)
                fontSize(14.px)
                property("font-variant-numeric", "tabular-nums")
                if (error != null) {
                    property("border-color", Palette.RED_BORDER)
                }
            }
            onInput { ev -> onChange(ev.value) }
        }
        Span({
            style {
                fontSize(12.px)
                property("line-height", "1.45")
                color(Color(if (error != null) Palette.RED else Palette.TEXT_MUTED))
            }
        }) {
            val formattedDefault = meta?.defaultValue?.takeIf { it.isNotBlank() }?.let { raw ->
                when {
                    label.contains("(seg)") -> raw.toLongOrNull()?.let { "${it / 1000L}s" } ?: raw
                    label.contains("(horas)") -> raw.toLongOrNull()?.let { "${it / 3_600_000L}h" } ?: raw
                    else -> raw
                }
            }
            val detail = when {
                error != null -> error
                meta?.updatedAt != null -> "$hint · act. ${formatDateTime(meta.updatedAt)}"
                formattedDefault != null -> "$hint · default: $formattedDefault"
                else -> hint
            }
            Text(detail)
        }
    }
}

@Composable
private fun ToggleField(
    label: String,
    description: String,
    enabled: Boolean,
    activeLabel: String,
    inactiveLabel: String,
    meta: SettingMetaDto?,
    disabledInput: Boolean,
    onToggle: () -> Unit
) {
    Div({
        style {
            display(DisplayStyle.Flex)
            flexDirection(FlexDirection.Column)
            gap(6.px)
        }
    }) {
        FieldLabelRow(label = label, meta = meta)
        Button({
            classes("mn-btn")
            if (disabledInput) disabled()
            style {
                width(100.percent)
                padding(8.px, 12.px)
                display(DisplayStyle.Flex)
                alignItems(AlignItems.Center)
                justifyContent(JustifyContent.SpaceBetween)
                if (enabled) {
                    backgroundColor(Color(Palette.EMERALD_BG))
                    color(Color(Palette.EMERALD))
                    property("border-color", Palette.EMERALD_BORDER)
                } else {
                    backgroundColor(Color(Palette.AMBER_BG))
                    color(Color(Palette.AMBER))
                    property("border-color", Palette.AMBER_BORDER)
                }
            }
            onClick { onToggle() }
        }) {
            Span({
                style {
                    property("font-family", Palette.FONT_MONO)
                    fontWeight(600)
                    fontSize(13.px)
                }
            }) {
                Text(if (enabled) "● $activeLabel" else "○ $inactiveLabel")
            }
            Span({
                style {
                    fontSize(12.px)
                    color(Color(Palette.TEXT_SECONDARY))
                }
            }) {
                Text("Click para cambiar")
            }
        }
        Span({
            style {
                fontSize(12.px)
                property("line-height", "1.45")
                color(Color(Palette.TEXT_MUTED))
            }
        }) {
            val suffix = if (meta?.updatedAt != null) " · act. ${formatDateTime(meta.updatedAt)}" else ""
            Text("$description$suffix")
        }
    }
}

@Composable
private fun FieldLabelRow(label: String, meta: SettingMetaDto?) {
    Div({
        style {
            display(DisplayStyle.Flex)
            alignItems(AlignItems.Center)
            justifyContent(JustifyContent.SpaceBetween)
            gap(8.px)
        }
    }) {
        Span({
            style {
                fontSize(13.px)
                fontWeight(600)
                color(Color(Palette.TEXT_SECONDARY))
            }
        }) {
            Text(label)
        }
        if (meta != null) {
            val isDb = meta.source == "DATABASE"
            StatusPill(
                text = if (isDb) "DB" else "DEFAULT",
                fg = if (isDb) Palette.SKY else Palette.TEXT_MUTED,
                bg = if (isDb) Palette.SKY_BG else Palette.BG_ELEVATED,
                border = if (isDb) Palette.SKY_BORDER else Palette.BORDER_SUBTLE
            )
        }
    }
}

@Composable
private fun ReadOnlyItem(label: String, value: String) {
    Div({
        style {
            backgroundColor(Color(Palette.BG_CANVAS))
            property("border", "1px solid ${Palette.BORDER_SUBTLE}")
            property("border-radius", "6px")
            padding(11.px, 13.px)
            display(DisplayStyle.Flex)
            flexDirection(FlexDirection.Column)
            gap(4.px)
        }
    }) {
        Span({
            style {
                fontSize(12.px)
                fontWeight(500)
                color(Color(Palette.TEXT_MUTED))
                property("text-transform", "uppercase")
                property("letter-spacing", "0.05em")
            }
        }) {
            Text(label)
        }
        Span({
            style {
                property("font-family", Palette.FONT_MONO)
                fontSize(14.px)
                fontWeight(600)
                property("font-variant-numeric", "tabular-nums")
                color(Color(Palette.TEXT_PRIMARY))
            }
        }) {
            Text(value)
        }
    }
}
