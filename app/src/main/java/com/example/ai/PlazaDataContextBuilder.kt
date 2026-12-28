package com.example.ai

import com.example.data.db.CentroEntity
import com.example.data.db.ConvocatoriaEntity
import com.example.data.db.PlazaConCentro
import com.example.data.holidays.MadridTime
import com.example.data.model.ColegioSummary
import com.example.data.model.PlazaTypes
import java.text.Normalizer
import java.util.Locale

object PlazaDataContextBuilder {

    private val STOP_WORDS = setOf(
        "que", "cual", "cuales", "cuanto", "cuanta", "cuantos", "cuantas", "cuando", "donde",
        "como", "quien", "para", "por", "con", "sin", "los", "las", "una", "uno", "unos",
        "unas", "del", "al", "en", "de", "la", "el", "es", "son", "hay", "ha", "han", "esta",
        "estan", "este", "esta", "eso", "esa", "plaza", "plazas", "centro", "centros",
        "colegio", "colegios", "ultimos", "ultimas", "ultimo", "ultima", "mes", "meses",
        "dia", "dias", "ano", "anos", "ahora", "disponible", "disponibles", "ofertado",
        "ofertadas", "salio", "salió", "convocatoria", "convocatorias", "valencia", "dime",
        "muestra", "abre", "abrir", "buscar", "busca", "filtra", "filtrar", "ver", "quiero",
        "sobre", "mas", "más", "menos", "todos", "todas", "tiene", "tienen", "han", "fue"
    )

