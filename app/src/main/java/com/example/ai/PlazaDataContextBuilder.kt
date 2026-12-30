package com.example.ai

import com.example.data.db.CentroEntity
import com.example.data.db.ConvocatoriaEntity
import com.example.data.db.PlazaConCentro
import com.example.data.geo.ValenciaGeoCatalog
import com.example.data.holidays.MadridTime
import com.example.data.model.ColegioSummary
import com.example.data.model.PlazaTypes
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale

object PlazaDataContextBuilder {

    private val STOP_WORDS = setOf(
        "que", "cual", "cuales", "cuanto", "cuanta", "cuantos", "cuantas", "cuando", "donde",
        "como", "quien", "para", "por", "con", "sin", "los", "las", "una", "uno", "unos",
        "unas", "del", "al", "en", "de", "la", "el", "es", "son", "hay", "ha", "han", "esta",
        "estan", "este", "eso", "esa", "plaza", "plazas", "centro", "centros",
        "colegio", "colegios", "ultimos", "ultimas", "ultimo", "ultima", "mes", "meses",
        "dia", "dias", "ano", "anos", "ahora", "disponible", "disponibles", "ofertado",
        "ofertadas", "salio", "convocatoria", "convocatorias", "valencia", "dime",
        "muestra", "abre", "abrir", "buscar", "busca", "filtra", "filtrar", "ver", "quiero",
        "sobre", "mas", "menos", "todos", "todas", "tiene", "tienen", "fue", "documento",
        "informe", "pdf", "tabla", "lista", "listado", "preparame", "hazme", "genera", "crea"
    )

