package com.example.data.holidays

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object MadridTime {
    val ZONE: TimeZone = TimeZone.getTimeZone("Europe/Madrid")

    fun calendarAt(epochMillis: Long = System.currentTimeMillis()): Calendar {
        return Calendar.getInstance(ZONE).apply {
            timeInMillis = epochMillis
        }
    }

    fun toIsoDate(calendar: Calendar): String {
        val y = calendar.get(Calendar.YEAR)
        val m = calendar.get(Calendar.MONTH) + 1
        val d = calendar.get(Calendar.DAY_OF_MONTH)
        return String.format(Locale.ROOT, "%04d-%02d-%02d", y, m, d)
    }

    fun todayIso(): String = toIsoDate(calendarAt())

    fun epochAtDateAndTime(isoDate: String, hour: Int, minute: Int): Long? {
        val parts = isoDate.trim().split("-")
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        return Calendar.getInstance(ZONE).apply {
            clear()
            set(Calendar.YEAR, y)
            set(Calendar.MONTH, m - 1)
            set(Calendar.DAY_OF_MONTH, d)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun parseSpanishDateToIso(raw: String): String? {
        val clean = raw.trim()
        val slash = Regex("""(\d{1,2})/(\d{1,2})/(\d{4})""").find(clean)
        if (slash != null) {
            val d = slash.groupValues[1].toIntOrNull() ?: return null
            val m = slash.groupValues[2].toIntOrNull() ?: return null
            val y = slash.groupValues[3].toIntOrNull() ?: return null
            if (m in 1..12 && d in 1..31) {
                return String.format(Locale.ROOT, "%04d-%02d-%02d", y, m, d)
            }
        }
        val iso = Regex("""(\d{4})-(\d{2})-(\d{2})""").find(clean)
        if (iso != null) return iso.value
        return null
    }

    fun formatDisplayDate(isoDate: String): String {
        val parts = isoDate.trim().split("-")
        if (parts.size != 3) return isoDate
        return "${parts[2]}/${parts[1]}/${parts[0]}"
    }

    fun formatDateTime(epochMillis: Long): String {
        val sdf = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.forLanguageTag("es-ES"))
        sdf.timeZone = ZONE
        return sdf.format(Date(epochMillis))
    }

    fun formatTime(epochMillis: Long): String {
        val sdf = SimpleDateFormat("HH:mm", Locale.forLanguageTag("es-ES"))
        sdf.timeZone = ZONE
        return sdf.format(Date(epochMillis))
    }

    fun dayNameSpanish(dayOfWeek: Int): String = when (dayOfWeek) {
        Calendar.MONDAY -> "Lunes"
        Calendar.TUESDAY -> "Martes"
        Calendar.WEDNESDAY -> "Miércoles"
        Calendar.THURSDAY -> "Jueves"
        Calendar.FRIDAY -> "Viernes"
        Calendar.SATURDAY -> "Sábado"
        Calendar.SUNDAY -> "Domingo"
        else -> "Día"
    }

    fun subtractDaysIso(referenceMillis: Long, days: Int): String {
        val cal = calendarAt(referenceMillis)
        cal.add(Calendar.DAY_OF_YEAR, -days)
        return toIsoDate(cal)
    }
}
