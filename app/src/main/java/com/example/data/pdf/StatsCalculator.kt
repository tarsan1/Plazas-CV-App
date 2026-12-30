package com.example.data.pdf

import com.example.data.db.PlazaConCentro
import com.example.data.geo.ValenciaGeoCatalog
import com.example.data.holidays.MadridTime
import com.example.data.model.HistoricalSummary
import com.example.data.model.NamedCount
import com.example.data.model.PlazaTypes
import com.example.data.model.SpecialtyGroup
import com.example.data.model.TimePoint

object StatsCalculator {

    fun calculate(items: List<PlazaConCentro>): HistoricalSummary {
        if (items.isEmpty()) return HistoricalSummary()

        val totalOfertadas = items.size
        val totalSustDet = items.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_DETERMINADA }
        val totalSustIndet = items.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_INDETERMINADA }
        val totalSustituciones = totalSustDet + totalSustIndet +
            items.count { it.plaza.esSustitucionConfirmada && it.plaza.tipoPlaza != PlazaTypes.SUSTITUCION_DETERMINADA && it.plaza.tipoPlaza != PlazaTypes.SUSTITUCION_INDETERMINADA }
        val totalVacantes = items.count { it.plaza.tipoPlaza == PlazaTypes.VACANTE || it.plaza.tipoPlaza.contains("VACANTE", ignoreCase = true) }
        val convocatorias = items.map { it.plaza.fechaAdjudicacion }.toSet().size
        val centros = items.map { it.plaza.centroCodigo.ifBlank { it.plaza.centroNombre } }.toSet().size
        val localidades = items.map { it.plaza.localidad }.filter { it.isNotBlank() }.toSet().size
        val completas = items.count { it.plaza.horas >= 22.99 }
        val parciales = totalOfertadas - completas

        val byCentro = items.groupBy { it.plaza.centroCodigo.ifBlank { it.plaza.centroNombre } }
        val topCentrosOfertadas = byCentro.map { (codeKey, list) ->
            val first = list.first().plaza
            NamedCount(
                name = first.centroNombre.ifBlank { first.centroCodigo },
                subtitle = "${first.localidad} · ${first.provincia}",
                count = list.size,
                secondaryCount = list.count { it.plaza.esSustitucionConfirmada || it.plaza.tipoPlaza != PlazaTypes.VACANTE },
                key = first.centroCodigo.ifBlank { codeKey }
            )
        }.sortedByDescending { it.count }.take(15)

        val topCentrosSustituciones = byCentro.mapNotNull { (codeKey, list) ->
            val sustCount = list.count { it.plaza.esSustitucionConfirmada || it.plaza.tipoPlaza != PlazaTypes.VACANTE }
            if (sustCount == 0) return@mapNotNull null
            val first = list.first().plaza
            NamedCount(
                name = first.centroNombre.ifBlank { first.centroCodigo },
                subtitle = "${first.localidad} · ${first.provincia}",
                count = sustCount,
                secondaryCount = list.size,
                key = first.centroCodigo.ifBlank { codeKey }
            )
        }.sortedByDescending { it.count }.take(15)

        val topLocalidades = items.groupBy { it.plaza.localidad.ifBlank { "Sin localidad" } }
            .map { (loc, list) ->
                NamedCount(
                    name = loc,
                    subtitle = list.first().plaza.provincia,
                    count = list.size,
                    secondaryCount = list.count { it.plaza.esSustitucionConfirmada }
                )
            }.sortedByDescending { it.count }.take(15)

        val topBarriosValencia = items
            .filter { item ->
                val loc = item.centro?.localidad ?: item.plaza.localidad
                val ped = item.centro?.pedania ?: item.plaza.pedania
                val b = item.centro?.barrioValencia ?: return@filter false
                ValenciaGeoCatalog.isValenciaCiudadCenter(loc, ped, b) &&
                    ValenciaGeoCatalog.isUrbanBarrio(b, item.centro.distritoValencia.orEmpty())
            }
            .groupBy { ValenciaGeoCatalog.canonicalUrbanBarrioLabel(it.centro!!.barrioValencia) ?: it.centro.barrioValencia!!.trim() }
            .map { (barrio, list) ->
                NamedCount(
                    name = barrio,
                    subtitle = list.first().centro?.distritoValencia?.takeIf { it.isNotBlank() } ?: "València ciudad",
                    count = list.size,
                    secondaryCount = list.count { it.plaza.esSustitucionConfirmada }
                )
            }.sortedByDescending { it.count }.take(15)

        val porEspecialidad = items.groupBy { it.plaza.especialidadGrupo }
            .map { (grupo, list) ->
                NamedCount(
                    name = SpecialtyGroup.fromNameOrDefault(grupo).shortLabel,
                    subtitle = grupo,
                    count = list.size,
                    secondaryCount = list.count { it.plaza.esSustitucionConfirmada }
                )
            }.sortedByDescending { it.count }

        val porProvincia = items.groupBy { it.plaza.provincia.ifBlank { "Otra" } }
            .map { (prov, list) ->
                NamedCount(
                    name = prov,
                    count = list.size,
                    secondaryCount = list.count { it.plaza.esSustitucionConfirmada }
                )
            }.sortedByDescending { it.count }

        val bucketDefs = listOf(
            "Completa (23 h)" to { h: Double -> h >= 22.99 },
            "16–22 h" to { h: Double -> h >= 16.0 && h < 22.99 },
            "11–15,9 h" to { h: Double -> h >= 11.0 && h < 16.0 },
            "6–10,9 h" to { h: Double -> h >= 6.0 && h < 11.0 },
            "< 6 h" to { h: Double -> h < 6.0 }
        )
        val distribucionHoras = bucketDefs.map { (label, pred) ->
            NamedCount(name = label, count = items.count { pred(it.plaza.horas) })
        }.filter { it.count > 0 }

        val evolucionConv = items.groupBy { it.plaza.fechaAdjudicacion }
            .toSortedMap()
            .map { (iso, list) ->
                TimePoint(
                    label = MadridTime.formatDisplayDate(iso).substring(0, 5),
                    isoKey = iso,
                    totalOfertadas = list.size,
                    vacantes = list.count { it.plaza.tipoPlaza.contains("VACANTE", ignoreCase = true) },
                    sustituciones = list.count { it.plaza.esSustitucionConfirmada }
                )
            }

        val evolucionMensual = items.groupBy { it.plaza.fechaAdjudicacion.take(7) }
            .toSortedMap()
            .map { (ym, list) ->
                val parts = ym.split("-")
                val label = if (parts.size == 2) "${parts[1]}/${parts[0].takeLast(2)}" else ym
                TimePoint(
                    label = label,
                    isoKey = ym,
                    totalOfertadas = list.size,
                    vacantes = list.count { it.plaza.tipoPlaza.contains("VACANTE", ignoreCase = true) },
                    sustituciones = list.count { it.plaza.esSustitucionConfirmada }
                )
            }

        return HistoricalSummary(
            totalPlazasOfertadas = totalOfertadas,
            totalVacantes = totalVacantes,
            totalSustitucionesConfirmadas = totalSustituciones,
            totalSustitucionesDeterminadas = totalSustDet,
            totalSustitucionesIndeterminadas = totalSustIndet,
            convocatoriasDistintas = convocatorias,
            centrosDistintos = centros,
            localidadesDistintas = localidades,
            jornadaCompletaCount = completas,
            jornadaParcialCount = parciales,
            topCentrosOfertadas = topCentrosOfertadas,
            topCentrosSustituciones = topCentrosSustituciones,
            topLocalidades = topLocalidades,
            topBarriosValencia = topBarriosValencia,
            porEspecialidad = porEspecialidad,
            porProvincia = porProvincia,
            distribucionHoras = distribucionHoras,
            evolucionPorConvocatoria = evolucionConv,
            evolucionMensual = evolucionMensual
        )
    }
}
