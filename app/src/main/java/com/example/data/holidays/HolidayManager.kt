package com.example.data.holidays

import com.example.data.db.FestivoDao
import com.example.data.db.FestivoEntity
import java.util.Calendar

object HolidayDefaults {
    const val OFFICIAL_UPDATED_THROUGH_YEAR = 2027

    private const val SRC_2026 = "Decreto 100/2025 DOGV (calendario laboral Comunitat Valenciana 2026)"
    private const val SRC_2027 = "Decreto 42/2026 DOGV núm. 10329 (calendario laboral Comunitat Valenciana 2027)"

    /**
     * Festivos nacionales de España + autonómicos de la Comunitat Valenciana.
     * No incluye festivos locales municipales ni inventa años futuros (2028+).
     * 2026: 12 festivos oficiales.
     * 2027: 13 festivos oficiales (incluye 24 de junio San Juan según decreto autonómico).
     */
    fun officialHolidays2026And2027(): List<FestivoEntity> = listOf(
        // --- 2026 (12 festivos) ---
        FestivoEntity("2026-01-01", "Año Nuevo", "NACIONAL", 2026, true, SRC_2026),
        FestivoEntity("2026-01-06", "Epifanía del Señor", "NACIONAL", 2026, true, SRC_2026),
        FestivoEntity("2026-03-19", "San José", "COMUNITAT_VALENCIANA", 2026, true, SRC_2026),
        FestivoEntity("2026-04-03", "Viernes Santo", "NACIONAL", 2026, true, SRC_2026),
        FestivoEntity("2026-04-06", "Lunes de Pascua", "COMUNITAT_VALENCIANA", 2026, true, SRC_2026),
        FestivoEntity("2026-05-01", "Fiesta del Trabajo", "NACIONAL", 2026, true, SRC_2026),
        FestivoEntity("2026-06-24", "San Juan", "COMUNITAT_VALENCIANA", 2026, true, SRC_2026),
        FestivoEntity("2026-08-15", "Asunción de la Virgen", "NACIONAL", 2026, true, SRC_2026),
        FestivoEntity("2026-10-09", "Día de la Comunitat Valenciana", "COMUNITAT_VALENCIANA", 2026, true, SRC_2026),
        FestivoEntity("2026-10-12", "Fiesta Nacional de España", "NACIONAL", 2026, true, SRC_2026),
        FestivoEntity("2026-12-08", "Inmaculada Concepción", "NACIONAL", 2026, true, SRC_2026),
        FestivoEntity("2026-12-25", "Natividad del Señor", "NACIONAL", 2026, true, SRC_2026),

        // --- 2027 (13 festivos) ---
        FestivoEntity("2027-01-01", "Año Nuevo", "NACIONAL", 2027, true, SRC_2027),
        FestivoEntity("2027-01-06", "Epifanía del Señor", "NACIONAL", 2027, true, SRC_2027),
        FestivoEntity("2027-03-19", "San José", "COMUNITAT_VALENCIANA", 2027, true, SRC_2027),
        FestivoEntity("2027-03-26", "Viernes Santo", "NACIONAL", 2027, true, SRC_2027),
        FestivoEntity("2027-03-29", "Lunes de Pascua", "COMUNITAT_VALENCIANA", 2027, true, SRC_2027),
        FestivoEntity("2027-05-01", "Fiesta del Trabajo", "NACIONAL", 2027, true, SRC_2027),
        FestivoEntity("2027-06-24", "San Juan", "COMUNITAT_VALENCIANA", 2027, true, SRC_2027),
        FestivoEntity("2027-08-15", "Asunción de la Virgen", "NACIONAL", 2027, true, SRC_2027),
        FestivoEntity("2027-10-09", "Día de la Comunitat Valenciana", "COMUNITAT_VALENCIANA", 2027, true, SRC_2027),
        FestivoEntity("2027-10-12", "Fiesta Nacional de España", "NACIONAL", 2027, true, SRC_2027),
        FestivoEntity("2027-11-01", "Todos los Santos", "NACIONAL", 2027, true, SRC_2027),
        FestivoEntity("2027-12-06", "Día de la Constitución Española", "NACIONAL", 2027, true, SRC_2027),
        FestivoEntity("2027-12-08", "Inmaculada Concepción", "NACIONAL", 2027, true, SRC_2027)
    )
}

data class WindowCheckResult(
    val inWindow: Boolean,
    val reason: String,
    val isHoliday: Boolean = false,
    val holidayName: String? = null,
    val isCalendarOutdated: Boolean = false
)

