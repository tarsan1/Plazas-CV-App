package com.example.data.pdf

import com.example.data.db.ConvocatoriaEntity
import com.example.data.db.PlazaConCentro
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Anonymized plaza persistence / turnover classification across convocatorias
 * (offered listings + Maestros resolution outcomes).
 * Never reads or stores any personal data (no names, DNI, NIF, or NIE).
 */
enum class CoverageStatus(val label: String) {
    COBERTURA_INMEDIATA("Cubierta en la 1.ª convocatoria"),
    REITERADA_NO_CUBIERTA("Repetida en varias convocatorias sin cubrir"),
    CUBIERTA_TRAS_REITERACION("Cubierta tras salir varias veces"),
    QUEDO_DESIERTA("Sin adjudicar en resolución (seguirá libre)"),
    OFERTA_UNICA("Ofertada una vez (última convocatoria)")
}

data class PlazaPersistenceMetric(
    val plazaKey: String,
    val centroCodigo: String,
    val centroNombre: String,
    val localidad: String,
    val especialidadCodigo: String,
    val especialidadGrupo: String,
    val lloc: String,
    val tipoPlaza: String,
    val vecesOfertada: Int,
    val primeraFechaOferta: String,
    val ultimaFechaOferta: String,
    val diasEnOferta: Long,
    val estadoCobertura: CoverageStatus,
    val fechaAdjudicacionResuelta: String? = null,
    val confirmadaPorResolucion: Boolean = false,
    val desiertaEnResolucion: Boolean = false,
    val distinctLlocsSameSchoolSpec: Int = 1,
    val esNuevaRespectoAOtraDelCentro: Boolean = false
)

data class SchoolPersistenceSummary(
    val centroCodigo: String,
    val plazasUnicas: Int,
    val cubiertasInmediatas: Int,
    val reiteradasSinCubrir: Int,
    val cubiertasTrasReiteracion: Int,
    val desiertasEnResolucion: Int,
    val ofertasUnicas: Int
)

/**
 * Pure Kotlin analyzer that tracks whether the exact same anonymized plaza
 * (`centroCodigo|lloc|especialidadCodigo`) was picked up immediately, stayed desert
 * in resolution (`lis_mae`) across convocatorias, or is a new distinct `lloc` at the same school.
 */
object PlazaPersistenceAnalyzer {

    fun plazaKeyFor(centroCodigo: String, lloc: String, especialidadCodigo: String): String {
        val c = centroCodigo.trim().uppercase()
        val l = lloc.trim().uppercase()
        val e = especialidadCodigo.trim().uppercase()
        return "$c|$l|$e"
    }

    fun analyzeWithConvocatorias(
        allPlazas: List<PlazaConCentro>,
        convocatorias: List<ConvocatoriaEntity>
    ): List<PlazaPersistenceMetric> {
        val activeConvs = convocatorias.filter { it.isActiveVersion }
        val resolutionDates = activeConvs
            .filter {
                it.tipoDocumento == "ADJUDICACION_MAESTROS" ||
                    it.tipoDocumento == "ANEXO_ADJUDICACION"
            }
            .map { it.fechaAdjudicacion }
            .filter { it.isNotBlank() }
            .toSet()
        val offeredDates = activeConvs
            .filter {
                it.tipoDocumento != "ADJUDICACION_MAESTROS" &&
                    it.tipoDocumento != "ANEXO_ADJUDICACION"
            }
            .map { it.fechaAdjudicacion }
            .filter { it.isNotBlank() }
            .distinct()
        return analyze(
            allPlazas = allPlazas,
            allConvocatoriaDates = offeredDates,
            resolutionDates = resolutionDates
        )
    }