    fun buildContextSnapshot(
        question: String,
        convocatorias: List<ConvocatoriaEntity>,
        allPlazas: List<PlazaConCentro>,
        colegios: List<ColegioSummary>,
        centros: List<CentroEntity>,
        forDocument: Boolean = false,
        allMixedForPersistence: List<PlazaConCentro> = allPlazas
    ): String {
        val sb = StringBuilder(if (forDocument) 24576 else 10240)
        val todayIso = MadridTime.todayIso()
        val today = runCatching { LocalDate.parse(todayIso) }.getOrNull() ?: LocalDate.now()
        val cutoff30 = today.minusDays(30).toString()
        val cutoff90 = today.minusDays(90).toString()
        val cutoff365 = today.minusDays(365).toString()

        val activeConvs = convocatorias.filter { it.isActiveVersion }.sortedByDescending { it.fechaAdjudicacion }
        val latestConv = activeConvs.firstOrNull()
        val latestDate = latestConv?.fechaAdjudicacion.orEmpty()
        val latestPlazas = latestConv?.let { c ->
            allPlazas.filter { it.plaza.convocatoriaId == c.id }
        }.orEmpty()

        sb.appendLine("FECHA_HOY_MADRID: $todayIso")
        sb.appendLine("FECHAS_VENTANAS: 30d>=$cutoff30 | 3m(90d)>=$cutoff90 | 12m(365d)>=$cutoff365")
        sb.appendLine("ESPECIALIDADES_APP: 120=INFANTIL, 121=INGLES, 128=PRIMARIA, 153=FPA_MAESTROS")
        sb.appendLine("CONVOCATORIAS_ACTIVAS_TOTAL: ${activeConvs.size}")
        if (activeConvs.isEmpty()) {
            sb.appendLine("ESTADO_DATOS: Aún no hay convocatorias ni plazas descargadas en la app.")
            return sb.toString()
        }

        sb.appendLine("\nULTIMAS_CONVOCATORIAS:")
        activeConvs.take(if (forDocument) 25 else 15).forEach { c ->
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

        sb.appendLine("\nRESUMEN_POR_TERRITORIO_Y_ESPECIALIDAD:")
        val valenciaCiudadPlazas = allPlazas.filter { isValenciaCiudad(it) }
        val valenciaProvPueblos = allPlazas.filter {
            !isValenciaCiudad(it) && normalize(it.plaza.provincia).contains("valenc")
        }
        val alicantePlazas = allPlazas.filter { normalize(it.plaza.provincia).contains("alacant") || normalize(it.plaza.provincia).contains("alicant") }
        val castellonPlazas = allPlazas.filter { normalize(it.plaza.provincia).contains("castell") }
        appendBreakdownLine(sb, "VALENCIA_CIUDAD (solo casco urbano)", valenciaCiudadPlazas)
        appendBreakdownLine(sb, "VALENCIA_PROVINCIA_PUEBLOS (sin València ciudad)", valenciaProvPueblos)
        appendBreakdownLine(sb, "ALICANTE", alicantePlazas)
        appendBreakdownLine(sb, "CASTELLON", castellonPlazas)

        sb.appendLine("\nRESUMEN_MENSUAL_GLOBAL:")
        allPlazas.groupBy { it.plaza.fechaAdjudicacion.take(7) }
            .toSortedMap()
            .entries.toList().takeLast(if (forDocument) 18 else 12)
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

        // Exact top schools in VALÈNCIA CIUDAD (strictly urban, excluding province pueblos!)
        val topLimit = if (forDocument) 20 else 10
        if (valenciaCiudadPlazas.isNotEmpty()) {
            sb.appendLine("\nTOP_COLEGIOS_VALENCIA_CIUDAD_ULTIMOS_3_MESES (desde $cutoff90):")
            val vlc90 = valenciaCiudadPlazas.filter { it.plaza.fechaAdjudicacion >= cutoff90 }
            appendTopSchoolsSection(sb, vlc90, topLimit)

            sb.appendLine("\nTOP_COLEGIOS_VALENCIA_CIUDAD_PRIMARIA_ULTIMOS_3_MESES (desde $cutoff90):")
            appendTopSchoolsSection(sb, vlc90.filter { it.plaza.especialidadGrupo == "PRIMARIA" }, topLimit)

            if (forDocument) {
                sb.appendLine("\nTOP_COLEGIOS_VALENCIA_CIUDAD_INFANTIL_ULTIMOS_3_MESES (desde $cutoff90):")
                appendTopSchoolsSection(sb, vlc90.filter { it.plaza.especialidadGrupo == "INFANTIL" }, 15)

                sb.appendLine("\nTOP_COLEGIOS_VALENCIA_CIUDAD_INGLES_ULTIMOS_3_MESES (desde $cutoff90):")
                appendTopSchoolsSection(sb, vlc90.filter { it.plaza.especialidadGrupo == "INGLES" }, 15)

                sb.appendLine("\nTOP_COLEGIOS_VALENCIA_CIUDAD_FPA_ULTIMOS_3_MESES (desde $cutoff90):")
                appendTopSchoolsSection(sb, vlc90.filter { it.plaza.especialidadGrupo == "FPA" }, 15)

                sb.appendLine("\nTOP_COLEGIOS_VALENCIA_CIUDAD_HISTORICO_TOTAL:")
                appendTopSchoolsSection(sb, valenciaCiudadPlazas, 25)
            }
        }

        if (forDocument) {
            val all90 = allPlazas.filter { it.plaza.fechaAdjudicacion >= cutoff90 }
            sb.appendLine("\nTOP_COLEGIOS_TODAS_PROVINCIAS_ULTIMOS_3_MESES (desde $cutoff90):")
            appendTopSchoolsSection(sb, all90, 20)

            sb.appendLine("\nTOP_COLEGIOS_TODAS_PROVINCIAS_PRIMARIA_ULTIMOS_3_MESES (desde $cutoff90):")
            appendTopSchoolsSection(sb, all90.filter { it.plaza.especialidadGrupo == "PRIMARIA" }, 20)

            sb.appendLine("\nTOP_COLEGIOS_TODAS_PROVINCIAS_INFANTIL_ULTIMOS_3_MESES (desde $cutoff90):")
            appendTopSchoolsSection(sb, all90.filter { it.plaza.especialidadGrupo == "INFANTIL" }, 15)

            sb.appendLine("\nTOP_COLEGIOS_TODAS_PROVINCIAS_INGLES_ULTIMOS_3_MESES (desde $cutoff90):")
            appendTopSchoolsSection(sb, all90.filter { it.plaza.especialidadGrupo == "INGLES" }, 15)

            val all30 = allPlazas.filter { it.plaza.fechaAdjudicacion >= cutoff30 }
            sb.appendLine("\nRESUMEN_ULTIMOS_30_DIAS (desde $cutoff30):")
            appendBreakdownLine(sb, "ULTIMOS_30D_TOTAL", all30)
            all30.groupBy { it.plaza.especialidadGrupo }.forEach { (g, list) ->
                appendBreakdownLine(sb, "ULTIMOS_30D_$g", list)
            }
        }

        // València urban neighborhoods breakdown
        val valenciaBarriosAll = valenciaCiudadPlazas
            .filter { !it.centro?.barrioValencia.isNullOrBlank() }
            .groupBy { ValenciaGeoCatalog.canonicalUrbanBarrioLabel(it.centro!!.barrioValencia) ?: it.centro.barrioValencia!!.trim() }
        if (valenciaBarriosAll.isNotEmpty()) {
            sb.appendLine("\nBARRIOS_VALENCIA_CIUDAD (total_hist | ult_3m | ultima_conv | vac | sust_det | sust_indet):")
            valenciaBarriosAll.entries
                .sortedByDescending { it.value.size }
                .forEach { (barrio, list) ->
                    val in90 = list.count { it.plaza.fechaAdjudicacion >= cutoff90 }
                    val inLatest = list.count { it.plaza.fechaAdjudicacion == latestDate }
                    val vac = list.count { it.plaza.tipoPlaza == PlazaTypes.VACANTE }
                    val det = list.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_DETERMINADA }
                    val indet = list.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_INDETERMINADA }
                    sb.appendLine("- $barrio: hist=${list.size}, ult3m=$in90, ultima=$inLatest, vac=$vac, det=$det, indet=$indet")
                }
        }

