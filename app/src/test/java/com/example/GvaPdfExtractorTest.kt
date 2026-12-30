package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.data.db.SpecialtyDefaults
import com.example.data.pdf.GvaPdfExtractor
import com.example.data.pdf.PdfExtractionResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GvaPdfExtractorTest {

    @Test
    fun recoversGluedClippedCenterNamesAndLlocCodes() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val extractor = GvaPdfExtractor(context)

        // Exact clipped row patterns observed in real official GVA PDFs 261215 & 260903
        val (centro1, lloc1) = extractor.extractCentroAndLloc(
            "BURJASSOT - 46014844 - CEIP EL POUET-NUESTRA SEÑORA DE LOS DE",
            "S909951"
        )
        assertEquals("909951", lloc1)
        assertTrue(centro1.endsWith("DES"))

        val (centro2, lloc2) = extractor.extractCentroAndLloc(
            "CASTELLÓ DE LA PLANA - 12004451 - CENTRE PÚBLIC FPA GERMÀ",
            "COLO769258"
        )
        assertEquals("769258", lloc2)
        assertTrue(centro2.contains("COLO"))

        val (centro3, lloc3) = extractor.extractCentroAndLloc(
            "SAGUNT - EL PUERTO - 46019374 - CENTRE PÚBLIC FPA MIGUEL HERNÁN889449",
            ""
        )
        assertEquals("889449", lloc3)
        assertTrue(centro3.endsWith("HERNÁN"))

        val (centro4, lloc4) = extractor.extractCentroAndLloc(
            "ALACANT - 03002007 - CIPFP POLITÈCNIC MARÍTIM PESQUER DEL MEDIT",
            "918372"
        )
        assertEquals("918372", lloc4)
        assertEquals("ALACANT - 03002007 - CIPFP POLITÈCNIC MARÍTIM PESQUER DEL MEDIT", centro4)
    }

    @Test
    fun corruptAndEmptyBytesReturnFailure() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val extractor = GvaPdfExtractor(context)
        val eq = SpecialtyDefaults.initialEquivalences()

        assertTrue(extractor.extractFromBytes(ByteArray(0), eq) is PdfExtractionResult.Failure)
        assertTrue(extractor.extractFromBytes("not a valid pdf".toByteArray(), eq) is PdfExtractionResult.Failure)
    }

    @Test
    fun parsesItineranteSubtableJsonRoundTrip() {
        val json = """[{"codigo":"46003081","nombre":"CEIP TEST","localidad":"CORBERA","horas":"11,50 hores","especialidad":"INFANTIL"}]"""
        val parsed = GvaPdfExtractor.parseItineranteJson(json)
        assertEquals(1, parsed.size)
        assertEquals("46003081", parsed[0].codigo)
        assertEquals("11,50 hores", parsed[0].horas)
    }

    @Test
    fun normalizesVacanteAndSustitucionTypesInSpanishAndValencian() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val extractor = GvaPdfExtractor(context)

        assertEquals(com.example.data.model.PlazaTypes.VACANTE, extractor.normalizeTipo("VACANTE"))
        assertEquals(com.example.data.model.PlazaTypes.VACANTE, extractor.normalizeTipo("Vacant"))
        assertEquals(
            com.example.data.model.PlazaTypes.SUSTITUCION_DETERMINADA,
            extractor.normalizeTipo("Sustitución determinada")
        )
        assertEquals(
            com.example.data.model.PlazaTypes.SUSTITUCION_DETERMINADA,
            extractor.normalizeTipo("SUBSTITUCIÓ DETERMINADA")
        )
        assertEquals(
            com.example.data.model.PlazaTypes.SUSTITUCION_INDETERMINADA,
            extractor.normalizeTipo("Sustitución indeterminada")
        )
        assertEquals(
            com.example.data.model.PlazaTypes.SUSTITUCION_INDETERMINADA,
            extractor.normalizeTipo("SUBSTITUCIÓ INDETERMINADA")
        )
    }

    @Test
    fun parsesHistoricalPdf250306Accurately() {
        val candidates = listOf(
            java.io.File("public/assets/aistudio/250306_pue_def_02a17540.pdf"),
            java.io.File("../public/assets/aistudio/250306_pue_def_02a17540.pdf")
        )
        val pdfFile = candidates.firstOrNull { it.exists() }
        if (pdfFile == null) {
            println("SKIP: PDF file not found in workspace")
            return
        }
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val extractor = GvaPdfExtractor(context)
        val result = extractor.extractFromFile(pdfFile, SpecialtyDefaults.initialEquivalences())
        assertTrue("Expected Success, got $result", result is PdfExtractionResult.Success)
        val ok = result as PdfExtractionResult.Success
        val bySpec = ok.targetPlazas.groupingBy { "${it.especialidadCodigo}/${it.especialidadGrupo}" }.eachCount()
        val row71 = ok.targetPlazas.firstOrNull { it.pdfRowNumber == 71 }
        val row72 = ok.targetPlazas.firstOrNull { it.pdfRowNumber == 72 }
        val row81 = ok.targetPlazas.firstOrNull { it.pdfRowNumber == 81 }
        val row68 = ok.targetPlazas.firstOrNull { it.pdfRowNumber == 68 }
        val row98 = ok.targetPlazas.firstOrNull { it.pdfRowNumber == 98 }
        assertTrue("Expected at least 228 rows (ideal 234), got ${ok.totalRowsDetected}", ok.totalRowsDetected >= 228)
        assertEquals(234, ok.totalRowsDetected)
        assertEquals("2025-03-06", ok.fechaAdjudicacion)
        assertEquals(22, bySpec["120/INFANTIL"])
        assertEquals(6, bySpec["121/INGLES"])
        assertEquals(36, bySpec["128/PRIMARIA"])
        assertEquals(64, ok.targetPlazas.size)
        assertEquals(7.5, row71!!.horas, 0.01)
        assertEquals("AT. DOMICILIARIA", row71.observaciones)
        assertEquals("902990", row72!!.lloc)
        assertTrue("Expected PLAYAS DE ORIHUELA, got '${row72.centroNombre}'", row72.centroNombre.contains("ORIHUELA"))
        assertEquals(7.5, row81!!.horas, 0.01)
        assertEquals(com.example.data.model.PlazaTypes.VACANTE, row68!!.tipoPlaza)
    }

    @Test
    fun trimsHistoricalPdf250306ToMatchingPagesOnly() {
        val candidates = listOf(
            java.io.File("public/assets/aistudio/250306_pue_def_02a17540.pdf"),
            java.io.File("../public/assets/aistudio/250306_pue_def_02a17540.pdf")
        )
        val pdfFile = candidates.firstOrNull { it.exists() }
        if (pdfFile == null) {
            println("SKIP: PDF file not found in workspace")
            return
        }
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val extractor = GvaPdfExtractor(context)
        val eq = SpecialtyDefaults.initialEquivalences()
        val parsed = extractor.extractFromFile(pdfFile, eq) as PdfExtractionResult.Success
        val keepPages = parsed.targetPlazas.map { it.pdfPage }.distinct().sorted()
        assertEquals(listOf(6, 7, 8, 13, 14), keepPages)

        val trimmedFile = java.io.File.createTempFile("trimmed_250306_", ".pdf", context.cacheDir)
        try {
            val savedPages = GvaPdfExtractor.saveTrimmedPdf(pdfFile, trimmedFile, keepPages)
            assertEquals(5, savedPages)
            assertTrue("Trimmed PDF should exist and be non-empty", trimmedFile.exists() && trimmedFile.length() > 0L)
            assertTrue(
                "Expected trimmed PDF (${trimmedFile.length()}) < original (${pdfFile.length()})",
                trimmedFile.length() < pdfFile.length()
            )
            val reparsed = extractor.extractFromFile(trimmedFile, eq)
            assertTrue("Expected trimmed PDF to reparse cleanly, got $reparsed", reparsed is PdfExtractionResult.Success)
            val reparsedOk = reparsed as PdfExtractionResult.Success
            assertEquals(5, reparsedOk.pageCount)
            assertEquals(64, reparsedOk.targetPlazas.size)
        } finally {
            trimmedFile.delete()
        }
    }

    @Test
    fun extractTargetSpecialtyPagesReturnsNoMatchingPagesWithoutWritingFullPdf() {
        val candidates = listOf(
            java.io.File("public/assets/aistudio/250306_pue_def_02a17540.pdf"),
            java.io.File("../public/assets/aistudio/250306_pue_def_02a17540.pdf")
        )
        val pdfFile = candidates.firstOrNull { it.exists() }
        if (pdfFile == null) {
            println("SKIP: PDF file not found in workspace")
            return
        }
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val extractor = GvaPdfExtractor(context)
        val eq = SpecialtyDefaults.initialEquivalences()

        // 1. Real file trims strictly to the 5 target specialty pages
        val outTrimmed = java.io.File.createTempFile("auto_trim_250306_", ".pdf", context.cacheDir)
        try {
            val res = extractor.extractTargetSpecialtyPages(pdfFile, outTrimmed, emptySet(), eq)
            assertTrue("Expected Success, got $res", res is com.example.data.pdf.PdfTrimResult.Success)
            val ok = res as com.example.data.pdf.PdfTrimResult.Success
            assertEquals(5, ok.savedPageCount)
            assertEquals(listOf(6, 7, 8, 13, 14), ok.matchedPages)
        } finally {
            outTrimmed.delete()
        }

        // 2. A PDF with only page 1 (no 120/121/128/153 content) yields NoMatchingPages and no output file
        val singleNonMatchPage = java.io.File.createTempFile("nonmatch_page_", ".pdf", context.cacheDir)
        val nonMatchOut = java.io.File(context.cacheDir, "should_not_exist_${System.nanoTime()}.pdf")
        try {
            assertEquals(1, GvaPdfExtractor.saveTrimmedPdf(pdfFile, singleNonMatchPage, listOf(1)))
            val res = extractor.extractTargetSpecialtyPages(singleNonMatchPage, nonMatchOut, emptySet(), eq)
            assertTrue("Expected NoMatchingPages, got $res", res is com.example.data.pdf.PdfTrimResult.NoMatchingPages)
            assertTrue("Non-matching PDF must NOT be saved", !nonMatchOut.exists())
        } finally {
            singleNonMatchPage.delete()
            nonMatchOut.delete()
        }
    }
}