    fun analyze(
        allPlazas: List<PlazaConCentro>,
        allConvocatoriaDates: List<String> = emptyList(),
        resolutionDates: Set<String> = emptySet()
    ): List<PlazaPersistenceMetric> {
        if (allPlazas.isEmpty()) return emptyList()

        val offeredPlazasAll = allPlazas.filter { it.plaza.situacionPlaza != "ADJUDICADA" }
        val inferredResolutionDates = (
            resolutionDates +
                allPlazas.filter { it.plaza.situacionPlaza == "ADJUDICADA" }
                    .map { it.plaza.fechaAdjudicacion }
            ).filter { it.isNotBlank() }.toSet()

        val sortedOfferedDates = (allConvocatoriaDates + offeredPlazasAll.map { it.plaza.fechaAdjudicacion })
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
        val latestOfferDate = sortedOfferedDates.lastOrNull().orEmpty()

        val rawMetrics = allPlazas
            .filter { it.plaza.centroCodigo.isNotBlank() && it.plaza.lloc.isNotBlank() }
            .groupBy { item ->
                plazaKeyFor(
                    centroCodigo = item.plaza.centroCodigo,
                    lloc = item.plaza.lloc,
                    especialidadCodigo = item.plaza.especialidadCodigo
                )
            }
            .map { (key, occurrences) ->
                val ofertas = occurrences.filter { it.plaza.situacionPlaza != "ADJUDICADA" }
                    .sortedBy { it.plaza.fechaAdjudicacion }
                val adjudicaciones = occurrences.filter { it.plaza.situacionPlaza == "ADJUDICADA" }
                    .sortedBy { it.plaza.fechaAdjudicacion }

                val offerDates = ofertas.map { it.plaza.fechaAdjudicacion }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .sorted()
                val adjDates = adjudicaciones.map { it.plaza.fechaAdjudicacion }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .sorted()

                val sampleItem = (ofertas.lastOrNull() ?: adjudicaciones.last())
                val sample = sampleItem.plaza

                if (offerDates.isEmpty() && adjDates.isNotEmpty()) {
                    val adjDate = adjDates.last()
                    PlazaPersistenceMetric(
                        plazaKey = key,
                        centroCodigo = sample.centroCodigo,
                        centroNombre = sampleItem.centro?.nombre?.ifBlank { sample.centroNombre } ?: sample.centroNombre,
                        localidad = sampleItem.centro?.localidad?.ifBlank { sample.localidad } ?: sample.localidad,
                        especialidadCodigo = sample.especialidadCodigo,
                        especialidadGrupo = sample.especialidadGrupo,
                        lloc = sample.lloc,
                        tipoPlaza = sample.tipoPlaza,
                        vecesOfertada = adjDates.size,
                        primeraFechaOferta = adjDates.first(),
                        ultimaFechaOferta = adjDate,
                        diasEnOferta = 0L,
                        estadoCobertura = CoverageStatus.COBERTURA_INMEDIATA,
                        fechaAdjudicacionResuelta = adjDate,
                        confirmadaPorResolucion = true,
                        desiertaEnResolucion = false
                    )
                } else {
                    val firstDate = offerDates.firstOrNull().orEmpty()
                    val lastDate = offerDates.lastOrNull().orEmpty()
                    val count = offerDates.size.coerceAtLeast(1)
                    val stillOpenInLatest = lastDate.isNotBlank() && lastDate == latestOfferDate
                    val hasLaterCall = latestOfferDate.isNotBlank() && lastDate < latestOfferDate

                    val confirmedAdjDate = adjDates.lastOrNull { it >= lastDate } ?: adjDates.lastOrNull()
                    val confirmadaPorResolucion = confirmedAdjDate != null &&
                        (confirmadaInSameOrAfterOffer(confirmedAdjDate, lastDate))
                    val matchingResolutionOnLatest = lastDate.isNotBlank() &&
                        inferredResolutionDates.any { it >= lastDate }
                    val desiertaEnResolucion = !confirmadaPorResolucion &&
                        stillOpenInLatest &&
                        matchingResolutionOnLatest

                    val status = when {
                        count >= 2 && confirmadaPorResolucion -> CoverageStatus.CUBIERTA_TRAS_REITERACION
                        count >= 2 && stillOpenInLatest -> CoverageStatus.REITERADA_NO_CUBIERTA
                        count >= 2 && hasLaterCall -> CoverageStatus.CUBIERTA_TRAS_REITERACION
                        count == 1 && (confirmadaPorResolucion || hasLaterCall) -> CoverageStatus.COBERTURA_INMEDIATA
                        desiertaEnResolucion -> CoverageStatus.QUEDO_DESIERTA
                        else -> CoverageStatus.OFERTA_UNICA
                    }

                    val endDateForSpan = confirmedAdjDate?.takeIf { it > lastDate } ?: lastDate
                    val daysSpan = runCatching {
                        ChronoUnit.DAYS.between(
                            LocalDate.parse(firstDate),
                            LocalDate.parse(endDateForSpan)
                        ).coerceAtLeast(0L)
                    }.getOrDefault(0L)

                    PlazaPersistenceMetric(
                        plazaKey = key,
                        centroCodigo = sample.centroCodigo,
                        centroNombre = sampleItem.centro?.nombre?.ifBlank { sample.centroNombre } ?: sample.centroNombre,
                        localidad = sampleItem.centro?.localidad?.ifBlank { sample.localidad } ?: sample.localidad,
                        especialidadCodigo = sample.especialidadCodigo,
                        especialidadGrupo = sample.especialidadGrupo,
                        lloc = sample.lloc,
                        tipoPlaza = sample.tipoPlaza,
                        vecesOfertada = count,
                        primeraFechaOferta = firstDate,
                        ultimaFechaOferta = lastDate,
                        diasEnOferta = daysSpan,
                        estadoCobertura = status,
                        fechaAdjudicacionResuelta = if (confirmadaPorResolucion) confirmedAdjDate else null,
                        confirmadaPorResolucion = confirmadaPorResolucion,
                        desiertaEnResolucion = desiertaEnResolucion
                    )
                }
            }

        val bySchoolAndSpec = rawMetrics.groupBy {
            "${it.centroCodigo.trim().uppercase()}|${it.especialidadCodigo.trim().uppercase()}"
        }

        return rawMetrics.map { m ->
            val siblings = bySchoolAndSpec["${m.centroCodigo.trim().uppercase()}|${m.especialidadCodigo.trim().uppercase()}"].orEmpty()
            val hasEarlierSiblingCoveredOrDistinct = siblings.any { other ->
                other.plazaKey != m.plazaKey &&
                    other.primeraFechaOferta < m.primeraFechaOferta &&
                    (other.confirmadaPorResolucion ||
                        other.estadoCobertura == CoverageStatus.COBERTURA_INMEDIATA ||
                        other.estadoCobertura == CoverageStatus.CUBIERTA_TRAS_REITERACION ||
                        other.ultimaFechaOferta < m.primeraFechaOferta)
            }
            m.copy(
                distinctLlocsSameSchoolSpec = siblings.size.coerceAtLeast(1),
                esNuevaRespectoAOtraDelCentro = hasEarlierSiblingCoveredOrDistinct
            )
        }.sortedWith(
            compareByDescending<PlazaPersistenceMetric> { it.vecesOfertada }
                .thenByDescending { it.diasEnOferta }
                .thenByDescending { it.ultimaFechaOferta }
        )
    }

