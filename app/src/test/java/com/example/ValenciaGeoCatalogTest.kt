package com.example

import com.example.data.geo.CvCityFilter
import com.example.data.geo.ValenciaGeoCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ValenciaGeoCatalogTest {

    @Test
    fun urbanBarriosHasAll70UniqueEntriesWithoutPedanias() {
        assertEquals(70, ValenciaGeoCatalog.URBAN_BARRIOS.size)
        assertEquals(70, ValenciaGeoCatalog.OFFICIAL_BARRIOS.size)
        val keys = ValenciaGeoCatalog.URBAN_BARRIOS.map { ValenciaGeoCatalog.canonicalBarrioKey(it) }
        assertEquals(70, keys.toSet().size)

        val excludedPedanias = listOf(
            "Benimàmet", "La Torre", "Pinedo", "El Saler", "Benifaraig", "Borbotó", "Forn d'Alcedo"
        )
        excludedPedanias.forEach { pedania ->
            assertFalse("Pedanía must be excluded: $pedania", ValenciaGeoCatalog.isUrbanBarrio(pedania))
        }
        assertFalse(ValenciaGeoCatalog.isUrbanBarrio("Russafa", "19"))
        assertFalse(ValenciaGeoCatalog.isUrbanBarrio("Benimaclet", "Pobles del Nord"))
        assertTrue(ValenciaGeoCatalog.isUrbanBarrio("Russafa", "L'Eixample"))
        assertTrue(ValenciaGeoCatalog.isUrbanBarrio("El Carmen", "Ciutat Vella"))
    }

    @Test
    fun isValenciaCapitalRejectsNearbyTowns() {
        assertTrue(ValenciaGeoCatalog.isValenciaCapital("VALÈNCIA"))
        assertTrue(ValenciaGeoCatalog.isValenciaCapital("Valencia"))
        assertFalse(ValenciaGeoCatalog.isValenciaCapital("Mislata"))
        assertFalse(ValenciaGeoCatalog.isValenciaCapital("Xirivella"))
        assertFalse(ValenciaGeoCatalog.isValenciaCapital("Burjassot"))
        assertFalse(ValenciaGeoCatalog.isValenciaCapital("Torrent"))
        assertFalse(ValenciaGeoCatalog.isValenciaCapital("Paterna"))
    }

    @Test
    fun barrioMatchesHandlesAccentsAndSpanishValencianAliases() {
        assertTrue(ValenciaGeoCatalog.barrioMatches("RUZAFA", setOf("Russafa")))
        assertTrue(ValenciaGeoCatalog.barrioMatches("El Carmen", setOf("El Carme")))
        assertTrue(ValenciaGeoCatalog.barrioMatches("MONTEOLIVETE", setOf("Montolivet")))
        assertTrue(ValenciaGeoCatalog.barrioMatches("Ayora", setOf("Aiora")))
        assertTrue(ValenciaGeoCatalog.barrioMatches("NAZARET", setOf("Natzaret")))
        assertTrue(ValenciaGeoCatalog.barrioMatches("Malvarrosa", setOf("La Malva-rosa")))
        assertFalse(ValenciaGeoCatalog.barrioMatches("Benimaclet", setOf("Russafa")))
        assertTrue(ValenciaGeoCatalog.barrioMatches(null, emptySet()))
        assertFalse(ValenciaGeoCatalog.barrioMatches(null, setOf("Russafa")))

        // Explicit UI selection must be false when no barrio is checked, avoiding all 70 chips stuck selected
        assertFalse(ValenciaGeoCatalog.isBarrioSelected("Russafa", emptySet()))
        assertFalse(ValenciaGeoCatalog.isBarrioSelected(null, emptySet()))
        assertTrue(ValenciaGeoCatalog.isBarrioSelected("RUZAFA", setOf("Russafa")))
        assertFalse(ValenciaGeoCatalog.isBarrioSelected("Benimaclet", setOf("Russafa")))
    }

    @Test
    fun mergeAvailableBarriosStrictlyKeeps70UrbanBarriosAndExcludesPedaniasAndTowns() {
        val merged = ValenciaGeoCatalog.mergeAvailableBarrios(
            fromCentros = listOf("RUZAFA", "Benimaclet", "Benimàmet", "Mislata"),
            fromPolygons = listOf("EL CARMEN", "La Torre", "Pinedo", "Zona Extra Prueba")
        )
        assertEquals(70, merged.size)
        assertTrue(merged.contains("Russafa"))
        assertTrue(merged.contains("El Carme"))
        assertFalse(merged.contains("RUZAFA"))
        assertFalse(merged.contains("Benimàmet"))
        assertFalse(merged.contains("La Torre"))
        assertFalse(merged.contains("Pinedo"))
        assertFalse(merged.contains("Mislata"))
        assertFalse(merged.contains("Zona Extra Prueba"))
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

    @Test
    fun buildsSchoolSearchUrlsByNameInsteadOfCoordinates() {
        val q1 = ValenciaGeoCatalog.buildSchoolSearchQuery(
            nombre = "CEIP MARE NOSTRUM",
            localidad = "VALÈNCIA",
            provincia = "València",
            codigo = "46023900"
        )
        assertEquals("CEIP MARE NOSTRUM, VALÈNCIA", q1)

        val q2 = ValenciaGeoCatalog.buildSchoolSearchQuery(
            nombre = "CEIP VIRGEN DE LAS VIRTUDES",
            localidad = "COX",
            provincia = "Alacant",
            codigo = "03012025"
        )
        assertEquals("CEIP VIRGEN DE LAS VIRTUDES, COX, Alacant", q2)

        val mapsUrl = ValenciaGeoCatalog.buildGoogleMapsSearchUrl(q1)
        assertTrue(mapsUrl.startsWith("https://www.google.com/maps/search/?api=1&query="))
        assertTrue(mapsUrl.contains("CEIP%20MARE%20NOSTRUM"))
        assertFalse(mapsUrl.contains("maps/dir"))

        val webUrl = ValenciaGeoCatalog.buildGoogleWebSearchUrl(q2)
        assertTrue(webUrl.startsWith("https://www.google.com/search?q="))
        assertTrue(webUrl.contains("COX"))
    }

    @Test
    fun valenciaCiudadExcludesProvinceTownsAndPedanias() {
        assertTrue(ValenciaGeoCatalog.isValenciaCiudadCenter("VALÈNCIA", "", "Russafa"))
        assertFalse(ValenciaGeoCatalog.isValenciaCiudadCenter("VALÈNCIA", "BENIMÀMET", null))
        assertFalse(ValenciaGeoCatalog.isValenciaCiudadCenter("VALÈNCIA", "", "La Torre"))
        assertFalse(ValenciaGeoCatalog.isValenciaCiudadCenter("MISLATA", "", null))
        assertFalse(ValenciaGeoCatalog.isValenciaCiudadCenter("TORRENT", "", null))

        // Filter comparison: VALENCIA_CIUDAD vs VALENCIA (prov.)
        assertTrue(ValenciaGeoCatalog.matchesCity(null, "València", "46001234", CvCityFilter.VALENCIA_CIUDAD, localidad = "VALÈNCIA"))
        assertFalse(ValenciaGeoCatalog.matchesCity(null, "València", "46001234", CvCityFilter.VALENCIA_CIUDAD, localidad = "MISLATA"))
        assertFalse(ValenciaGeoCatalog.matchesCity(null, "València", "46001234", CvCityFilter.VALENCIA_CIUDAD, localidad = "VALÈNCIA", pedania = "PINEDO"))
        assertTrue(ValenciaGeoCatalog.matchesCity(null, "València", "46001234", CvCityFilter.VALENCIA, localidad = "MISLATA"))
    }
}
