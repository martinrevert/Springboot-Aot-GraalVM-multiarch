package ar.com.martinrevert.movienotifier.web.components

import androidx.compose.runtime.Composable
import ar.com.martinrevert.movienotifier.web.theme.Palette
import com.varabyte.kobweb.core.rememberPageContext
import com.varabyte.kobweb.silk.components.navigation.Link
import org.jetbrains.compose.web.css.AlignItems
import org.jetbrains.compose.web.css.Color
import org.jetbrains.compose.web.css.DisplayStyle
import org.jetbrains.compose.web.css.JustifyContent
import org.jetbrains.compose.web.css.Position
import org.jetbrains.compose.web.css.alignItems
import org.jetbrains.compose.web.css.backgroundColor
import org.jetbrains.compose.web.css.color
import org.jetbrains.compose.web.css.display
import org.jetbrains.compose.web.css.fontSize
import org.jetbrains.compose.web.css.fontWeight
import org.jetbrains.compose.web.css.gap
import org.jetbrains.compose.web.css.height
import org.jetbrains.compose.web.css.justifyContent
import org.jetbrains.compose.web.css.maxWidth
import org.jetbrains.compose.web.css.minHeight
import org.jetbrains.compose.web.css.padding
import org.jetbrains.compose.web.css.position
import org.jetbrains.compose.web.css.px
import org.jetbrains.compose.web.css.top
import org.jetbrains.compose.web.css.vh
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Header
import org.jetbrains.compose.web.dom.Main
import org.jetbrains.compose.web.dom.Nav
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text

@Composable
fun AppLayout(
    serviceStatus: String? = null,
    version: String? = null,
    content: @Composable () -> Unit
) {
    val ctx = rememberPageContext()
    val currentPath = ctx.route.path

    Div({
        style {
            minHeight(100.vh)
            backgroundColor(Color(Palette.BG_CANVAS))
            color(Color(Palette.TEXT_PRIMARY))
            property("font-family", Palette.FONT_SANS)
        }
    }) {
        Header({
            style {
                position(Position.Sticky)
                top(0.px)
                property("z-index", "30")
                backgroundColor(Color("rgba(9, 9, 11, 0.85)"))
                property("backdrop-filter", "blur(12px)")
                property("border-bottom", "1px solid ${Palette.BORDER_SUBTLE}")
            }
        }) {
            Div({
                style {
                    maxWidth(1180.px)
                    property("margin", "0 auto")
                    padding(0.px, 20.px)
                    height(56.px)
                    display(DisplayStyle.Flex)
                    alignItems(AlignItems.Center)
                    justifyContent(JustifyContent.SpaceBetween)
                    gap(16.px)
                }
            }) {
                // Brand + status dot
                Div({
                    style {
                        display(DisplayStyle.Flex)
                        alignItems(AlignItems.Center)
                        gap(10.px)
                    }
                }) {
                    val (dotColor, dotGlow) = when {
                        serviceStatus == null -> Palette.EMERALD to "0 0 8px rgba(16,185,129,0.6)"
                        serviceStatus.equals("UP", ignoreCase = true) -> Palette.EMERALD to "0 0 8px rgba(16,185,129,0.6)"
                        serviceStatus.equals("LOADING", ignoreCase = true) -> Palette.AMBER to "0 0 8px rgba(245,158,11,0.6)"
                        else -> Palette.RED to "0 0 8px rgba(239,68,68,0.6)"
                    }
                    Span({
                        style {
                            property("width", "8px")
                            property("height", "8px")
                            property("border-radius", "50%")
                            backgroundColor(Color(dotColor))
                            property("box-shadow", dotGlow)
                        }
                    })
                    Link(path = "/") {
                        Span({
                            style {
                                property("font-family", Palette.FONT_SANS)
                                fontSize(16.px)
                                fontWeight(700)
                                property("letter-spacing", "-0.025em")
                                color(Color(Palette.TEXT_PRIMARY))
                            }
                        }) {
                            Text("Movie Notifier")
                        }
                    }
                    if (!version.isNullOrBlank()) {
                        Span({
                            style {
                                property("font-family", Palette.FONT_MONO)
                                fontSize(12.px)
                                fontWeight(500)
                                color(Color(Palette.TEXT_MUTED))
                                backgroundColor(Color(Palette.BG_SURFACE))
                                property("border", "1px solid ${Palette.BORDER_SUBTLE}")
                                property("border-radius", "5px")
                                padding(2.px, 7.px)
                            }
                        }) {
                            Text("v$version")
                        }
                    }
                }

                // Navigation
                Nav({
                    style {
                        display(DisplayStyle.Flex)
                        alignItems(AlignItems.Center)
                        gap(6.px)
                    }
                }) {
                    NavItem(label = "Dashboard", path = "/", active = currentPath == "/" || currentPath.isBlank())
                    NavItem(label = "Películas", path = "/movies", active = currentPath.startsWith("/movies"))
                    NavItem(label = "Configuración", path = "/config", active = currentPath.startsWith("/config"))
                }
            }
        }

        Main({
            style {
                maxWidth(1180.px)
                property("margin", "0 auto")
                padding(24.px, 20.px, 48.px, 20.px)
            }
        }) {
            content()
        }
    }
}

@Composable
private fun NavItem(label: String, path: String, active: Boolean) {
    Link(path = path) {
        Span({
            style {
                display(DisplayStyle.InlineBlock)
                padding(7.px, 13.px)
                property("border-radius", "7px")
                fontSize(14.px)
                fontWeight(if (active) 600 else 500)
                color(Color(if (active) Palette.TEXT_PRIMARY else Palette.TEXT_SECONDARY))
                backgroundColor(Color(if (active) Palette.BG_ELEVATED else "transparent"))
                property(
                    "border",
                    if (active) "1px solid ${Palette.BORDER_SUBTLE}" else "1px solid transparent"
                )
            }
        }) {
            Text(label)
        }
    }
}
