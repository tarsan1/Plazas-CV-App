package com.example.data.pdf

import com.example.data.db.PlazaConCentro
import com.example.data.geo.ValenciaGeoCatalog
import com.example.data.holidays.MadridTime
import com.example.data.model.DateRangePreset
import com.example.data.model.JornadaFilter
import com.example.data.model.PlazaFilter
import com.example.data.model.PlazaSortOrder
import java.util.Locale
import kotlin.math.abs

object PlazaFilterEngine {

    fun filterAndSort(
        items: List<PlazaConCentro>,
        filter: PlazaFilter,
        latestConvocatoriaDate: String? = null,
        referenceMillis: Long = System.currentTimeMillis()
    ): List<PlazaConCentro> {
        val query = filter.searchQuery.trim().lowercase(Locale.ROOT)
        val effectiveLatest = latestConvocatoriaDate
            ?: items.maxOfOrNull { it.plaza.fechaAdjudicacion }

        val minDate = when (filter.datePreset) {
            DateRangePreset.TODAS -> null
            DateRangePreset.ULTIMA -> effectiveLatest
            DateRangePreset.DIAS_7 -> MadridTime.subtractDaysIso(referenceMillis, 7)
            DateRangePreset.DIAS_30 -> MadridTime.subtractDaysIso(referenceMillis, 30)
            DateRangePreset.MESES_3 -> MadridTime.subtractDaysIso(referenceMillis, 90)
            DateRangePreset.MESES_12 -> MadridTime.subtractDaysIso(referenceMillis, 365)
            DateRangePreset.PERSONALIZADO -> filter.fechaDesde?.takeIf { it.isNotBlank() }
        }
        val maxDate = when (filter.datePreset) {
            DateRangePreset.ULTIMA -> effectiveLatest
            DateRangePreset.PERSONALIZADO -> filter.fechaHasta?.takeIf { it.isNotBlank() }
            else -> null
        }

        val filtered = items.filter { item ->
            val p = item.plaza
            val c = item.centro

            if (filter.onlyLatestConvocatoria && effectiveLatest != null && p.fechaAdjudicacion != effectiveLatest) {
                return@filter false
            }
            if (filter.specialties.isNotEmpty() && p.especialidadGrupo !in filter.specialties) {
                return@filter false
            }
            if (filter.provincias.isNotEmpty() || filter.onlyValenciaCiudad) {
                val matchesProv = filter.provincias.isNotEmpty() && p.provincia in filter.provincias
                val matchesCity = filter.onlyValenciaCiudad && ValenciaGeoCatalog.isValenciaCiudadCenter(
                    localidad = c?.localidad?.ifBlank { p.localidad } ?: p.localidad,
                    pedania = c?.pedania?.ifBlank { p.pedania } ?: p.pedania,
                    barrioValencia = c?.barrioValencia
                )
                if (!matchesProv && !matchesCity) return@filter false
            }
            if (filter.localidades.isNotEmpty() && p.localidad !in filter.localidades) {
                return@filter false
            }
            if (filter.barriosValencia.isNotEmpty()) {
                val isCity = ValenciaGeoCatalog.isValenciaCiudadCenter(
                    localidad = c?.localidad?.ifBlank { p.localidad } ?: p.localidad,
                    pedania = c?.pedania?.ifBlank { p.pedania } ?: p.pedania,
                    barrioValencia = c?.barrioValencia
                )
                if (!isCity || !ValenciaGeoCatalog.barrioMatches(c?.barrioValencia, filter.barriosValencia)) {
                    return@filter false
                }
            }
            when (filter.jornada) {
                JornadaFilter.COMPLETA -> if (p.horas < 22.99) return@filter false
                JornadaFilter.PARCIAL -> if (p.horas >= 22.99) return@filter false
                JornadaFilter.TODAS -> Unit
            }
            if (filter.horasExactas != null && abs(p.horas - filter.horasExactas) > 0.05) {
                return@filter false
            }
            if (filter.horasMin != null && p.horas < filter.horasMin - 0.01) {
                return@filter false
            }
            if (filter.horasMax != null && p.horas > filter.horasMax + 0.01) {
                return@filter false
            }
            if (minDate != null && p.fechaAdjudicacion < minDate) {
                return@filter false
            }
            if (maxDate != null && p.fechaAdjudicacion > maxDate) {
                return@filter false
            }
            if (filter.soloSinReqLing && p.reqLing.isNotBlank()) {
                return@filter false
            }
            if (filter.reqLingFilter.isNotEmpty()) {
                val upperReq = p.reqLing.uppercase(Locale.ROOT)
                val matchesAny = filter.reqLingFilter.any { token ->
                    upperReq.contains(token.uppercase(Locale.ROOT))
                }
                if (!matchesAny) return@filter false
            }
            if (filter.tiposPlaza.isNotEmpty() && p.tipoPlaza !in filter.tiposPlaza) {
                return@filter false
            }
            if (filter.itinerante != null && p.itinerante != filter.itinerante) {
                return@filter false
            }
            if (query.isNotEmpty()) {
                val haystack = buildString {
                    append(p.centroNombre).append(' ')
                    append(p.centroCodigo).append(' ')
                    append(p.localidad).append(' ')
                    append(p.pedania).append(' ')
                    append(p.provincia).append(' ')
                    append(p.especialidadCodigo).append(' ')
                    append(p.especialidadNombre).append(' ')
                    append(p.lloc).append(' ')
                    append(p.observaciones).append(' ')
                    append(p.reqLing).append(' ')
                    append(c?.barrioValencia.orEmpty())
                }.lowercase(Locale.ROOT)
                if (!haystack.contains(query)) return@filter false
            }
            true
        }

        return when (filter.sortOrder) {
            PlazaSortOrder.FECHA_DESC -> filtered.sortedWith(
                compareByDescending<PlazaConCentro> { it.plaza.fechaAdjudicacion }
                    .thenBy { it.plaza.especialidadGrupo }
                    .thenBy { it.plaza.localidad }
                    .thenBy { it.plaza.centroNombre }
            )
            PlazaSortOrder.FECHA_ASC -> filtered.sortedWith(
                compareBy<PlazaConCentro> { it.plaza.fechaAdjudicacion }
                    .thenBy { it.plaza.localidad }
                    .thenBy { it.plaza.centroNombre }
            )
            PlazaSortOrder.LOCALIDAD_ASC -> filtered.sortedWith(
                compareBy<PlazaConCentro> { it.plaza.localidad.lowercase(Locale.ROOT) }
                    .thenBy { it.plaza.centroNombre.lowercase(Locale.ROOT) }
            )
            PlazaSortOrder.CENTRO_ASC -> filtered.sortedWith(
                compareBy<PlazaConCentro> { it.plaza.centroNombre.lowercase(Locale.ROOT) }
                    .thenByDescending { it.plaza.fechaAdjudicacion }
            )
            PlazaSortOrder.HORAS_DESC -> filtered.sortedWith(
                compareByDescending<PlazaConCentro> { it.plaza.horas }
                    .thenBy { it.plaza.localidad }
            )
            PlazaSortOrder.HORAS_ASC -> filtered.sortedWith(
                compareBy<PlazaConCentro> { it.plaza.horas }
                    .thenBy { it.plaza.localidad }
            )
        }
    }
}
