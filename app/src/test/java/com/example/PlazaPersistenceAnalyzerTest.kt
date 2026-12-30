package com.example

import com.example.data.db.PlazaConCentro
import com.example.data.db.PlazaEntity
import com.example.data.pdf.CoverageStatus
import com.example.data.pdf.PlazaPersistenceAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Test

class PlazaPersistenceAnalyzerTest {

    private fun makePlaza(
        centroCodigo: String,
        lloc: String,
        especialidadCodigo: String = "128",
        fecha: String
    ) = PlazaConCentro(
        plaza = PlazaEntity(
            convocatoriaId = 1L,
            dedupKey = "$fecha|$centroCodigo|$lloc|$especialidadCodigo",
            especialidadGrupo = "PRIMARIA",
            especialidadCodigo = especialidadCodigo,
            especialidadNombre = "Primaria",
            cuerpo = "CUERPO DE MAESTROS",
            provincia = "València",
            localidad = "València",
            centroCodigo = centroCodigo,
            centroNombre = "CEIP Test",
            lloc = lloc,
            horasRaw = "23",
            horas = 23.0,
            horasInferidaCompleta = true,
            reqLing = "",
            itinerante = false,
            tipoPlaza = "SUSTITUCIÓN DETERMINADA",
            esSustitucionConfirmada = true,
            pdfPage = 1,
            pdfRowNumber = 1,
            fechaAdjudicacion = fecha
        ),
        centro = null
    )

    @Test
    fun classifiesAllFourCoverageStatesCorrectly() {
        val allDates = listOf("2026-01-10", "2026-01-17", "2026-01-24")
        val plazas = listOf(
            // Appeared only on 2026-01-10 then vanished -> COBERTURA_INMEDIATA
            makePlaza("46000001", "L001", fecha = "2026-01-10"),
            // Appeared on 2026-01-10 and 2026-01-17 then vanished -> CUBIERTA_TRAS_REITERACION
            makePlaza("46000001", "L002", fecha = "2026-01-10"),
            makePlaza("46000001", "L002", fecha = "2026-01-17"),
            // Appeared on 2026-01-17 and still on latest 2026-01-24 -> REITERADA_NO_CUBIERTA
            makePlaza("46000001", "L003", fecha = "2026-01-17"),
            makePlaza("46000001", "L003", fecha = "2026-01-24"),
            // Appeared only on latest 2026-01-24 -> OFERTA_UNICA
            makePlaza("46000001", "L004", fecha = "2026-01-24")
        )

        val metrics = PlazaPersistenceAnalyzer.analyze(plazas, allDates)
        val byLloc = metrics.associateBy { it.lloc }

        assertEquals(CoverageStatus.COBERTURA_INMEDIATA, byLloc["L001"]?.estadoCobertura)
        assertEquals(1, byLloc["L001"]?.vecesOfertada)

        assertEquals(CoverageStatus.CUBIERTA_TRAS_REITERACION, byLloc["L002"]?.estadoCobertura)
        assertEquals(2, byLloc["L002"]?.vecesOfertada)
        assertEquals(7L, byLloc["L002"]?.diasEnOferta)

        assertEquals(CoverageStatus.REITERADA_NO_CUBIERTA, byLloc["L003"]?.estadoCobertura)
        assertEquals(2, byLloc["L003"]?.vecesOfertada)

        assertEquals(CoverageStatus.OFERTA_UNICA, byLloc["L004"]?.estadoCobertura)
        assertEquals(1, byLloc["L004"]?.vecesOfertada)

        val summary = PlazaPersistenceAnalyzer.summarizeBySchool(metrics, "46000001")
        assertEquals(4, summary.plazasUnicas)
        assertEquals(1, summary.cubiertasInmediatas)
        assertEquals(1, summary.reiteradasSinCubrir)
        assertEquals(1, summary.cubiertasTrasReiteracion)
        assertEquals(1, summary.ofertasUnicas)
    }

    @Test
    fun distinguishesAdjudicatedDesertedAndNewDistinctLlocAtSameSchool() {
        fun makeSituacionPlaza(
            lloc: String,
            fecha: String,
            situacion: String
        ) = makePlaza("46011111", lloc, "128", fecha).let { item ->
            item.copy(plaza = item.plaza.copy(situacionPlaza = situacion))
        }

        val mixed = listOf(
            // Lloc A: offered 2026-12-09 and confirmed ADJUDICADA in 2026-12-09 lis_mae
            makeSituacionPlaza("100001", "2026-12-09", "OFERTADA"),
            makeSituacionPlaza("100001", "2026-12-09", "ADJUDICADA"),
            // Lloc B: offered 2026-12-09 and 2026-12-15, NOT in lis_mae -> REITERADA_NO_CUBIERTA
            makeSituacionPlaza("100002", "2026-12-09", "OFERTADA"),
            makeSituacionPlaza("100002", "2026-12-15", "OFERTADA"),
            // Lloc C: new distinct lloc at same school on 2026-12-15, resolution published for 2026-12-15 without adjudicating C -> QUEDO_DESIERTA
            makeSituacionPlaza("100003", "2026-12-15", "OFERTADA")
        )

        val metrics = PlazaPersistenceAnalyzer.analyze(
            allPlazas = mixed,
            allConvocatoriaDates = listOf("2026-12-09", "2026-12-15"),
            resolutionDates = setOf("2026-12-09", "2026-12-15")
        )
        val byLloc = metrics.associateBy { it.lloc }

        val mA = byLloc["100001"]!!
        assertEquals(CoverageStatus.COBERTURA_INMEDIATA, mA.estadoCobertura)
        assertEquals(true, mA.confirmadaPorResolucion)
        assertEquals("2026-12-09", mA.fechaAdjudicacionResuelta)
        assertEquals(false, mA.desiertaEnResolucion)

        val mB = byLloc["100002"]!!
        assertEquals(CoverageStatus.REITERADA_NO_CUBIERTA, mB.estadoCobertura)
        assertEquals(2, mB.vecesOfertada)
        assertEquals(true, mB.desiertaEnResolucion)

        val mC = byLloc["100003"]!!
        assertEquals(CoverageStatus.QUEDO_DESIERTA, mC.estadoCobertura)
        assertEquals(true, mC.desiertaEnResolucion)
        assertEquals(3, mC.distinctLlocsSameSchoolSpec)
        assertEquals(true, mC.esNuevaRespectoAOtraDelCentro)

        val summary = PlazaPersistenceAnalyzer.summarizeBySchool(metrics, "46011111")
        assertEquals(3, summary.plazasUnicas)
        assertEquals(1, summary.cubiertasInmediatas)
        assertEquals(1, summary.reiteradasSinCubrir)
        assertEquals(1, summary.desiertasEnResolucion)
    }
}