class HolidayManager(private val festivoDao: FestivoDao) {

    suspend fun getUpdatedThroughYear(): Int {
        return festivoDao.getMaxOfficialYear() ?: HolidayDefaults.OFFICIAL_UPDATED_THROUGH_YEAR
    }

    suspend fun isCalendarOutdated(referenceMillis: Long = System.currentTimeMillis()): Boolean {
        val currentYear = MadridTime.calendarAt(referenceMillis).get(Calendar.YEAR)
        return currentYear > getUpdatedThroughYear()
    }

    suspend fun evaluateWindow(
        epochMillis: Long = System.currentTimeMillis(),
        startHour: Int = 8,
        startMinute: Int = 0,
        endHour: Int = 22,
        endMinute: Int = 0,
        activeDays: Set<Int> = setOf(Calendar.MONDAY, Calendar.WEDNESDAY)
    ): WindowCheckResult {
        val cal = MadridTime.calendarAt(epochMillis)
        val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
        val iso = MadridTime.toIsoDate(cal)
        val outdated = cal.get(Calendar.YEAR) > getUpdatedThroughYear()

        val holiday = festivoDao.getEnabledByFecha(iso)
        if (holiday != null) {
            return WindowCheckResult(
                inWindow = false,
                reason = "Festivo (${holiday.nombre})",
                isHoliday = true,
                holidayName = holiday.nombre,
                isCalendarOutdated = outdated
            )
        }

        if (dayOfWeek !in activeDays) {
            return WindowCheckResult(
                inWindow = false,
                reason = "Hoy (${MadridTime.dayNameSpanish(dayOfWeek)}) no es día de seguimiento",
                isCalendarOutdated = outdated
            )
        }

        val currentMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val startMinutes = startHour * 60 + startMinute
        val endMinutes = endHour * 60 + endMinute

        if (currentMinutes < startMinutes) {
            return WindowCheckResult(
                inWindow = false,
                reason = "Antes del inicio de franja (${String.format("%02d:%02d", startHour, startMinute)})",
                isCalendarOutdated = outdated
            )
        }
        if (currentMinutes > endMinutes) {
            return WindowCheckResult(
                inWindow = false,
                reason = "Franja finalizada (${String.format("%02d:%02d", endHour, endMinute)})",
                isCalendarOutdated = outdated
            )
        }

        return WindowCheckResult(
            inWindow = true,
            reason = "En franja activa (${MadridTime.dayNameSpanish(dayOfWeek)} ${String.format("%02d:%02d–%02d:%02d", startHour, startMinute, endHour, endMinute)})",
            isCalendarOutdated = outdated
        )
    }

    suspend fun nextWindowStartMillis(
        fromMillis: Long = System.currentTimeMillis(),
        startHour: Int = 8,
        startMinute: Int = 0,
        activeDays: Set<Int> = setOf(Calendar.MONDAY, Calendar.WEDNESDAY)
    ): Long? {
        if (activeDays.isEmpty()) return null
        val cal = MadridTime.calendarAt(fromMillis)
        for (offset in 0..30) {
            val candidate = (cal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, offset)
                set(Calendar.HOUR_OF_DAY, startHour)
                set(Calendar.MINUTE, startMinute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (candidate.timeInMillis <= fromMillis) continue
            if (candidate.get(Calendar.DAY_OF_WEEK) !in activeDays) continue
            val iso = MadridTime.toIsoDate(candidate)
            if (festivoDao.getEnabledByFecha(iso) != null) continue
            return candidate.timeInMillis
        }
        return null
    }

    suspend fun formatNextWindowLabel(
        fromMillis: Long = System.currentTimeMillis(),
        startHour: Int = 8,
        startMinute: Int = 0,
        endHour: Int = 22,
        endMinute: Int = 0,
        activeDays: Set<Int> = setOf(Calendar.MONDAY, Calendar.WEDNESDAY)
    ): String {
        val current = evaluateWindow(fromMillis, startHour, startMinute, endHour, endMinute, activeDays)
        if (current.inWindow) return "Activa ahora hasta las ${String.format("%02d:%02d", endHour, endMinute)}"
        val next = nextWindowStartMillis(fromMillis, startHour, startMinute, activeDays)
            ?: return "Sin próxima franja configurada"
        val cal = MadridTime.calendarAt(next)
        return "${MadridTime.dayNameSpanish(cal.get(Calendar.DAY_OF_WEEK))} ${MadridTime.formatDateTime(next)}"
    }
}
