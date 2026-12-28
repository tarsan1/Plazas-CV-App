package com.example

import com.example.data.geo.CvCityFilter
import com.example.data.geo.ValenciaGeoCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ValenciaGeoCatalogTest {

    @Test
    fun officialBarriosHasAll87UniqueEntries() {
        assertEquals(87, ValenciaGeoCatalog.OFFICIAL_BARRIOS.size)
        val keys = ValenciaGeoCatalog.OFFICIAL_BARRIOS.map { ValenciaGeoCatalog.canonicalBarrioKey(it) }
        assertEquals(87, keys.toSet().size)
    }

    @Test
    fun barrioMatchesHandlesAccentsAndSpanishValencianAliases() {
        assertTrue(ValenciaGeoCatalog.barrioMatches("RUZAFA", setOf("Russafa")))
        assertTrue(ValenciaGeoCatalog.barrioMatches("El Carmen", setOf("El Carme")))
        assertTrue(ValenciaGeoCatalog.barrioMatches("MONTEOLIVETE", setOf("Montolivet")))
        assertTrue(ValenciaGeoCatalog.barrioMatches("Ayora", setOf("Aiora")))
        assertTrue(ValenciaGeoCatalog.barrioMatches("NAZARET", setOf("Natzaret")))
        assertTrue(ValenciaGeoCatalog.barrioMatches("Mahuella-Tauladella", setOf("Mauella")))
        assertFalse(ValenciaGeoCatalog.barrioMatches("Benimaclet", setOf("Russafa")))
        assertTrue(ValenciaGeoCatalog.barrioMatches(null, emptySet()))
        assertFalse(ValenciaGeoCatalog.barrioMatches(null, setOf("Russafa")))
    }

    @Test
    fun mergeAvailableBarriosKeepsAllOfficialAndAddsExtrasWithoutDuplicateAliases() {
        val merged = ValenciaGeoCatalog.mergeAvailableBarrios(
            fromCentros = listOf("RUZAFA", "Benimaclet"),
            fromPolygons = listOf("EL CARMEN", "Zona Extra Prueba")
        )
        assertEquals(88, merged.size)
        assertTrue(merged.contains("Zona Extra Prueba"))
        assertTrue(merged.contains("Russafa"))
        assertFalse(merged.contains("RUZAFA"))
    }

    @Test
    fun matchesCityRecognizesAllThreeProvincesAndCodePrefixes() {
        assertTrue(ValenciaGeoCatalog.matchesCity(null, "València", "46001234", CvCityFilter.VALENCIA))
        assertTrue(ValenciaGeoCatalog.matchesCity(null, "", "46001234", CvCityFilter.VALENCIA))
        assertTrue(ValenciaGeoCatalog.matchesCity(null, "Alacant", "03001234", CvCityFilter.ALICANTE))
        assertTrue(ValenciaGeoCatalog.matchesCity(null, "Alicante", "03001234", CvCityFilter.ALICANTE))
        assertTrue(ValenciaGeoCatalog.matchesCity(null, "Castelló", "12001234", CvCityFilter.CASTELLON))
        assertTrue(ValenciaGeoCatalog.matchesCity(null, "Castellón", "12001234", CvCityFilter.CASTELLON))
        assertFalse(ValenciaGeoCatalog.matchesCity(null, "Alacant", "03001234", CvCityFilter.VALENCIA))
        assertFalse(ValenciaGeoCatalog.matchesCity(null, "Castelló", "12001234", CvCityFilter.ALICANTE))
    }
}