    private fun confirmadaInSameOrAfterOffer(adjDate: String, offerDate: String): Boolean {
        if (adjDate.isBlank() || offerDate.isBlank()) return false
        return adjDate >= offerDate
    }

    fun detectSchoolTransitionNote(metric: PlazaPersistenceMetric): String {
        return when {
            metric.confirmadaPorResolucion && metric.vecesOfertada >= 2 ->
                "Adjudicada en resolución (${metric.fechaAdjudicacionResuelta ?: metric.ultimaFechaOferta}) tras salir ${metric.vecesOfertada} veces."
            metric.confirmadaPorResolucion ->
                "Adjudicada en resolución (${metric.fechaAdjudicacionResuelta ?: metric.ultimaFechaOferta}) en la 1.ª convocatoria."
            metric.estadoCobertura == CoverageStatus.REITERADA_NO_CUBIERTA ->
                "Misma plaza sin cubrir (lloc ${metric.lloc}): repetida ${metric.vecesOfertada} veces."
            metric.estadoCobertura == CoverageStatus.QUEDO_DESIERTA ->
                "Sin adjudicar en resolución: el puesto ${metric.lloc} seguirá libre en la siguiente."
            metric.esNuevaRespectoAOtraDelCentro ->
                "Plaza nueva (lloc ${metric.lloc}): distinta de otra anterior en el mismo centro y especialidad."
            else -> metric.estadoCobertura.label
        }
    }

    fun summarizeBySchool(
        metrics: List<PlazaPersistenceMetric>,
        centroCodigo: String
    ): SchoolPersistenceSummary {
        val list = metrics.filter { it.centroCodigo == centroCodigo }
        return SchoolPersistenceSummary(
            centroCodigo = centroCodigo,
            plazasUnicas = list.size,
            cubiertasInmediatas = list.count { it.estadoCobertura == CoverageStatus.COBERTURA_INMEDIATA },
            reiteradasSinCubrir = list.count { it.estadoCobertura == CoverageStatus.REITERADA_NO_CUBIERTA },
            cubiertasTrasReiteracion = list.count { it.estadoCobertura == CoverageStatus.CUBIERTA_TRAS_REITERACION },
            desiertasEnResolucion = list.count { it.estadoCobertura == CoverageStatus.QUEDO_DESIERTA },
            ofertasUnicas = list.count { it.estadoCobertura == CoverageStatus.OFERTA_UNICA }
        )
    }
}