    fun buildContextSnapshot(
        question: String,
        convocatorias: List<ConvocatoriaEntity>,
        allPlazas: List<PlazaConCentro>,
        colegios: List<ColegioSummary>,
        centros: List<CentroEntity>
    ): String {
        val sb = StringBuilder(8192)
        val todayIso = MadridTime.todayIso()
        val activeConvs = convocatorias.filter { it.isActiveVersion }.sortedByDescending { it.fechaAdjudicacion }
        val latestConv = activeConvs.firstOrNull()
        val latestDate = latestConv?.fechaAdjudicacion.orEmpty()
        val latestPlazas = latestConv?.let { c ->
            allPlazas.filter { it.plaza.convocatoriaId == c.id }
        }.orEmpty()

        sb.appendLine("FECHA_HOY_MADRID: $todayIso")
        sb.appendLine("ESPECIALIDADES_APP: 120=INFANTIL, 121=INGLES, 128=PRIMARIA, 153=FPA_MAESTROS (solo estas 4)")
        sb.appendLine("CONVOCATORIAS_ACTIVAS_TOTAL: ${activeConvs.size}")
        if (activeConvs.isEmpty()) {
            sb.appendLine("ESTADO_DATOS: Aún no hay convocatorias ni plazas descargadas en la app.")
            return sb.toString()
        }

        sb.appendLine("\nULTIMAS_CONVOCATORIAS:")
        activeConvs.take(15).forEach { c ->
            sb.appendLine(
                "- fecha=${c.fechaAdjudicacion} | fechaDoc=${c.fechaDocumento} | titulo=${c.titulo} | plazas=${c.matchingRowsExtracted} | origen=${c.source}"
            )
        }

        sb.appendLine("\nRESUMEN_GLOBAL_HISTORICO:")
        appendBreakdownLine(sb, "TOTAL", allPlazas)

        sb.appendLine("\nRESUMEN_POR_ESPECIALIDAD_GLOBAL:")
        allPlazas.groupBy { it.plaza.especialidadCodigo to it.plaza.especialidadGrupo }
            .toSortedMap(compareBy { it.first })
            .forEach { (k, list) ->
                appendBreakdownLine(sb, "${k.first} (${k.second})", list)
            }

        sb.appendLine("\nRESUMEN_MENSUAL_GLOBAL:")
        allPlazas.groupBy { it.plaza.fechaAdjudicacion.take(7) }
            .toSortedMap()
            .entries.toList().takeLast(12)
            .forEach { (ym, list) ->
                appendBreakdownLine(sb, ym, list)
            }

        if (latestConv != null) {
            sb.appendLine("\nULTIMA_CONVOCATORIA_DETALLE (fecha=$latestDate, titulo=${latestConv.titulo}):")
            appendBreakdownLine(sb, "ULTIMA_TOTAL", latestPlazas)
            latestPlazas.groupBy { it.plaza.especialidadGrupo }.forEach { (g, list) ->
                appendBreakdownLine(sb, "ULTIMA_$g", list)
            }
        }

        // València neighborhoods breakdown (global + latest)
        val valenciaBarriosAll = allPlazas
            .filter { !it.centro?.barrioValencia.isNullOrBlank() }
            .groupBy { it.centro!!.barrioValencia!!.trim() }
        if (valenciaBarriosAll.isNotEmpty()) {
            sb.appendLine("\nBARRIOS_VALENCIA (total_hist | ultima_conv | vac | sust_det | sust_indet):")
            valenciaBarriosAll.entries
                .sortedByDescending { it.value.size }
                .forEach { (barrio, list) ->
                    val inLatest = list.count { it.plaza.fechaAdjudicacion == latestDate }
                    val vac = list.count { it.plaza.tipoPlaza == PlazaTypes.VACANTE }
                    val det = list.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_DETERMINADA }
                    val indet = list.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_INDETERMINADA }
                    sb.appendLine("- $barrio: hist=${list.size}, ultima=$inLatest, vac=$vac, det=$det, indet=$indet")
                }
        }

        // Top municipalities
        sb.appendLine("\nTOP_LOCALIDADES:")
        allPlazas.groupBy { it.plaza.localidad.ifBlank { "SIN_LOCALIDAD" } }
            .entries.sortedByDescending { it.value.size }.take(25)
            .forEach { (loc, list) ->
                val inLatest = list.count { it.plaza.fechaAdjudicacion == latestDate }
                sb.appendLine("- $loc: hist=${list.size}, ultima=$inLatest")
            }

        // Top schools
        sb.appendLine("\nTOP_COLEGIOS_HISTORICO:")
        colegios.take(25).forEach { col ->
            sb.appendLine(
                "- [${col.codigo}] ${col.nombre} | ${col.localidad}" +
                    (if (!col.barrioValencia.isNullOrBlank()) " (${col.barrioValencia})" else "") +
                    " | total=${col.totalOfertadas} (vac=${col.vacantes}, det=${col.sustitucionesDeterminadas}, indet=${col.sustitucionesIndeterminadas}) | ultima=${col.ultimaFecha}"
            )
        }

        sb.appendLine("\nCENTROS_GEOLOCALIZADOS: ${centros.count { it.latitud != null && it.longitud != null }}/${centros.size}")

        // Match specific query tokens to schools / barrios / localidades / observations
        val queryTokens = tokenizeQuery(question)
        if (queryTokens.isNotEmpty()) {
            val matchedPlazas = allPlazas.filter { item ->
                val hay = normalize(
                    listOfNotNull(
                        item.plaza.centroCodigo,
                        item.plaza.centroNombre,
                        item.plaza.localidad,
                        item.plaza.pedania,
                        item.centro?.barrioValencia,
                        item.centro?.distritoValencia,
                        item.plaza.especialidadCodigo,
                        item.plaza.especialidadNombre,
                        item.plaza.tipoPlaza,
                        item.plaza.observaciones
                    ).joinToString(" ")
                )
                queryTokens.any { token -> token in hay }
            }.sortedByDescending { it.plaza.fechaAdjudicacion }

            if (matchedPlazas.isNotEmpty()) {
                sb.appendLine("\nCOINCIDENCIAS_DETALLADAS_PARA_LA_PREGUNTA (${matchedPlazas.size} total, mostrando hasta 55 más recientes):")
                matchedPlazas.take(55).forEach { item ->
                    val p = item.plaza
                    val barrio = item.centro?.barrioValencia?.takeIf { it.isNotBlank() }?.let { " | barrio=$it" }.orEmpty()
                    val obs = p.observaciones.takeIf { it.isNotBlank() }?.let { " | obs=\"${it.take(120)}\"" }.orEmpty()
                    val req = p.reqLing.takeIf { it.isNotBlank() }?.let { " | req=$it" }.orEmpty()
                    val itin = if (p.itinerante) " | itinerante" else ""
                    val horas = if (p.horasInferidaCompleta) "23h(completa)" else "${p.horas}h"
                    sb.appendLine(
                        "- ${p.fechaAdjudicacion} | [${p.centroCodigo}] ${p.centroNombre} (${p.localidad})$barrio | " +
                            "${p.especialidadCodigo} ${p.especialidadGrupo} | ${p.tipoPlaza} | $horas$req$itin$obs"
                    )
                }

                // Exact summary per matched school so LLM never miscounts
                val bySchool = matchedPlazas.groupBy { it.plaza.centroCodigo to it.plaza.centroNombre }
                if (bySchool.size in 1..15) {
                    sb.appendLine("\nRESUMEN_EXACTO_COLEGIOS_COINCIDENTES:")
                    bySchool.entries.sortedByDescending { it.value.size }.forEach { (k, list) ->
                        val vac = list.count { it.plaza.tipoPlaza == PlazaTypes.VACANTE }
                        val det = list.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_DETERMINADA }
                        val indet = list.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_INDETERMINADA }
                        val latestInSchool = list.count { it.plaza.fechaAdjudicacion == latestDate }
                        sb.appendLine(
                            "- [${k.first}] ${k.second}: total_hist=${list.size}, ultima_conv=$latestInSchool, vac=$vac, det=$det, indet=$indet, fechas=${list.map { it.plaza.fechaAdjudicacion }.distinct().sortedDescending().take(6).joinToString(",")}"
                        )
                    }
                }
            }
        }

        return sb.toString()
    }

    private fun appendBreakdownLine(sb: StringBuilder, label: String, list: List<PlazaConCentro>) {
        val vac = list.count { it.plaza.tipoPlaza == PlazaTypes.VACANTE }
        val det = list.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_DETERMINADA }
        val indet = list.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_INDETERMINADA }
        val comp = list.count { it.plaza.horas >= 22.99 }
        val parc = list.size - comp
        sb.appendLine("- $label: total=${list.size} (vac=$vac, sust_det=$det, sust_indet=$indet, completas23h=$comp, parciales=$parc)")
    }

    internal fun tokenizeQuery(question: String): List<String> {
        return normalize(question)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .distinct()
    }

    internal fun normalize(raw: String): String {
        val nfd = Normalizer.normalize(raw.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return nfd.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }
}
