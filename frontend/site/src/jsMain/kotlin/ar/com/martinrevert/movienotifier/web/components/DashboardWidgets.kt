package ar.com.martinrevert.movienotifier.web.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ar.com.martinrevert.movienotifier.web.api.LastMulticastDto
import ar.com.martinrevert.movienotifier.web.api.MinRatingConfigDto
import ar.com.martinrevert.movienotifier.web.theme.Palette
import ar.com.martinrevert.movienotifier.web.theme.formatDateTime
import ar.com.martinrevert.movienotifier.web.theme.formatRating
import org.jetbrains.compose.web.attributes.InputType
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
import org.jetbrains.compose.web.css.padding
import org.jetbrains.compose.web.css.px
import org.jetbrains.compose.web.css.width
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Img
import org.jetbrains.compose.web.dom.Input
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text
import kotlin.math.roundToInt

@Composable
fun MetricCard(
    label: String,
    value: String,
    subtitle: String,
    badgeText: String? = null,
    badgeColor: String = Palette.EMERALD,
    badgeBg: String = Palette.EMERALD_BG,
    badgeBorder: String = Palette.EMERALD_BORDER
) {
    Div({
        classes("mn-card")
        style {
            padding(16.px, 18.px)
            display(DisplayStyle.Flex)
            flexDirection(FlexDirection.Column)
            justifyContent(JustifyContent.SpaceBetween)
            gap(10.px)
        }
    }) {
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
                    fontSize(12.px)
                    fontWeight(600)
                    color(Color(Palette.TEXT_SECONDARY))
                    property("text-transform", "uppercase")
                    property("letter-spacing", "0.06em")
                }
            }) {
                Text(label)
            }
            if (badgeText != null) {
                StatusPill(text = badgeText, fg = badgeColor, bg = badgeBg, border = badgeBorder)
            }
        }

        Div({
            style {
                property("font-family", Palette.FONT_MONO)
                fontSize(30.px)
                fontWeight(700)
                property("letter-spacing", "-0.03em")
                property("line-height", "1.15")
                property("font-variant-numeric", "tabular-nums")
                color(Color(Palette.TEXT_PRIMARY))
            }
        }) {
            Text(value)
        }

        Div({
            style {
                fontSize(13.px)
                color(Color(Palette.TEXT_MUTED))
                property("line-height", "1.45")
            }
        }) {
            Text(subtitle)
        }
    }
}