        // Top municipalities (pueblos separated from València ciudad)
        sb.appendLine("\nTOP_PUEBLOS_Y_MUNICIPIOS:")
        allPlazas.groupBy { it.plaza.localidad.ifBlank { "SIN_LOCALIDAD" } }
            .entries.sortedByDescending { it.value.size }.take(25)
            .forEach { (loc, list) ->
                val in90 = list.count { it.plaza.fechaAdjudicacion >= cutoff90 }
                val inLatest = list.count { it.plaza.fechaAdjudicacion == latestDate }
                sb.appendLine("- $loc: hist=${list.size}, ult3m=$in90, ultima=$inLatest")
            }

        // Top schools overall
        sb.appendLine("\nTOP_COLEGIOS_HISTORICO:")
        colegios.take(if (forDocument) 30 else 25).forEach { col ->
            sb.appendLine(
                "- [${col.codigo}] ${col.nombre} | ${col.localidad}" +
                    (if (!col.barrioValencia.isNullOrBlank()) " (${col.barrioValencia})" else "") +
                    " | total=${col.totalOfertadas} (vac=${col.vacantes}, det=${col.sustitucionesDeterminadas}, indet=${col.sustitucionesIndeterminadas}) | ultima=${col.ultimaFecha}"
            )
        }

        sb.appendLine("\nCENTROS_GEOLOCALIZADOS: ${centros.count { it.latitud != null && it.longitud != null }}/${centros.size}")

