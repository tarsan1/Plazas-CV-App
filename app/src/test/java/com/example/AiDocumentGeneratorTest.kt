package com.example

import com.example.ai.AiDocumentGenerator
import com.example.ai.AssistantActionType
import com.example.ai.DocMetric
import com.example.ai.DocSection
import com.example.ai.GeneratedDocumentSpec
import com.example.ai.PlazaAiAssistant
import com.example.ai.PlazaDataContextBuilder
import com.example.data.db.CentroEntity
import com.example.data.db.ConvocatoriaEntity
import com.example.data.db.PlazaConCentro
import com.example.data.db.PlazaEntity
import com.example.data.holidays.MadridTime
import com.example.data.model.SpecialtyGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiDocumentGeneratorTest {

    @Test
    fun parseDocumentSpecJsonExtractsAllFields() {
        val json = """
            {
              "title": "Top colegios de Primaria en València ciudad",
              "subtitle": "València ciudad · Primaria (128) · Últimos 3 meses",
              "summary": "Se analizan 5 plazas reales ofertadas en dos colegios del casco urbano.",
              "keyMetrics": [
                {"label": "Total plazas", "value": "5"},
                {"label": "Colegios", "value": "2"}
              ],
              "sections": [
                {
                  "heading": "Conclusiones",
                  "body": "El CEIP Pablo Neruda lidera la oferta.",
                  "bullets": ["3 sustituciones indeterminadas", "2 vacantes"]
                }
              ],
              "tableTitle": "Ranking de colegios",
              "tableHeaders": ["Colegio", "Barrio", "Plazas"],
              "tableRows": [
                {"cells": ["CEIP Pablo Neruda", "Campanar", "3"]},
                {"cells": ["CEIP Padre Manjón", "El Cabanyal", "2"]}
              ],
              "footnote": "Fuente: convocatorias archivadas en la app."
            }
        """.trimIndent()

        val spec = AiDocumentGenerator.parseDocumentSpecJson(json)
        assertEquals("Top colegios de Primaria en València ciudad", spec.title)
        assertEquals("València ciudad · Primaria (128) · Últimos 3 meses", spec.subtitle)
        assertEquals(2, spec.keyMetrics.size)
        assertEquals("5", spec.keyMetrics[0].value)
        assertEquals(1, spec.sections.size)
        assertEquals(2, spec.sections[0].bullets.size)
        assertEquals("Ranking de colegios", spec.tableTitle)
        assertEquals(listOf("Colegio", "Barrio", "Plazas"), spec.tableHeaders)
        assertEquals(2, spec.tableRows.size)
        assertEquals("CEIP Pablo Neruda", spec.tableRows[0][0])
        assertEquals("Fuente: convocatorias archivadas en la app.", spec.footnote)
    }

    @Test
    fun buildCsvIncludesBomEscapesSemicolonsAndQuotesAndPadsRows() {
        val spec = GeneratedDocumentSpec(
            title = "Informe CSV",
            subtitle = "Test",
            summary = "Resumen",
            keyMetrics = listOf(DocMetric("Total", "2")),
            sections = listOf(DocSection("Sec", "Body")),
            tableHeaders = listOf("Colegio", "Observaciones", "Plazas"),
            tableRows = listOf(
                listOf("CEIP \"Uno\"; Norte", "Sustitución\ncompleta"),
                listOf("CEIP Dos", "Normal", "1")
            )
        )

        val csv = AiDocumentGenerator.buildCsv(spec)
        assertTrue(csv.startsWith("\uFEFF"))
        val lines = csv.removePrefix("\uFEFF").trimEnd().lines()
        assertEquals("Colegio;Observaciones;Plazas", lines[0])
        assertEquals("\"CEIP \"\"Uno\"\"; Norte\";Sustitución completa;", lines[1])
        assertEquals("CEIP Dos;Normal;1", lines[2])
    }

    @Test
    fun safeFileSlugRemovesAccentsAndSymbols() {
        val slug = AiDocumentGenerator.safeFileSlug("Top colegios València — Primaria (3 meses)!")
        assertEquals("top_colegios_valencia_primaria_3_meses", slug)
    }

    @Test
    fun parseReplyJsonRecognizesCreateDocumentAction() {
        val json = """
            {
              "answer": "Puedo prepararte un informe en PDF con ese ranking.",
              "spokenAnswer": "Claro, te genero un PDF con los colegios de València ciudad que más plazas de Primaria han sacado.",
              "actionType": "CREATE_DOCUMENT",
              "actionLabel": "Crear PDF",
              "searchQuery": "Colegios de València ciudad con más plazas de Primaria en los últimos 3 meses"
            }
        """.trimIndent()

        val reply = PlazaAiAssistant.parseReplyJson(json)
        assertEquals(AssistantActionType.CREATE_DOCUMENT, reply.action.type)
        assertEquals("Crear PDF", reply.action.label)
        assertEquals(
            "Colegios de València ciudad con más plazas de Primaria en los últimos 3 meses",
            reply.action.searchQuery
        )
    }

    @Test
    fun contextBuilderForDocumentSeparatesValenciaCiudadPrimariaLastThreeMonths() {
        val today = LocalDate.parse(MadridTime.todayIso())
        val recentDate = today.minusDays(15).toString()
        val oldDate = today.minusDays(180).toString()

        val convRecent = ConvocatoriaEntity(
            id = 1,
            fechaAdjudicacion = recentDate,
            fechaDocumento = recentDate,
            titulo = "Convocatoria reciente",
            pdfUrl = "https://example.invalid/recent.pdf",
            pdfSha256 = "sha1",
            pdfLocalPath = "/tmp/recent.pdf",
            pdfFileSize = 1024L,
            pdfPageCount = 3,
            source = "WEB_MANUAL",
            detectedAtMillis = 1_000L,
            processedAtMillis = 2_000L,
            estado = "PROCESADO",
            totalRowsInPdf = 50,
            matchingRowsExtracted = 5
        )
        val convOld = ConvocatoriaEntity(
            id = 2,
            fechaAdjudicacion = oldDate,
            fechaDocumento = oldDate,
            titulo = "Convocatoria antigua",
            pdfUrl = "https://example.invalid/old.pdf",
            pdfSha256 = "sha2",
            pdfLocalPath = "/tmp/old.pdf",
            pdfFileSize = 1024L,
            pdfPageCount = 2,
            source = "WEB_MANUAL",
            detectedAtMillis = 1_000L,
            processedAtMillis = 2_000L,
            estado = "PROCESADO",
            totalRowsInPdf = 40,
            matchingRowsExtracted = 1
        )

        val cCiudadA = CentroEntity(
            codigo = "46017468", nombre = "CEIP PABLO NERUDA", localidad = "VALÈNCIA",
            provincia = "València", latitud = 39.485, longitud = -0.391,
            barrioValencia = "Campanar", distritoValencia = "Campanar"
        )
        val cCiudadB = CentroEntity(
            codigo = "46012768", nombre = "CEIP PADRE MANJÓN", localidad = "VALÈNCIA",
            provincia = "València", latitud = 39.469, longitud = -0.333,
            barrioValencia = "El Cabanyal", distritoValencia = "Poblats Marítims"
        )
        val cPuebloTorrent = CentroEntity(
            codigo = "46008498", nombre = "CEIP FEDERICO MAICAS", localidad = "TORRENT",
            provincia = "València", latitud = 39.437, longitud = -0.466
        )
        val cPuebloMislata = CentroEntity(
            codigo = "46005521", nombre = "CEIP AMADEO TORTAJADA", localidad = "MISLATA",
            provincia = "València", latitud = 39.475, longitud = -0.417
        )

        fun plaza(
            id: Long,
            convId: Long,
            fecha: String,
            grupo: SpecialtyGroup,
            codigo: String,
            espNombre: String,
            centro: CentroEntity,
            lloc: String
        ) = PlazaConCentro(
            plaza = PlazaEntity(
                id = id,
                convocatoriaId = convId,
                dedupKey = "k$id",
                especialidadGrupo = grupo.name,
                especialidadCodigo = codigo,
                especialidadNombre = espNombre,
                cuerpo = "MAESTROS",
                provincia = centro.provincia,
                localidad = centro.localidad,
                centroCodigo = centro.codigo,
                centroNombre = centro.nombre,
                lloc = lloc,
                horasRaw = "",
                horas = 23.0,
                horasInferidaCompleta = true,
                reqLing = "",
                itinerante = false,
                tipoPlaza = "SUSTITUCIÓN INDETERMINADA",
                esSustitucionConfirmada = true,
                pdfPage = 1,
                pdfRowNumber = id.toInt(),
                fechaAdjudicacion = fecha
            ),
            centro = centro
        )

        val plazas = listOf(
            plaza(1, 1, recentDate, SpecialtyGroup.PRIMARIA, "128", "EDUCACIÓN PRIMARIA", cCiudadA, "100001"),
            plaza(2, 1, recentDate, SpecialtyGroup.PRIMARIA, "128", "EDUCACIÓN PRIMARIA", cCiudadA, "100002"),
            plaza(3, 1, recentDate, SpecialtyGroup.INFANTIL, "120", "EDUCACIÓN INFANTIL", cCiudadB, "100003"),
            plaza(4, 1, recentDate, SpecialtyGroup.PRIMARIA, "128", "EDUCACIÓN PRIMARIA", cPuebloTorrent, "100004"),
            plaza(5, 1, recentDate, SpecialtyGroup.PRIMARIA, "128", "EDUCACIÓN PRIMARIA", cPuebloMislata, "100005"),
            plaza(6, 2, oldDate, SpecialtyGroup.PRIMARIA, "128", "EDUCACIÓN PRIMARIA", cCiudadB, "100006")
        )

        val snapshot = PlazaDataContextBuilder.buildContextSnapshot(
            question = "colegios de valencia ciudad con mas plazas de primaria en los ultimos 3 meses",
            convocatorias = listOf(convRecent, convOld),
            allPlazas = plazas,
            colegios = emptyList(),
            centros = listOf(cCiudadA, cCiudadB, cPuebloTorrent, cPuebloMislata),
            forDocument = true
        )

        val marker = "TOP_COLEGIOS_VALENCIA_CIUDAD_PRIMARIA_ULTIMOS_3_MESES"
        val start = snapshot.indexOf(marker)
        assertTrue("Missing $marker section", start >= 0)
        val afterStart = snapshot.substring(start)
        val nextSectionIdx = afterStart.indexOf("\n\n")
        val primariaSection = if (nextSectionIdx > 0) afterStart.substring(0, nextSectionIdx) else afterStart

        assertTrue(primariaSection.contains("46017468"))
        assertTrue(primariaSection.contains("CEIP PABLO NERUDA"))
        assertFalse(primariaSection.contains("TORRENT"))
        assertFalse(primariaSection.contains("MISLATA"))
        assertFalse(primariaSection.contains("CEIP PADRE MANJÓN"))
    }
}
