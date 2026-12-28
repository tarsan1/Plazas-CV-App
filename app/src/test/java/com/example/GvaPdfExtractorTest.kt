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
}