@Composable
fun MinRatingCard(
    config: MinRatingConfigDto,
    saving: Boolean,
    feedback: String?,
    isError: Boolean,
    onSave: (Double) -> Unit
) {
    var draftText by remember { mutableStateOf(formatRating(config.minRating)) }

    LaunchedEffect(config.minRating) {
        draftText = formatRating(config.minRating)
    }

    val parsedDraft = draftText.trim().replace(',', '.').toDoubleOrNull()
    val validDraft = parsedDraft != null && parsedDraft.isFinite() && parsedDraft in 0.0..10.0
    val roundedDraft = if (validDraft) (parsedDraft * 10.0).roundToInt() / 10.0 else null
    val hasChanges = validDraft && roundedDraft != null && roundedDraft != ((config.minRating * 10.0).roundToInt() / 10.0)

    Div({
        classes("mn-card")
        style {
            padding(16.px, 18.px)
            display(DisplayStyle.Flex)
            flexDirection(FlexDirection.Column)
            justifyContent(JustifyContent.SpaceBetween)
            gap(10.px)
        }
    }) {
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
                    fontSize(12.px)
                    fontWeight(600)
                    color(Color(Palette.TEXT_SECONDARY))
                    property("text-transform", "uppercase")
                    property("letter-spacing", "0.06em")
                }
            }) {
                Text("Rating mínimo")
            }
            StatusPill(
                text = if (config.source == "DATABASE") "DB" else "DEFAULT",
                fg = if (config.source == "DATABASE") Palette.SKY else Palette.TEXT_MUTED,
                bg = if (config.source == "DATABASE") Palette.SKY_BG else Palette.BG_ELEVATED,
                border = if (config.source == "DATABASE") Palette.SKY_BORDER else Palette.BORDER_SUBTLE
            )
        }

        Div({
            style {
                display(DisplayStyle.Flex)
                alignItems(AlignItems.Center)
                gap(6.px)
            }
        }) {
            Button({
                classes("mn-btn")
                if (saving) disabled()
                style {
                    padding(6.px, 10.px)
                    property("font-family", Palette.FONT_MONO)
                }
                onClick {
                    val base = if (validDraft) parsedDraft else config.minRating
                    val next = ((base - 0.1).coerceIn(0.0, 10.0) * 10.0).roundToInt() / 10.0
                    draftText = formatRating(next)
                }
            }) {
                Text("−")
            }

            Input(type = InputType.Text) {
                classes("mn-input")
                value(draftText)
                attr("inputmode", "decimal")
                attr("aria-label", "Rating mínimo aceptado")
                if (saving) disabled()
                style {
                    width(74.px)
                    padding(6.px, 8.px)
                    property("font-family", Palette.FONT_MONO)
                    fontSize(16.px)
                    fontWeight(600)
                    property("font-variant-numeric", "tabular-nums")
                    property("text-align", "center")
                }
                onInput { ev ->
                    draftText = ev.value
                }
            }

            Button({
                classes("mn-btn")
                if (saving) disabled()
                style {
                    padding(6.px, 10.px)
                    property("font-family", Palette.FONT_MONO)
                }
                onClick {
                    val base = if (validDraft) parsedDraft else config.minRating
                    val next = ((base + 0.1).coerceIn(0.0, 10.0) * 10.0).roundToInt() / 10.0
                    draftText = formatRating(next)
                }
            }) {
                Text("+")
            }

            Button({
                classes("mn-btn")
                if (saving || !hasChanges) disabled()
                style {
                    padding(6.px, 12.px)
                    property("margin-left", "auto")
                    if (hasChanges && !saving) {
                        backgroundColor(Color(Palette.EMERALD_BG))
                        color(Color(Palette.EMERALD))
                        property("border-color", Palette.EMERALD_BORDER)
                    }
                }
                onClick {
                    if (roundedDraft != null && validDraft) {
                        onSave(roundedDraft)
                    }
                }
            }) {
                Text(if (saving) "..." else "Guardar")
            }
        }

        Div({
            style {
                fontSize(13.px)
                property("line-height", "1.45")
                color(
                    Color(
                        when {
                            !validDraft -> Palette.RED
                            feedback != null && isError -> Palette.RED
                            feedback != null -> Palette.EMERALD
                            else -> Palette.TEXT_MUTED
                        }
                    )
                )
            }
        }) {
            val text = when {
                !validDraft -> "Valor válido: 0.0 a 10.0"
                feedback != null -> feedback
                config.updatedAt != null -> "Actualizado: ${formatDateTime(config.updatedAt)}"
                else -> "Umbral IMDb (idioma en)"
            }
            Text(text)
        }
    }
}

