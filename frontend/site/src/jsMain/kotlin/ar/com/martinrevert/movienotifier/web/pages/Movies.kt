package ar.com.martinrevert.movienotifier.web.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ar.com.martinrevert.movienotifier.web.api.ApiClient
import ar.com.martinrevert.movienotifier.web.api.MovieTableRowDto
import ar.com.martinrevert.movienotifier.web.api.PagedMoviesDto
import ar.com.martinrevert.movienotifier.web.components.AppLayout
import ar.com.martinrevert.movienotifier.web.components.StatusPill
import ar.com.martinrevert.movienotifier.web.theme.Palette
import ar.com.martinrevert.movienotifier.web.theme.formatDateTime
import ar.com.martinrevert.movienotifier.web.theme.formatRating
import com.varabyte.kobweb.core.Page
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.jetbrains.compose.web.attributes.InputType
import org.jetbrains.compose.web.attributes.disabled
import org.jetbrains.compose.web.attributes.placeholder
import org.jetbrains.compose.web.attributes.selected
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
import org.jetbrains.compose.web.dom.Img
import org.jetbrains.compose.web.dom.Input
import org.jetbrains.compose.web.dom.Option
import org.jetbrains.compose.web.dom.Select
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Table
import org.jetbrains.compose.web.dom.Tbody
import org.jetbrains.compose.web.dom.Td
import org.jetbrains.compose.web.dom.Text
import org.jetbrains.compose.web.dom.Th
import org.jetbrains.compose.web.dom.Thead
import org.jetbrains.compose.web.dom.Tr

private const val PAGE_SIZE = 25

