package ar.com.martinrevert.movienotifier.web.theme

import kotlin.js.Date
import kotlin.math.roundToInt

object Palette {
    const val BG_CANVAS = "#09090B"
    const val BG_SURFACE = "#111114"
    const val BG_ELEVATED = "#18181D"
    const val BG_TERMINAL = "#07080B"

    const val BORDER_SUBTLE = "#222228"
    const val BORDER_STRONG = "#32323B"

    const val TEXT_PRIMARY = "#F8FAFC"
    const val TEXT_SECONDARY = "#CBD5E1"
    const val TEXT_MUTED = "#94A3B8"

    const val EMERALD = "#10B981"
    const val EMERALD_BG = "rgba(16, 185, 129, 0.12)"
    const val EMERALD_BORDER = "rgba(16, 185, 129, 0.28)"

    const val AMBER = "#F59E0B"
    const val AMBER_BG = "rgba(245, 158, 11, 0.12)"
    const val AMBER_BORDER = "rgba(245, 158, 11, 0.28)"

    const val RED = "#EF4444"
    const val RED_BG = "rgba(239, 68, 68, 0.12)"
    const val RED_BORDER = "rgba(239, 68, 68, 0.28)"

    const val SKY = "#38BDF8"
    const val SKY_BG = "rgba(56, 189, 248, 0.12)"
    const val SKY_BORDER = "rgba(56, 189, 248, 0.28)"

    const val FONT_SANS = "'Plus Jakarta Sans', -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif"
    const val FONT_MONO = "'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace"
}

fun formatUptime(totalSeconds: Long): String {
    if (totalSeconds <= 0) return "0s"
    val days = totalSeconds / 86400
    val hours = (totalSeconds % 86400) / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return buildString {
        if (days > 0) append("${days}d ")
        if (hours > 0 || days > 0) append("${hours}h ")
        if (minutes > 0 || hours > 0 || days > 0) append("${minutes}m")
        if (days == 0L && hours == 0L && minutes == 0L) append("${seconds}s")
    }.trim()
}

private val ISO_TZ_SUFFIX = Regex("([Zz]|[+-]\\d{2}:?\\d{2})$")

fun formatRating(rating: Double?): String {
    if (rating == null || !rating.isFinite()) return "—"
    val tenths = (rating * 10.0).roundToInt()
    val sign = if (tenths < 0) "-" else ""
    val absTenths = kotlin.math.abs(tenths)
    val whole = absTenths / 10
    val frac = absTenths % 10
    return "$sign$whole.$frac"
}

fun formatDateTime(isoString: String?): String {
    if (isoString.isNullOrBlank()) return "—"
    val normalized = if (ISO_TZ_SUFFIX.containsMatchIn(isoString)) isoString else "${isoString}Z"
    val date = Date(normalized)
    if (date.getTime().isNaN()) return isoString
    val y = date.getFullYear()
    val m = (date.getMonth() + 1).toString().padStart(2, '0')
    val d = date.getDate().toString().padStart(2, '0')
    val hh = date.getHours().toString().padStart(2, '0')
    val mm = date.getMinutes().toString().padStart(2, '0')
    val ss = date.getSeconds().toString().padStart(2, '0')
    return "$y-$m-$d $hh:$mm:$ss"
}

fun formatLogTime(isoString: String?): String {
    if (isoString.isNullOrBlank()) return "--:--:--"
    val date = Date(isoString)
    if (date.getTime().isNaN()) return isoString.takeLast(8)
    val hh = date.getHours().toString().padStart(2, '0')
    val mm = date.getMinutes().toString().padStart(2, '0')
    val ss = date.getSeconds().toString().padStart(2, '0')
    val ms = date.getMilliseconds().toString().padStart(3, '0')
    return "$hh:$mm:$ss.$ms"
}
