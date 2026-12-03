package ar.com.martinrevert.movienotifier.web.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ar.com.martinrevert.movienotifier.web.api.ApiClient
import ar.com.martinrevert.movienotifier.web.api.LogEntryDto
import ar.com.martinrevert.movienotifier.web.theme.Palette
import ar.com.martinrevert.movienotifier.web.theme.formatLogTime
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
import org.jetbrains.compose.web.css.height
import org.jetbrains.compose.web.css.justifyContent
import org.jetbrains.compose.web.css.padding
import org.jetbrains.compose.web.css.px
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text
import org.w3c.dom.HTMLDivElement

private const val MAX_VISIBLE_LOGS = 400

@Composable
fun LogConsole() {
    var logs by remember { mutableStateOf<List<LogEntryDto>>(emptyList()) }
    var connected by remember { mutableStateOf(false) }
    var levelFilter by remember { mutableStateOf("ALL") }
    var autoScroll by remember { mutableStateOf(true) }
    var scrollContainer by remember { mutableStateOf<HTMLDivElement?>(null) }

    DisposableEffect(Unit) {
        val closeStream = ApiClient.openLogStream(
            onConnected = { connected = true },
            onLog = { entry ->
                connected = true
                logs = appendRotating(logs, entry)
            },
            onDisconnected = { connected = false }
        )
        onDispose { closeStream() }
    }

    val filtered = remember(logs, levelFilter) {
        if (levelFilter == "ALL") logs else logs.filter { it.level.equals(levelFilter, ignoreCase = true) }
    }

    LaunchedEffect(filtered.size, filtered.lastOrNull()?.seq, autoScroll) {
        if (autoScroll) {
            scrollContainer?.let { el ->
                el.scrollTop = el.scrollHeight.toDouble()
            }
        }
    }

    Div({
        classes("mn-card")
        style {
            property("overflow", "hidden")
            display(DisplayStyle.Flex)
            flexDirection(FlexDirection.Column)
        }
    }) {
        // Console header toolbar
        Div({
            style {
                padding(12.px, 16.px)
                backgroundColor(Color(Palette.BG_SURFACE))
                property("border-bottom", "1px solid ${Palette.BORDER_SUBTLE}")
                display(DisplayStyle.Flex)
                alignItems(AlignItems.Center)
                justifyContent(JustifyContent.SpaceBetween)
                flexWrap(FlexWrap.Wrap)
                gap(10.px)
            }
        }) {
            Div({
                style {
                    display(DisplayStyle.Flex)
                    alignItems(AlignItems.Center)
                    gap(10.px)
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
                    Text("Consola de logs")
                }

                StatusPill(
                    text = if (connected) "● LIVE" else "○ RECONECTANDO",
                    fg = if (connected) Palette.EMERALD else Palette.AMBER,
                    bg = if (connected) Palette.EMERALD_BG else Palette.AMBER_BG,
                    border = if (connected) Palette.EMERALD_BORDER else Palette.AMBER_BORDER
                )

                Span({
                    style {
                        property("font-family", Palette.FONT_MONO)
                        fontSize(12.px)
                        property("font-variant-numeric", "tabular-nums")
                        color(Color(Palette.TEXT_MUTED))
                    }
                }) {
                    Text("${filtered.size} / $MAX_VISIBLE_LOGS")
                }
            }

            Div({
                style {
                    display(DisplayStyle.Flex)
                    alignItems(AlignItems.Center)
                    flexWrap(FlexWrap.Wrap)
                    gap(6.px)
                }
            }) {
                listOf("ALL", "INFO", "WARN", "ERROR").forEach { level ->
                    val selected = levelFilter == level
                    Button({
                        classes("mn-btn")
                        style {
                            padding(5.px, 10.px)
                            property("font-family", Palette.FONT_MONO)
                            fontSize(12.px)
                            if (selected) {
                                backgroundColor(Color("#24242C"))
                                property("border-color", Palette.BORDER_STRONG)
                                color(Color(Palette.TEXT_PRIMARY))
                            } else {
                                backgroundColor(Color("transparent"))
                                color(Color(Palette.TEXT_MUTED))
                            }
                        }
                        onClick { levelFilter = level }
                    }) {
                        Text(level)
                    }
                }

                Button({
                    classes("mn-btn")
                    style {
                        padding(5.px, 11.px)
                        fontSize(12.px)
                        if (autoScroll) {
                            color(Color(Palette.EMERALD))
                            property("border-color", Palette.EMERALD_BORDER)
                            backgroundColor(Color(Palette.EMERALD_BG))
                        }
                    }
                    onClick { autoScroll = !autoScroll }
                }) {
                    Text(if (autoScroll) "Auto-scroll: ON" else "Auto-scroll: PAUSA")
                }

                Button({
                    classes("mn-btn")
                    style {
                        padding(5.px, 11.px)
                        fontSize(12.px)
                    }
                    onClick { logs = emptyList() }
                }) {
                    Text("Limpiar")
                }
            }
        }

        // Terminal output viewport
        Div({
            ref { element ->
                scrollContainer = element
                onDispose { scrollContainer = null }
            }
            style {
                height(380.px)
                property("overflow-y", "auto")
                backgroundColor(Color(Palette.BG_TERMINAL))
                padding(12.px, 16.px)
                property("font-family", Palette.FONT_MONO)
                fontSize(13.px)
                property("line-height", "1.65")
                property("font-variant-numeric", "tabular-nums")
            }
        }) {
            if (filtered.isEmpty()) {
                Div({
                    style {
                        color(Color(Palette.TEXT_MUTED))
                        padding(12.px, 2.px)
                    }
                }) {
                    Text(
                        if (connected) "Esperando eventos de log..." else "Conectando al stream /api/logs/stream..."
                    )
                }
            } else {
                filtered.forEach { entry ->
                    key("${entry.seq}-${entry.timestamp}") {
                        LogLineRow(entry)
                    }
                }
            }
        }
    }
}

@Composable
private fun LogLineRow(entry: LogEntryDto) {
    val levelColor = when (entry.level.uppercase()) {
        "ERROR" -> Palette.RED
        "WARN" -> Palette.AMBER
        "DEBUG" -> Palette.TEXT_MUTED
        else -> Palette.SKY
    }

    Div({
        classes("mn-log-line")
        style {
            display(DisplayStyle.Flex)
            alignItems(AlignItems.FlexStart)
            gap(10.px)
            padding(2.px, 4.px)
            property("border-radius", "4px")
        }
    }) {
        Span({
            style {
                color(Color(Palette.TEXT_MUTED))
                property("flex-shrink", "0")
            }
        }) {
            Text(formatLogTime(entry.timestamp))
        }

        Span({
            style {
                color(Color(levelColor))
                fontWeight(600)
                property("width", "44px")
                property("flex-shrink", "0")
            }
        }) {
            Text(entry.level.uppercase().take(5))
        }

        if (entry.logger.isNotBlank()) {
            Span({
                style {
                    color(Color(Palette.TEXT_SECONDARY))
                    property("max-width", "170px")
                    property("overflow", "hidden")
                    property("text-overflow", "ellipsis")
                    property("white-space", "nowrap")
                    property("flex-shrink", "0")
                }
            }) {
                Text(entry.logger)
            }
        }

        Span({
            style {
                color(Color(Palette.TEXT_PRIMARY))
                property("word-break", "break-word")
                property("white-space", "pre-wrap")
            }
        }) {
            Text(entry.message)
        }
    }
}

private fun appendRotating(current: List<LogEntryDto>, incoming: LogEntryDto): List<LogEntryDto> {
    if (current.isNotEmpty() && incoming.seq <= current.last().seq) {
        // Detect backend restart (sequence reset to 1 while timestamp moved forward).
        val last = current.last()
        if (incoming.seq <= last.seq && incoming.timestamp.isNotBlank() && last.timestamp.isNotBlank()
            && incoming.timestamp > last.timestamp
        ) {
            return listOf(incoming)
        }
        if (current.any { it.seq == incoming.seq }) {
            return current
        }
    }
    val updated = if (current.size >= MAX_VISIBLE_LOGS) {
        current.drop(current.size - MAX_VISIBLE_LOGS + 1) + incoming
    } else {
        current + incoming
    }
    return updated
}
