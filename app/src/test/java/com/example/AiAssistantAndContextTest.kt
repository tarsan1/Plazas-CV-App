package com.example

import com.example.ai.AssistantActionType
import com.example.ai.PlazaAiAssistant
import com.example.ai.PlazaDataContextBuilder
import com.example.data.db.CentroEntity
import com.example.data.db.ConvocatoriaEntity
import com.example.data.db.PlazaConCentro
import com.example.data.db.PlazaEntity
import com.example.data.model.ColegioSummary
import com.example.data.model.PlazaTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiAssistantAndContextTest {

    @Test
    fun contextBuilderIncludesBarriosAndMatchedSchoolHistory() {
        val conv = ConvocatoriaEntity(
            id = 1L,
            fechaAdjudicacion = "2026-12-15",
            fechaDocumento = "2026-12-14",
            titulo = "Adjudicación 15/12/2026",
            pdfUrl = "https://ceice.gva.es/documents/1/2/261215_pue_prov.pdf",
            pdfSha256 = "abc",
            pdfLocalPath = "/tmp/a.pdf",
            pdfFileSize = 100L,
            pdfPageCount = 10,
            source = "WEB_GVA",
            detectedAtMillis = 1L,
            processedAtMillis = 1L,
            estado = "PROCESADO",
            totalRowsInPdf = 10,
            matchingRowsExtracted = 2
        )
        val centro = CentroEntity(
            codigo = "46023900",
            nombre = "CEIP MARE NOSTRUM",
            localidad = "VALÈNCIA",
            provincia = "València",
            latitud = 39.4725,
            longitud = -0.3312,
            barrioValencia = "El Cabanyal"
        )
        val plaza1 = PlazaEntity(
            id = 1L, convocatoriaId = 1L, dedupKey = "k1",
            especialidadGrupo = "INFANTIL", especialidadCodigo = "120",
            especialidadNombre = "EDUCACIÓN INFANTIL", cuerpo = "MAESTROS",
            provincia = "València", localidad = "VALÈNCIA",
            centroCodigo = "46023900", centroNombre = "CEIP MARE NOSTRUM", lloc = "786437",
            horasRaw = "", horas = 23.0, horasInferidaCompleta = true,
            reqLing = "VAL", itinerante = false,
            tipoPlaza = PlazaTypes.SUSTITUCION_DETERMINADA, esSustitucionConfirmada = true,
            observaciones = "Sustitución baja médica hasta marzo",
            pdfPage = 2, pdfRowNumber = 1, fechaAdjudicacion = "2026-12-15"
        )
        val summary = ColegioSummary(
            codigo = "46023900", nombre = "CEIP MARE NOSTRUM", localidad = "VALÈNCIA",
            pedania = "", provincia = "València", barrioValencia = "El Cabanyal",
            distritoValencia = "Poblats Marítims", latitud = 39.4725, longitud = -0.3312,
            geoSource = "GVA_DADES_OBERTES", totalOfertadas = 1, vacantes = 0,
            sustitucionesDeterminadas = 1, sustitucionesIndeterminadas = 0,
            horasMin = 23.0, horasMax = 23.0, ultimaFecha = "2026-12-15", especialidades = setOf("120")
        )

        val snapshot = PlazaDataContextBuilder.buildContextSnapshot(
            question = "¿Cuántas plazas ha ofertado el Mare Nostrum en El Cabanyal?",
            convocatorias = listOf(conv),
            allPlazas = listOf(PlazaConCentro(plaza1, centro)),
            colegios = listOf(summary),
            centros = listOf(centro)
        )

        assertTrue(snapshot.contains("2026-12-15"))
        assertTrue(snapshot.contains("El Cabanyal"))
        assertTrue(snapshot.contains("CEIP MARE NOSTRUM"))
        assertTrue(snapshot.contains("sust_det=1"))
        assertTrue(snapshot.contains("baja médica"))
    }

    @Test
    fun parsesStructuredAssistantActionJson() {
        val raw = """
            {
              "answer": "Ruzafa (última conv.): 3 plazas (1 vac., 2 sust. det.).",
              "spokenAnswer": "Pues mira, en la última convocatoria han salido tres plazas en Ruzafa: una vacante y dos sustituciones con fecha de fin.",
              "actionType": "FILTER_PLAZAS",
              "actionLabel": "Ver Ruzafa",
              "barrio": "Ruzafa",
              "onlyLatest": true
            }
        """.trimIndent()
        val parsed = PlazaAiAssistant.parseReplyJson(raw)
        assertEquals("Ruzafa (última conv.): 3 plazas (1 vac., 2 sust. det.).", parsed.answer)
        assertTrue(parsed.spokenAnswer.startsWith("Pues mira"))
        assertTrue(parsed.spokenAnswer != parsed.answer)
        assertEquals(AssistantActionType.FILTER_PLAZAS, parsed.action.type)
        assertEquals("Ver Ruzafa", parsed.action.label)
        assertEquals("Ruzafa", parsed.action.barrio)
        assertTrue(parsed.action.onlyLatest)
    }
}