@Page("/movies")
@Composable
fun MoviesPage() {
    var searchInput by remember { mutableStateOf("") }
    var debouncedQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("ALL") }
    var sortOption by remember { mutableStateOf("notifiedAt:desc") }
    var page by remember { mutableStateOf(0) }

    var data by remember { mutableStateOf<PagedMoviesDto?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(searchInput) {
        delay(280)
        debouncedQuery = searchInput
        page = 0
    }

    LaunchedEffect(page, statusFilter, debouncedQuery, sortOption) {
        loading = true
        val parts = sortOption.split(":")
        val sortBy = parts.getOrElse(0) { "notifiedAt" }
        val sortDir = parts.getOrElse(1) { "desc" }
        try {
            data = ApiClient.getMovies(
                page = page,
                size = PAGE_SIZE,
                status = statusFilter,
                query = debouncedQuery,
                sortBy = sortBy,
                sortDir = sortDir
            )
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            error = e.message ?: "Error cargando películas"
        }
        loading = false
    }

    val headerStatus = when {
        error != null && data == null -> "DOWN"
        data != null -> "UP"
        loading -> "LOADING"
        else -> "DOWN"
    }

    AppLayout(serviceStatus = headerStatus) {
        Div({
            style {
                display(DisplayStyle.Flex)
                flexDirection(FlexDirection.Column)
                gap(18.px)
            }
        }) {
            // Header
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
                        Text("Películas")
                    }
                    Span({
                        style {
                            fontSize(14.px)
                            color(Color(Palette.TEXT_SECONDARY))
                        }
                    }) {
                        val summary = data
                        Text(
                            if (summary != null) {
                                "${summary.totalNotified + summary.totalSkipped} registradas · ${summary.totalNotified} notificadas · ${summary.totalSkipped} descartadas"
                            } else {
                                "Historial de películas evaluadas por el servicio"
                            }
                        )
                    }
                }
            }

            // Filter toolbar
            Div({
                style {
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
                        flexWrap(FlexWrap.Wrap)
                        gap(8.px)
                    }
                }) {
                    Input(type = InputType.Search) {
                        classes("mn-input")
                        value(searchInput)
                        placeholder("Buscar por título...")
                        style {
                            width(240.px)
                            padding(7.px, 11.px)
                        }
                        onInput { ev -> searchInput = ev.value }
                    }

                    listOf(
                        "ALL" to "Todas",
                        "NOTIFIED" to "Notificadas",
                        "SKIPPED" to "Descartadas"
                    ).forEach { (code, label) ->
                        val active = statusFilter == code
                        Button({
                            classes("mn-btn")
                            style {
                                padding(7.px, 12.px)
                                if (active) {
                                    backgroundColor(Color("#24242C"))
                                    property("border-color", Palette.BORDER_STRONG)
                                    color(Color(Palette.TEXT_PRIMARY))
                                } else {
                                    backgroundColor(Color(Palette.BG_SURFACE))
                                    color(Color(Palette.TEXT_SECONDARY))
                                }
                            }
                            onClick {
                                statusFilter = code
                                page = 0
                            }
                        }) {
                            Text(label)
                        }
                    }
                }

                Select({
                    classes("mn-input")
                    style {
                        padding(7.px, 11.px)
                        fontSize(13.px)
                    }
                    onChange { ev ->
                        sortOption = ev.value ?: "notifiedAt:desc"
                        page = 0
                    }
                }) {
                    SortOption("notifiedAt:desc", "Más recientes", sortOption)
                    SortOption("notifiedAt:asc", "Más antiguas", sortOption)
                    SortOption("rating:desc", "Mayor rating", sortOption)
                    SortOption("rating:asc", "Menor rating", sortOption)
                    SortOption("title:asc", "Título A–Z", sortOption)
                }
            }

            error?.let { errMsg ->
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
                    Text(errMsg)
                }
            }

            // Table container
            Div({
                classes("mn-card")
                style {
                    property("overflow", "hidden")
                }
            }) {
                Div({
                    style {
                        property("overflow-x", "auto")
                    }
                }) {
                    Table({
                        style {
                            width(100.percent)
                            property("border-collapse", "collapse")
                            fontSize(14.px)
                            property("line-height", "1.45")
                        }
                    }) {
                        Thead {
                            Tr({
                                style {
                                    property("border-bottom", "1px solid ${Palette.BORDER_SUBTLE}")
                                    backgroundColor(Color("rgba(255, 255, 255, 0.015)"))
                                }
                            }) {
                                TableHeader("Película")
                                TableHeader("Rating")
                                TableHeader("Idioma")
                                TableHeader("Géneros")
                                TableHeader("Estado")
                                TableHeader("Fecha")
                            }
                        }

                        Tbody {
                            val items = data?.items.orEmpty()
                            if (loading && items.isEmpty()) {
                                EmptyTableRow("Cargando películas...")
                            } else if (items.isEmpty()) {
                                EmptyTableRow("No se encontraron películas para el filtro actual.")
                            } else {
                                items.forEach { movie ->
                                    key(movie.movieId) {
                                        MovieRow(movie)
                                    }
                                }
                            }
                        }
                    }
                }

                // Pagination footer
                val current = data
                if (current != null && current.totalElements > 0) {
                    val from = minOf(current.page.toLong() * current.size + 1L, current.totalElements)
                    val to = minOf((current.page + 1L) * current.size.toLong(), current.totalElements)
                    Div({
                        style {
                            padding(12.px, 16.px)
                            display(DisplayStyle.Flex)
                            alignItems(AlignItems.Center)
                            justifyContent(JustifyContent.SpaceBetween)
                            flexWrap(FlexWrap.Wrap)
                            gap(10.px)
                            fontSize(13.px)
                            color(Color(Palette.TEXT_MUTED))
                        }
                    }) {
                        Span({
                            style {
                                property("font-family", Palette.FONT_MONO)
                                property("font-variant-numeric", "tabular-nums")
                            }
                        }) {
                            Text("Mostrando $from–$to de ${current.totalElements}")
                        }

                        Div({
                            style {
                                display(DisplayStyle.Flex)
                                alignItems(AlignItems.Center)
                                gap(8.px)
                            }
                        }) {
                            Button({
                                classes("mn-btn")
                                if (current.page <= 0 || loading) disabled()
                                style { padding(6.px, 12.px) }
                                onClick { if (page > 0) page -= 1 }
                            }) {
                                Text("Anterior")
                            }

                            Span({
                                style {
                                    property("font-family", Palette.FONT_MONO)
                                    property("font-variant-numeric", "tabular-nums")
                                    color(Color(Palette.TEXT_SECONDARY))
                                }
                            }) {
                                Text("${current.page + 1} / ${maxOf(1, current.totalPages)}")
                            }

                            Button({
                                classes("mn-btn")
                                if (current.page + 1 >= current.totalPages || loading) disabled()
                                style { padding(6.px, 12.px) }
                                onClick { page += 1 }
                            }) {
                                Text("Siguiente")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SortOption(value: String, label: String, current: String) {
    Option(value = value, attrs = { if (value == current) selected() }) {
        Text(label)
    }
}

@Composable
private fun TableHeader(label: String) {
    Th({
        style {
            padding(12.px, 14.px)
            property("text-align", "left")
            fontSize(12.px)
            fontWeight(600)
            color(Color(Palette.TEXT_SECONDARY))
            property("text-transform", "uppercase")
            property("letter-spacing", "0.06em")
            property("white-space", "nowrap")
        }
    }) {
        Text(label)
    }
}

@Composable
private fun EmptyTableRow(message: String) {
    Tr {
        Td({
            attr("colspan", "6")
            style {
                padding(32.px, 16.px)
                property("text-align", "center")
                color(Color(Palette.TEXT_MUTED))
                fontSize(13.px)
            }
        }) {
            Text(message)
        }
    }
}

@Composable
private fun MovieRow(movie: MovieTableRowDto) {
    Tr({ classes("mn-row") }) {
        // Title + poster + year/id
        Td({
            style {
                padding(11.px, 14.px)
                property("min-width", "240px")
            }
        }) {
            Div({
                style {
                    display(DisplayStyle.Flex)
                    alignItems(AlignItems.Center)
                    gap(10.px)
                }
            }) {
                if (!movie.posterUrl.isNullOrBlank()) {
                    Img(src = movie.posterUrl, alt = movie.title) {
                        style {
                            width(28.px)
                            property("height", "42px")
                            property("object-fit", "cover")
                            property("border-radius", "4px")
                            property("border", "1px solid ${Palette.BORDER_SUBTLE}")
                            property("flex-shrink", "0")
                        }
                    }
                }
                Div({
                    style {
                        display(DisplayStyle.Flex)
                        flexDirection(FlexDirection.Column)
                        gap(2.px)
                    }
                }) {
                    Span({
                        style {
                            fontWeight(600)
                            color(Color(Palette.TEXT_PRIMARY))
                        }
                    }) {
                        Text(movie.title)
                    }
                    Span({
                        style {
                            property("font-family", Palette.FONT_MONO)
                            fontSize(12.px)
                            color(Color(Palette.TEXT_MUTED))
                        }
                    }) {
                        val yearPart = movie.movieYear?.let { "$it · " } ?: ""
                        Text("$yearPart#${movie.movieId}")
                    }
                }
            }
        }

        // Rating
        Td({
            style {
                padding(11.px, 14.px)
                property("white-space", "nowrap")
            }
        }) {
            if (movie.rating != null) {
                StatusPill(
                    text = "★ ${formatRating(movie.rating)}",
                    fg = if (movie.notified) Palette.AMBER else Palette.TEXT_SECONDARY,
                    bg = if (movie.notified) Palette.AMBER_BG else Palette.BG_ELEVATED,
                    border = if (movie.notified) Palette.AMBER_BORDER else Palette.BORDER_SUBTLE
                )
            } else {
                Span({
                    style {
                        property("font-family", Palette.FONT_MONO)
                        color(Color(Palette.TEXT_MUTED))
                    }
                }) { Text("—") }
            }
        }

        // Language
        Td({
            style {
                padding(11.px, 14.px)
                property("font-family", Palette.FONT_MONO)
                fontSize(13.px)
                color(Color(Palette.TEXT_SECONDARY))
                property("text-transform", "uppercase")
            }
        }) {
            Text(movie.language?.takeIf { it.isNotBlank() } ?: "—")
        }

        // Genres
        Td({
            style {
                padding(11.px, 14.px)
                fontSize(13.px)
                color(Color(Palette.TEXT_SECONDARY))
                property("max-width", "240px")
            }
        }) {
            Text(movie.genres?.takeIf { it.isNotBlank() } ?: "—")
        }

        // Status
        Td({
            style {
                padding(11.px, 14.px)
                property("white-space", "nowrap")
            }
        }) {
            if (movie.notified) {
                StatusPill(
                    text = "Notificada",
                    fg = Palette.EMERALD,
                    bg = Palette.EMERALD_BG,
                    border = Palette.EMERALD_BORDER
                )
            } else {
                StatusPill(
                    text = "Descartada",
                    fg = Palette.TEXT_MUTED,
                    bg = Palette.BG_ELEVATED,
                    border = Palette.BORDER_SUBTLE
                )
            }
        }

        // Date
        Td({
            style {
                padding(11.px, 14.px)
                property("font-family", Palette.FONT_MONO)
                fontSize(13.px)
                property("font-variant-numeric", "tabular-nums")
                color(Color(Palette.TEXT_MUTED))
                property("white-space", "nowrap")
            }
        }) {
            Text(formatDateTime(movie.notifiedAt))
        }
    }
}
