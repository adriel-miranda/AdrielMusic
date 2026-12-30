package com.adrielmusic.app.ui.screens

import com.adrielmusic.app.data.ListeningHistory
import com.adrielmusic.app.data.Span
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

private val brazil = Locale("pt", "BR")
internal val monthNames = listOf(
    "janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro",
)
private val dayNames = listOf("segunda", "terça", "quarta", "quinta", "sexta", "sábado", "domingo")

internal val LocalDate.monthName get() = monthNames[monthValue - 1]
internal fun number(n: Long): String = NumberFormat.getIntegerInstance(brazil).format(n)
internal fun plays(n: Int) = if (n == 1) "1 vez" else "${number(n.toLong())} vezes"
internal fun minutes(n: Long) = if (n == 1L) "1 minuto" else "${number(n)} minutos"
internal fun days(n: Int) = if (n == 1) "1 dia" else "${number(n.toLong())} dias"
internal fun daysInRow(n: Int) = if (n == 1) "1 dia" else "${number(n.toLong())} dias seguidos"
internal fun capital(s: String) = s.replaceFirstChar { it.titlecase(brazil) }
internal fun artistOrUnknown(name: String) = name.ifBlank { "Artista desconhecido" }

private val LocalDate.shortMonth get() = monthName.take(3) + "."
internal val LocalDate.dayName get() = dayNames[dayOfWeek.value - 1]
/** "sábado, 19 de dez." */
internal fun LocalDate.label() = "$dayName, $dayOfMonth de $shortMonth"

/** "14 – 20 de dez."; o ano só aparece quando não é o atual ou quando a semana passa de um para o outro. */
internal fun weekRange(start: LocalDate, today: LocalDate): String {
    val end = Span.WEEK.end(start)
    if (start.year != end.year) return "${start.dayOfMonth} de ${start.shortMonth} de ${start.year} – ${end.dayOfMonth} de ${end.shortMonth} de ${end.year}"
    val from = if (start.month == end.month) "${start.dayOfMonth}" else "${start.dayOfMonth} de ${start.shortMonth}"
    return "$from – ${end.dayOfMonth} de ${end.shortMonth}" + if (end.year == today.year) "" else " de ${end.year}"
}

/** O nome do período: "Esta semana", "14 – 20 de dez.", "Novembro de 2026", "2025". */
internal fun Span.title(start: LocalDate, today: LocalDate = LocalDate.now()) =
    if (start == start(today)) when (this) { Span.WEEK -> "Esta semana"; Span.MONTH -> "Este mês"; Span.YEAR -> "Este ano" } else dates(start, today)

internal fun Span.dates(start: LocalDate, today: LocalDate = LocalDate.now()) = when (this) {
    Span.WEEK -> weekRange(start, today)
    Span.MONTH -> "${capital(start.monthName)} de ${start.year}"
    Span.YEAR -> "${start.year}"
}

/** Para o cartão de compartilhar: "21 a 27 de dezembro", "dezembro de 2026" ou "2026". */
internal fun Span.shareName(start: LocalDate): String {
    val end = end(start)
    return when (this) {
        Span.WEEK -> "${start.dayOfMonth}${if (start.month == end.month) "" else " de ${start.monthName}"} a ${end.dayOfMonth} de ${end.monthName}"
        Span.MONTH -> "${start.monthName} de ${start.year}"
        Span.YEAR -> "${start.year}"
    }
}

/** Compara com o período anterior. Enquanto o atual não termina, só diz quanto foi o outro, porque a diferença enganaria. */
internal fun ListeningHistory.comparison(span: Span, start: LocalDate, today: LocalDate = LocalDate.now()): String? {
    val before = this[span, span.move(start, -1)].minutes
    val now = this[span, start].minutes
    val name = when (span) { Span.WEEK -> "na semana anterior"; Span.MONTH -> "no mês anterior"; Span.YEAR -> "no ano anterior" }
    return when {
        before == 0L -> null
        start == span.start(today) -> "${capital(name)}: ${minutes(before)}"
        now == before -> "O mesmo que $name"
        else -> "${minutes(abs(now - before))} a ${if (now > before) "mais" else "menos"} que $name"
    }
}

internal enum class DayPart(val label: String, val hours: String) {
    DAWN("Madrugada", "da meia-noite às 6h"), MORNING("Manhã", "das 6h ao meio-dia"),
    AFTERNOON("Tarde", "do meio-dia às 18h"), NIGHT("Noite", "das 18h à meia-noite"),
}