        val persistenceMetrics = com.example.data.pdf.PlazaPersistenceAnalyzer.analyzeWithConvocatorias(
            allPlazas = allMixedForPersistence,
            convocatorias = convocatorias
        )
        if (persistenceMetrics.isNotEmpty()) {
            val repeatedOpen = persistenceMetrics.filter {
                it.estadoCobertura == com.example.data.pdf.CoverageStatus.REITERADA_NO_CUBIERTA
            }
            val desertedLatest = persistenceMetrics.filter {
                it.estadoCobertura == com.example.data.pdf.CoverageStatus.QUEDO_DESIERTA
            }
            val coveredAfterRepeat = persistenceMetrics.filter {
                it.estadoCobertura == com.example.data.pdf.CoverageStatus.CUBIERTA_TRAS_REITERACION
            }
            val immediate = persistenceMetrics.count {
                it.estadoCobertura == com.example.data.pdf.CoverageStatus.COBERTURA_INMEDIATA
            }
            val confirmedAdjCount = persistenceMetrics.count { it.confirmadaPorResolucion }
            sb.appendLine(
                "\nPERSISTENCIA_Y_RESOLUCIONES_ANONIMIZADAS (sin nombres ni DNI): " +
                    "plazas_unicas=${persistenceMetrics.size}, " +
                    "confirmadas_en_resolucion=$confirmedAdjCount, " +
                    "cubiertas_inmediatas=$immediate, " +
                    "cubiertas_tras_reiteracion=${coveredAfterRepeat.size}, " +
                    "reiteradas_sin_cubrir=${repeatedOpen.size}, " +
                    "sin_adjudicar_en_ultima_resolucion=${desertedLatest.size}"
            )
            repeatedOpen.take(if (forDocument) 20 else 10).forEach { m ->
                sb.appendLine(
                    "- REITERADA_ABIERTA (MISMO LLOC): [${m.centroCodigo}] ${m.centroNombre} (${m.localidad}) | lloc=${m.lloc} | " +
                        "${m.especialidadCodigo} ${m.especialidadGrupo} | veces=${m.vecesOfertada} | desde=${m.primeraFechaOferta} hasta=${m.ultimaFechaOferta}"
                )
            }
            desertedLatest.take(if (forDocument) 15 else 8).forEach { m ->
                sb.appendLine(
                    "- DESIERTA_EN_RESOLUCION (SEGUIRA LIBRE): [${m.centroCodigo}] ${m.centroNombre} (${m.localidad}) | lloc=${m.lloc} | " +
                        "${m.especialidadCodigo} ${m.especialidadGrupo} | oferta=${m.ultimaFechaOferta}"
                )
            }
            coveredAfterRepeat.take(if (forDocument) 15 else 8).forEach { m ->
                sb.appendLine(
                    "- CUBIERTA_TRAS_REPETIR: [${m.centroCodigo}] ${m.centroNombre} (${m.localidad}) | lloc=${m.lloc} | " +
                        "${m.especialidadCodigo} ${m.especialidadGrupo} | veces=${m.vecesOfertada} | desde=${m.primeraFechaOferta} hasta=${m.ultimaFechaOferta}" +
                        if (m.confirmadaPorResolucion) " | resolucion=${m.fechaAdjudicacionResuelta}" else ""
                )
            }
        }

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
                        item.plaza.provincia,
                        item.centro?.barrioValencia,
                        item.centro?.distritoValencia,
                        item.plaza.especialidadCodigo,
                        item.plaza.especialidadNombre,
                        item.plaza.especialidadGrupo,
                        item.plaza.tipoPlaza,
                        item.plaza.reqLing,
                        item.plaza.observaciones
                    ).joinToString(" ")
                )
                queryTokens.any { token -> token in hay }
            }.sortedByDescending { it.plaza.fechaAdjudicacion }

            if (matchedPlazas.isNotEmpty()) {
                val maxRows = if (forDocument) 85 else 55
                sb.appendLine("\nCOINCIDENCIAS_DETALLADAS_PARA_LA_PREGUNTA (${matchedPlazas.size} total, mostrando hasta $maxRows más recientes):")
                matchedPlazas.take(maxRows).forEach { item ->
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
                if (bySchool.size in 1..25) {
                    sb.appendLine("\nRESUMEN_EXACTO_COLEGIOS_COINCIDENTES:")
                    bySchool.entries.sortedByDescending { it.value.size }.forEach { (k, list) ->
                        val vac = list.count { it.plaza.tipoPlaza == PlazaTypes.VACANTE }
                        val det = list.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_DETERMINADA }
                        val indet = list.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_INDETERMINADA }
                        val latestInSchool = list.count { it.plaza.fechaAdjudicacion == latestDate }
                        val barrio = list.firstNotNullOfOrNull { it.centro?.barrioValencia?.takeIf { b -> b.isNotBlank() } }.orEmpty()
                        sb.appendLine(
                            "- [${k.first}] ${k.second}${if (barrio.isNotBlank()) " ($barrio)" else ""}: total_hist=${list.size}, ultima_conv=$latestInSchool, vac=$vac, det=$det, indet=$indet, fechas=${list.map { it.plaza.fechaAdjudicacion }.distinct().sortedDescending().take(6).joinToString(",")}"
                        )
                    }
                }
            }
        }

        return sb.toString()
    }

    private fun isValenciaCiudad(item: PlazaConCentro): Boolean {
        val loc = item.centro?.localidad?.ifBlank { item.plaza.localidad } ?: item.plaza.localidad
        val ped = item.centro?.pedania?.ifBlank { item.plaza.pedania } ?: item.plaza.pedania
        return ValenciaGeoCatalog.isValenciaCiudadCenter(loc, ped, item.centro?.barrioValencia)
    }

    private fun appendTopSchoolsSection(
        sb: StringBuilder,
        list: List<PlazaConCentro>,
        limit: Int
    ) {
        if (list.isEmpty()) {
            sb.appendLine("- (sin registros en este filtro/ventana)")
            return
        }
        list.groupBy { it.plaza.centroCodigo }
            .entries
            .sortedByDescending { it.value.size }
            .take(limit)
            .forEachIndexed { idx, (code, plazas) ->
                val sample = plazas.first()
                val nombre = sample.centro?.nombre?.ifBlank { sample.plaza.centroNombre } ?: sample.plaza.centroNombre
                val loc = sample.centro?.localidad?.ifBlank { sample.plaza.localidad } ?: sample.plaza.localidad
                val barrio = sample.centro?.barrioValencia?.takeIf { it.isNotBlank() }?.let { " | barrio=$it" }.orEmpty()
                val vac = plazas.count { it.plaza.tipoPlaza == PlazaTypes.VACANTE }
                val det = plazas.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_DETERMINADA }
                val indet = plazas.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_INDETERMINADA }
                val lastDate = plazas.maxOfOrNull { it.plaza.fechaAdjudicacion }.orEmpty()
                sb.appendLine(
                    "${idx + 1}. [$code] $nombre | $loc$barrio | total=${plazas.size} (vac=$vac, det=$det, indet=$indet) | ultima=$lastDate"
                )
            }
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