@Composable
fun LastMulticastCard(lastMulticast: LastMulticastDto?) {
    Div({
        classes("mn-card")
        style {
            padding(18.px, 20.px)
            display(DisplayStyle.Flex)
            flexDirection(FlexDirection.Column)
            gap(14.px)
        }
    }) {
        // Header
        Div({
            style {
                display(DisplayStyle.Flex)
                alignItems(AlignItems.Center)
                justifyContent(JustifyContent.SpaceBetween)
                flexWrap(FlexWrap.Wrap)
                gap(8.px)
            }
        }) {
            Span({
                style {
                    fontSize(12.px)
                    fontWeight(600)
                    color(Color(Palette.TEXT_SECONDARY))
                    property("text-transform", "uppercase")
                    property("letter-spacing", "0.06em")
                }
            }) {
                Text("Último envío Multicast FCM")
            }

            if (lastMulticast != null) {
                val (fg, bg, border) = multicastStatusColors(lastMulticast.status)
                Div({
                    style {
                        display(DisplayStyle.Flex)
                        alignItems(AlignItems.Center)
                        gap(10.px)
                    }
                }) {
                    Span({
                        style {
                            property("font-family", Palette.FONT_MONO)
                            fontSize(12.px)
                            property("font-variant-numeric", "tabular-nums")
                            color(Color(Palette.TEXT_MUTED))
                        }
                    }) {
                        Text(formatDateTime(lastMulticast.sentAt))
                    }
                    StatusPill(text = lastMulticast.status, fg = fg, bg = bg, border = border)
                }
            }
        }

        if (lastMulticast == null) {
            Div({
                style {
                    padding(18.px, 0.px)
                    fontSize(13.px)
                    color(Color(Palette.TEXT_MUTED))
                }
            }) {
                Text("Todavía no se registró ningún envío multicast desde el servicio.")
            }
        } else {
            Div({
                style {
                    display(DisplayStyle.Flex)
                    alignItems(AlignItems.Center)
                    justifyContent(JustifyContent.SpaceBetween)
                    flexWrap(FlexWrap.Wrap)
                    gap(18.px)
                }
            }) {
                // Movie info
                Div({
                    style {
                        display(DisplayStyle.Flex)
                        alignItems(AlignItems.Center)
                        gap(14.px)
                        property("min-width", "260px")
                        property("flex", "1")
                    }
                }) {
                    if (!lastMulticast.posterUrl.isNullOrBlank()) {
                        Img(src = lastMulticast.posterUrl, alt = lastMulticast.movieTitle) {
                            style {
                                width(48.px)
                                property("height", "72px")
                                property("object-fit", "cover")
                                property("border-radius", "6px")
                                property("border", "1px solid ${Palette.BORDER_SUBTLE}")
                                property("flex-shrink", "0")
                            }
                        }
                    } else {
                        Div({
                            style {
                                width(48.px)
                                property("height", "72px")
                                backgroundColor(Color(Palette.BG_ELEVATED))
                                property("border-radius", "6px")
                                property("border", "1px solid ${Palette.BORDER_SUBTLE}")
                                display(DisplayStyle.Flex)
                                alignItems(AlignItems.Center)
                                justifyContent(JustifyContent.Center)
                                property("font-family", Palette.FONT_MONO)
                                fontSize(12.px)
                                fontWeight(600)
                                color(Color(Palette.TEXT_MUTED))
                                property("flex-shrink", "0")
                            }
                        }) {
                            Text("FCM")
                        }
                    }

                    Div({
                        style {
                            display(DisplayStyle.Flex)
                            flexDirection(FlexDirection.Column)
                            gap(6.px)
                        }
                    }) {
                        Div({
                            style {
                                display(DisplayStyle.Flex)
                                alignItems(AlignItems.Center)
                                flexWrap(FlexWrap.Wrap)
                                gap(8.px)
                            }
                        }) {
                            Span({
                                style {
                                    fontSize(18.px)
                                    fontWeight(700)
                                    property("letter-spacing", "-0.02em")
                                    color(Color(Palette.TEXT_PRIMARY))
                                }
                            }) {
                                Text(lastMulticast.movieTitle)
                            }
                            if (lastMulticast.rating != null) {
                                StatusPill(
                                    text = "★ ${formatRating(lastMulticast.rating)}",
                                    fg = Palette.AMBER,
                                    bg = Palette.AMBER_BG,
                                    border = Palette.AMBER_BORDER
                                )
                            }
                            if (lastMulticast.movieId != null) {
                                Span({
                                    style {
                                        property("font-family", Palette.FONT_MONO)
                                        fontSize(12.px)
                                        color(Color(Palette.TEXT_MUTED))
                                    }
                                }) {
                                    Text("#${lastMulticast.movieId}")
                                }
                            }
                        }

                        val meta = listOfNotNull(
                            lastMulticast.genres?.takeIf { it.isNotBlank() && it != "Unknown" },
                            lastMulticast.country?.takeIf { it.isNotBlank() && it != "Unknown" }
                        ).joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            Span({
                                style {
                                    fontSize(13.px)
                                    color(Color(Palette.TEXT_SECONDARY))
                                }
                            }) {
                                Text(meta)
                            }
                        }
                    }
                }

                // Delivery counters
                Div({
                    style {
                        display(DisplayStyle.Flex)
                        flexWrap(FlexWrap.Wrap)
                        gap(16.px)
                    }
                }) {
                    MiniStat("Objetivos", lastMulticast.totalTargets.toString(), Palette.TEXT_PRIMARY)
                    MiniStat("Exitosos", lastMulticast.successCount.toString(), Palette.EMERALD)
                    MiniStat(
                        "Fallidos",
                        lastMulticast.failureCount.toString(),
                        if (lastMulticast.failureCount > 0) Palette.RED else Palette.TEXT_MUTED
                    )
                    MiniStat(
                        "Depurados",
                        lastMulticast.invalidTokensRemoved.toString(),
                        if (lastMulticast.invalidTokensRemoved > 0) Palette.AMBER else Palette.TEXT_MUTED
                    )
                    MiniStat("Latencia", "${lastMulticast.durationMs}ms", Palette.TEXT_SECONDARY)
                }
            }

            if (!lastMulticast.errorSummary.isNullOrBlank()) {
                Div({
                    style {
                        backgroundColor(Color(Palette.RED_BG))
                        property("border", "1px solid ${Palette.RED_BORDER}")
                        property("border-radius", "6px")
                        padding(10.px, 14.px)
                        property("font-family", Palette.FONT_MONO)
                        fontSize(13.px)
                        color(Color(Palette.RED))
                    }
                }) {
                    Text(lastMulticast.errorSummary)
                }
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, valueColor: String) {
    Div({
        style {
            display(DisplayStyle.Flex)
            flexDirection(FlexDirection.Column)
            gap(3.px)
            property("min-width", "70px")
        }
    }) {
        Span({
            style {
                fontSize(12.px)
                color(Color(Palette.TEXT_MUTED))
            }
        }) {
            Text(label)
        }
        Span({
            style {
                property("font-family", Palette.FONT_MONO)
                fontSize(16.px)
                fontWeight(600)
                property("font-variant-numeric", "tabular-nums")
                color(Color(valueColor))
            }
        }) {
            Text(value)
        }
    }
}

@Composable
fun StatusPill(text: String, fg: String, bg: String, border: String) {
    Span({
        style {
            display(DisplayStyle.InlineBlock)
            property("font-family", Palette.FONT_MONO)
            fontSize(12.px)
            fontWeight(600)
            property("letter-spacing", "0.02em")
            color(Color(fg))
            backgroundColor(Color(bg))
            property("border", "1px solid $border")
            property("border-radius", "999px")
            padding(3.px, 9.px)
            property("white-space", "nowrap")
        }
    }) {
        Text(text)
    }
}

private fun multicastStatusColors(status: String): Triple<String, String, String> = when (status.uppercase()) {
    "SUCCESS" -> Triple(Palette.EMERALD, Palette.EMERALD_BG, Palette.EMERALD_BORDER)
    "PARTIAL" -> Triple(Palette.AMBER, Palette.AMBER_BG, Palette.AMBER_BORDER)
    "FAILED" -> Triple(Palette.RED, Palette.RED_BG, Palette.RED_BORDER)
    else -> Triple(Palette.TEXT_SECONDARY, Palette.BG_ELEVATED, Palette.BORDER_SUBTLE)
}
