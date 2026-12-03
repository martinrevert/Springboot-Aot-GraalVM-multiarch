package ar.com.martinrevert.movienotifier.web.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import ar.com.martinrevert.movienotifier.web.api.ApiClient
import ar.com.martinrevert.movienotifier.web.api.DashboardSummaryDto
import ar.com.martinrevert.movienotifier.web.components.AppLayout
import ar.com.martinrevert.movienotifier.web.components.LastMulticastCard
import ar.com.martinrevert.movienotifier.web.components.LogConsole
import ar.com.martinrevert.movienotifier.web.components.MetricCard
import ar.com.martinrevert.movienotifier.web.components.MinRatingCard
import ar.com.martinrevert.movienotifier.web.theme.Palette
import ar.com.martinrevert.movienotifier.web.theme.formatDateTime
import ar.com.martinrevert.movienotifier.web.theme.formatRating
import ar.com.martinrevert.movienotifier.web.theme.formatUptime
import com.varabyte.kobweb.core.Page
import kotlinx.browser.document
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.web.attributes.disabled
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
import org.jetbrains.compose.web.css.px
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.H1
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text

@Page("/")
@Composable
fun HomePage() {
    val scope = rememberCoroutineScope()
    var summary by remember { mutableStateOf<DashboardSummaryDto?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var savingRating by remember { mutableStateOf(false) }
    var ratingFeedback by remember { mutableStateOf<String?>(null) }
    var ratingFeedbackError by remember { mutableStateOf(false) }

    suspend fun refreshDashboard(silent: Boolean = false) {
        if (!silent) loading = true
        try {
            summary = ApiClient.getDashboard()
            loadError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            loadError = e.message ?: "No se pudo conectar con el servicio"
        }
        loading = false
    }

    LaunchedEffect(Unit) {
        refreshDashboard(silent = false)
        while (true) {
            delay(15_000)
            val isHidden = document.asDynamic().hidden == true
            if (!isHidden) {
                refreshDashboard(silent = true)
            }
        }
    }

    val currentSummary = summary
    val headerStatus = when {
        loadError != null -> "DOWN"
        currentSummary != null -> currentSummary.status
        loading -> "LOADING"
        else -> "DOWN"
    }

    AppLayout(
        serviceStatus = headerStatus,
        version = summary?.version
    ) {
        Div({
            style {
                display(DisplayStyle.Flex)
                flexDirection(FlexDirection.Column)
                gap(20.px)
            }
        }) {
            // Page header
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
                        Text("Dashboard")
                    }
                    Span({
                        style {
                            fontSize(14.px)
                            color(Color(Palette.TEXT_SECONDARY))
                        }
                    }) {
                        val polling = summary?.polling
                        val subtitle = when {
                            polling?.lastPollAt != null ->
                                "Último poll: ${formatDateTime(polling.lastPollAt)} (${polling.lastStatus} · ${polling.lastDurationMs}ms)"
                            loading -> "Cargando estado del servicio..."
                            else -> "Estado en tiempo real del servicio"
                        }
                        Text(subtitle)
                    }
                }

                Button({
                    classes("mn-btn")
                    if (loading) disabled()
                    style {
                        padding(8.px, 15.px)
                    }
                    onClick {
                        scope.launch { refreshDashboard(silent = false) }
                    }
                }) {
                    Text(if (loading) "Actualizando..." else "Actualizar")
                }
            }

            if (loadError != null) {
                Div({
                    style {
                        backgroundColor(Color(Palette.RED_BG))
                        property("border", "1px solid ${Palette.RED_BORDER}")
                        property("border-radius", "8px")
                        padding(10.px, 14.px)
                        property("font-family", Palette.FONT_MONO)
                        fontSize(13.px)
                        color(Color(Palette.RED))
                    }
                }) {
                    Text("Error cargando dashboard: $loadError")
                }
            }

            val data = summary ?: DashboardSummaryDto()
            val hasData = summary != null

            // KPI row (4 cards)
            Div({ classes("mn-grid-4") }) {
                val serviceUp = loadError == null && hasData && !data.polling.lastStatus.equals("ERROR", ignoreCase = true)
                val pollingPaused = hasData && !data.polling.enabled
                val serviceBadgeText = when {
                    loadError != null -> "DOWN"
                    !hasData -> "LOADING"
                    pollingPaused -> "PAUSED"
                    else -> data.status
                }
                val (badgeFg, badgeBg, badgeBorder) = when {
                    loadError != null || (hasData && !serviceUp) ->
                        Triple(Palette.RED, Palette.RED_BG, Palette.RED_BORDER)
                    !hasData || pollingPaused ->
                        Triple(Palette.AMBER, Palette.AMBER_BG, Palette.AMBER_BORDER)
                    else ->
                        Triple(Palette.EMERALD, Palette.EMERALD_BG, Palette.EMERALD_BORDER)
                }
                MetricCard(
                    label = "Servicio",
                    value = if (hasData) formatUptime(data.uptimeSeconds) else "—",
                    subtitle = if (hasData) {
                        val pollingLabel = if (data.polling.enabled) {
                            "Polling cada ${data.polling.intervalMs / 1000}s"
                        } else {
                            "Polling pausado"
                        }
                        "$pollingLabel · chequeadas ${data.polling.lastCheckedCount} · nuevas ${data.polling.lastNotifiedCount}"
                    } else if (loadError != null) {
                        "Sin conexión con el servicio"
                    } else {
                        "Cargando métricas..."
                    },
                    badgeText = serviceBadgeText,
                    badgeColor = badgeFg,
                    badgeBg = badgeBg,
                    badgeBorder = badgeBorder
                )

                MetricCard(
                    label = "Suscriptores",
                    value = if (hasData) data.subscriberCount.toString() else "—",
                    subtitle = "Tokens FCM registrados para envíos multicast"
                )

                MetricCard(
                    label = "Películas",
                    value = if (hasData) data.totalMoviesCount.toString() else "—",
                    subtitle = if (hasData) {
                        "${data.notifiedMoviesCount} notificadas · ${data.skippedMoviesCount} descartadas"
                    } else {
                        "Esperando respuesta del servicio"
                    }
                )

                MinRatingCard(
                    config = data.ratingConfig,
                    saving = savingRating || !hasData,
                    feedback = ratingFeedback,
                    isError = ratingFeedbackError,
                    onSave = { nextRating ->
                        scope.launch {
                            savingRating = true
                            ratingFeedback = null
                            ratingFeedbackError = false
                            try {
                                val updated = ApiClient.updateMinRating(nextRating)
                                summary = (summary ?: DashboardSummaryDto()).copy(ratingConfig = updated)
                                ratingFeedback = "Guardado (${formatRating(updated.minRating)})"
                                ratingFeedbackError = false
                            } catch (e: CancellationException) {
                                throw e
                            } catch (err: Throwable) {
                                ratingFeedback = err.message ?: "Error al guardar"
                                ratingFeedbackError = true
                            } finally {
                                savingRating = false
                            }
                        }
                    }
                )
            }

            // Last multicast card
            LastMulticastCard(lastMulticast = data.lastMulticast)

            // Rotating online logs console
            LogConsole()
        }
    }
}
