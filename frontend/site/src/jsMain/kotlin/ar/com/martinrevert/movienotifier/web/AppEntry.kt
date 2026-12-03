package ar.com.martinrevert.movienotifier.web

import androidx.compose.runtime.Composable
import ar.com.martinrevert.movienotifier.web.theme.Palette
import com.varabyte.kobweb.core.App
import com.varabyte.kobweb.silk.SilkApp
import com.varabyte.kobweb.silk.init.InitSilk
import com.varabyte.kobweb.silk.init.InitSilkContext
import com.varabyte.kobweb.silk.theme.colors.ColorMode
import org.jetbrains.compose.web.css.Color
import org.jetbrains.compose.web.css.Style
import org.jetbrains.compose.web.css.StyleSheet
import org.jetbrains.compose.web.css.backgroundColor
import org.jetbrains.compose.web.css.color
import org.jetbrains.compose.web.css.margin
import org.jetbrains.compose.web.css.padding
import org.jetbrains.compose.web.css.px

@InitSilk
fun initSilk(ctx: InitSilkContext) {
    ctx.config.initialColorMode = ColorMode.DARK
}

object AppStylesheet : StyleSheet() {
    init {
        "*, *::before, *::after" style {
            property("box-sizing", "border-box")
        }
        "html, body" style {
            margin(0.px)
            padding(0.px)
            backgroundColor(Color(Palette.BG_CANVAS))
            color(Color(Palette.TEXT_PRIMARY))
            property("font-family", Palette.FONT_SANS)
            property("font-size", "15px")
            property("line-height", "1.55")
            property("text-rendering", "optimizeLegibility")
            property("-webkit-font-smoothing", "antialiased")
            property("-moz-osx-font-smoothing", "grayscale")
            property("color-scheme", "dark")
        }
        "button, input, select, textarea" style {
            property("font-family", "inherit")
        }
        "a" style {
            property("color", "inherit")
            property("text-decoration", "none")
        }
        "::-webkit-scrollbar" style {
            property("width", "6px")
            property("height", "6px")
        }
        "::-webkit-scrollbar-track" style {
            backgroundColor(Color(Palette.BG_CANVAS))
        }
        "::-webkit-scrollbar-thumb" style {
            backgroundColor(Color(Palette.BORDER_STRONG))
            property("border-radius", "3px")
        }
        ".mn-grid-4" style {
            property("display", "grid")
            property("grid-template-columns", "repeat(auto-fit, minmax(230px, 1fr))")
            property("gap", "14px")
        }
        ".mn-grid-3" style {
            property("display", "grid")
            property("grid-template-columns", "repeat(auto-fit, minmax(260px, 1fr))")
            property("gap", "14px")
        }
        ".mn-grid-2" style {
            property("display", "grid")
            property("grid-template-columns", "repeat(auto-fit, minmax(300px, 1fr))")
            property("gap", "14px")
        }
        ".mn-card" style {
            backgroundColor(Color(Palette.BG_SURFACE))
            property("border", "1px solid ${Palette.BORDER_SUBTLE}")
            property("border-radius", "10px")
            property("transition", "border-color 150ms ease")
        }
        ".mn-card:hover" style {
            property("border-color", Palette.BORDER_STRONG)
        }
        ".mn-btn" style {
            backgroundColor(Color(Palette.BG_ELEVATED))
            color(Color(Palette.TEXT_PRIMARY))
            property("border", "1px solid ${Palette.BORDER_SUBTLE}")
            property("border-radius", "6px")
            property("font-family", Palette.FONT_SANS)
            property("font-size", "13px")
            property("font-weight", "500")
            property("line-height", "1.3")
            property("cursor", "pointer")
            property("transition", "background-color 120ms ease, border-color 120ms ease, opacity 120ms ease")
        }
        ".mn-btn:hover:not(:disabled)" style {
            property("border-color", Palette.BORDER_STRONG)
            backgroundColor(Color("#222229"))
        }
        ".mn-btn:disabled" style {
            property("opacity", "0.4")
            property("cursor", "not-allowed")
        }
        ".mn-input" style {
            backgroundColor(Color(Palette.BG_CANVAS))
            color(Color(Palette.TEXT_PRIMARY))
            property("border", "1px solid ${Palette.BORDER_SUBTLE}")
            property("border-radius", "6px")
            property("font-family", Palette.FONT_SANS)
            property("font-size", "14px")
            property("line-height", "1.4")
            property("outline", "none")
            property("transition", "border-color 120ms ease")
        }
        ".mn-input:focus" style {
            property("border-color", Palette.BORDER_STRONG)
        }
        ".mn-row" style {
            property("border-bottom", "1px solid ${Palette.BORDER_SUBTLE}")
            property("transition", "background-color 100ms ease")
        }
        ".mn-row:hover" style {
            backgroundColor(Color("rgba(255, 255, 255, 0.02)"))
        }
        ".mn-log-line:hover" style {
            backgroundColor(Color("rgba(255, 255, 255, 0.03)"))
        }
    }
}

@App
@Composable
fun AppEntry(content: @Composable () -> Unit) {
    SilkApp {
        Style(AppStylesheet)
        content()
    }
}
