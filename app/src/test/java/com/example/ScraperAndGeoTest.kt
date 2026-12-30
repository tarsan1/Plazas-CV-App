package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.geo.CentrosCatalogSync
import com.example.data.network.GvaScraper
import com.example.data.network.ScrapeDiscoveryResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScraperAndGeoTest {

    private lateinit var db: AppDatabase
    private lateinit var geoSync: CentrosCatalogSync

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        geoSync = CentrosCatalogSync(context, db.centroDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun findsOfficialProvisionalPdfAndExtractsNearbyDate() {
        val html = """
            <html><body>
              <h2>Próxima Adjudicación Continua: 15/12/2026</h2>
              <div>
                <a href="/documents/162909733/418086107/261215_pue_prov.pdf">
                  Listado provisional de puestos ofertados para Maestros, Secundaria y otros Cuerpos
                </a>
              </div>
              <div>
                <a href="/documents/162909733/418086107/261215_adj_def.pdf">
                  Listado definitivo de adjudicaciones
                </a>
              </div>
            </body></html>
        """.trimIndent()

        val result = GvaScraper().parseOfficialPageHtml(html)
        assertTrue("Expected Found, got $result", result is ScrapeDiscoveryResult.Found)
        val found = (result as ScrapeDiscoveryResult.Found).link
        assertEquals(
            "https://ceice.gva.es/documents/162909733/418086107/261215_pue_prov.pdf",
            found.url
        )
        assertEquals("261215_pue_prov.pdf", found.fileName)
        assertEquals("2026-12-15", found.contextDateIso)
    }

    @Test
    fun rejectsDefinitivosParticipantesAndNonHttps() {
        val forbiddenHtml = """
            <html><body>
              <a href="/documents/1/2/261215_adj_def.pdf">Listado definitivo de puestos ofertados para Maestros</a>
              <a href="/documents/1/2/261215_result.pdf">Resultados provisionales de adjudicación</a>
              <a href="/documents/1/2/261215_participantes.pdf">Listado de participantes admitidos y excluidos</a>
              <a href="http://ceice.gva.es/documents/1/2/261215_pue_prov.pdf">Listado provisional de puestos ofertados para Maestros, Secundaria y otros Cuerpos</a>
            </body></html>
        """.trimIndent()

        val result = GvaScraper().parseOfficialPageHtml(forbiddenHtml)
        assertTrue(result is ScrapeDiscoveryResult.NotFound)
    }

    @Test
    fun parsesGvaCentrosCsvCorrectly() {
        val csv = """
            codigo;nombre;localidad;provincia;direccion;cp;latitud;longitud
            46023900;CEIP MARE NOSTRUM;VALÈNCIA;València;C/ Ejemplo 1;46011;39,4725;-0,3312
            03012025;CEIP VIRGEN DE LAS VIRTUDES;COX;Alacant;Av. Principal 5;03350;38.1389;-0.8851
        """.trimIndent()

        val rows = geoSync.parseGvaCsv(csv)
        assertEquals(2, rows.size)
        assertEquals("46023900", rows[0].codigo)
        assertEquals(39.4725, rows[0].lat!!, 0.0001)
        assertEquals(-0.3312, rows[0].lon!!, 0.0001)
        assertEquals("03012025", rows[1].codigo)
        assertEquals(38.1389, rows[1].lat!!, 0.0001)
    }

    @Test
    fun parsesBarriosGeoJsonWithNomdistritAndPointInPolygon() {
        val geoJson = """
            {
              "type": "FeatureCollection",
              "features": [
                {
                  "type": "Feature",
                  "properties": { "nombre": "El Cabanyal", "nomdistrit": "Poblats Marítims" },
                  "geometry": {
                    "type": "Polygon",
                    "coordinates": [[
                      [-0.3400, 39.4600],
                      [-0.3200, 39.4600],
                      [-0.3200, 39.4800],
                      [-0.3400, 39.4800],
                      [-0.3400, 39.4600]
                    ]]
                  }
                }
              ]
            }
        """.trimIndent()

        val polygons = geoSync.parseBarriosGeoJson(geoJson)
        assertEquals(1, polygons.size)

        val inside = geoSync.findBarrioForPoint(lon = -0.3312, lat = 39.4725, polygons = polygons)
        assertNotNull(inside)
        assertEquals("El Cabanyal", inside!!.first)
        assertEquals("Poblats Marítims", inside.second)

        val outside = geoSync.findBarrioForPoint(lon = -0.5000, lat = 39.1000, polygons = polygons)
        assertNull(outside)
    }

    @Test
    fun parsesSwappedLatLonCsvAutomatically() {
        val csv = """
            codigo;nombre;localidad;provincia;latitud;longitud
            46011111;CEIP TEST;-;València;-0.3763;39.4699
        """.trimIndent()
        val rows = geoSync.parseGvaCsv(csv)
        assertEquals(1, rows.size)
        assertEquals(39.4699, rows[0].lat!!, 0.0001)
        assertEquals(-0.3763, rows[0].lon!!, 0.0001)
    }

    @Test
    fun parsesValenciaOpenDataSchoolsGeoJson() {
        val json = """
            {
              "type": "FeatureCollection",
              "features": [
                {
                  "type": "Feature",
                  "properties": {
                    "codigo": "46023900",
                    "dlibre": "CEIP MARE NOSTRUM",
                    "municipio": "VALÈNCIA"
                  },
                  "geometry": {
                    "type": "Point",
                    "coordinates": [-0.3312, 39.4725]
                  }
                }
              ]
            }
        """.trimIndent()
        val rows = geoSync.parseValenciaOpenDataSchoolsGeoJson(json)
        assertEquals(1, rows.size)
        assertEquals("46023900", rows[0].codigo)
        assertEquals(39.4725, rows[0].lat!!, 0.0001)
        assertEquals(-0.3312, rows[0].lon!!, 0.0001)
    }

    @Test
    fun buildsKeylessFreeMapTileUrlsWithoutApiKey() {
        val idx = org.osmdroid.util.MapTileIndex.getTileIndex(13, 4087, 3117)
        val voyagerUrl = com.example.ui.screens.CARTO_VOYAGER_SOURCE.getTileURLString(idx)
        val positronUrl = com.example.ui.screens.CARTO_POSITRON_SOURCE.getTileURLString(idx)
        val todoUrl = com.example.ui.screens.IGN_TODO_SOURCE.getTileURLString(idx)
        val pnoaUrl = com.example.ui.screens.IGN_PNOA_SOURCE.getTileURLString(idx)

        listOf(voyagerUrl, positronUrl).forEach { url ->
            assertTrue("CARTO tile URL must be HTTPS: $url", url.startsWith("https://"))
            assertTrue("CARTO tile URL must be keyless: $url", !url.contains("key=", ignoreCase = true))
            assertTrue("CARTO tile URL must contain z/x/y: $url", url.contains("/13/4087/3117.png"))
        }
        assertTrue(voyagerUrl.contains("/rastertiles/voyager/"))
        assertTrue(positronUrl.contains("/rastertiles/light_all/"))

        listOf(todoUrl, pnoaUrl).forEach { url ->
            assertTrue("Must be HTTPS: $url", url.startsWith("https://www.ign.es/wmts/"))
            assertTrue("Must use standard XYZ matrix: $url", url.contains("TILEMATRIXSET=GoogleMapsCompatible"))
            assertTrue("Must have z/x/y: $url", url.contains("TILEMATRIX=13&TILEROW=3117&TILECOL=4087"))
            assertTrue("Must not require API key: $url", !url.contains("key=", ignoreCase = true))
        }
        assertTrue(todoUrl.contains("LAYER=IGNBaseTodo"))
        assertTrue(pnoaUrl.contains("LAYER=OI.OrthoimageCoverage"))
    }

    @Test
    fun parsesOpenDataSoftV21RecordsJsonWithGeoShapeAndCoddistrit() {
        val recordsJson = "\uFEFF" + """
            {
              "total_count": 2,
              "results": [
                {
                  "coddistrit": "02",
                  "nombre": "RUZAFA",
                  "geo_shape": {
                    "type": "Feature",
                    "geometry": {
                      "type": "Polygon",
                      "coordinates": [[
                        [-0.3800, 39.4580],
                        [-0.3650, 39.4580],
                        [-0.3650, 39.4680],
                        [-0.3800, 39.4680],
                        [-0.3800, 39.4580]
                      ]]
                    }
                  }
                },
                {
                  "coddistrit": "19",
                  "nombre": "LA TORRE",
                  "geo_shape": {
                    "type": "Feature",
                    "geometry": {
                      "type": "Polygon",
                      "coordinates": [[
                        [-0.4000, 39.4200],
                        [-0.3850, 39.4200],
                        [-0.3850, 39.4350],
                        [-0.4000, 39.4350],
                        [-0.4000, 39.4200]
                      ]]
                    }
                  }
                }
              ]
            }
        """.trimIndent()

        val polygons = geoSync.parseBarriosGeoJson(recordsJson)
        assertEquals(2, polygons.size)
        assertEquals("RUZAFA", polygons[0].nombre)
        assertEquals("L'Eixample", polygons[0].distrito)
        assertEquals("Pobles del Sud", polygons[1].distrito)

        val urban = polygons.filter {
            com.example.data.geo.ValenciaGeoCatalog.isUrbanBarrio(it.nombre, it.distrito)
        }
        assertEquals(1, urban.size)
        assertEquals("RUZAFA", urban[0].nombre)
    }

    @Test
    fun parsesRemoteFeedJsonAndRejectsUnsafeUrls() {
        val scraper = GvaScraper()
        val foundJson = """
            {
              "status": "FOUND",
              "pdfUrl": "https://ceice.gva.es/documents/1/2/261229_pue_prov.pdf",
              "fileName": "261229_pue_prov.pdf",
              "anchorText": "Listado provisional de puestos ofertados",
              "contextDateIso": "2026-12-29",
              "etag": "\"abc123\"",
              "contentLength": 45678
            }
        """.trimIndent()
        val foundRes = scraper.parseRemoteFeedJson(foundJson, feedEtag = "\"feed1\"")
        assertTrue(foundRes is com.example.data.network.RemoteFeedResult.Found)
        val found = foundRes as com.example.data.network.RemoteFeedResult.Found
        assertEquals("261229_pue_prov.pdf", found.link.fileName)
        assertEquals("\"abc123\"", found.etag)
        assertEquals("\"feed1\"", found.feedEtag)
        assertEquals(45678L, found.contentLength)

        val notFoundJson = """{ "status": "NOT_FOUND", "reason": "Sin novedades" }"""
        assertTrue(scraper.parseRemoteFeedJson(notFoundJson) is com.example.data.network.RemoteFeedResult.NotFound)

        val insecureJson = """{ "status": "FOUND", "pdfUrl": "http://ceice.gva.es/261229_pue_prov.pdf" }"""
        assertTrue(scraper.parseRemoteFeedJson(insecureJson) is com.example.data.network.RemoteFeedResult.Unavailable)

        val forbiddenJson = """{ "status": "FOUND", "pdfUrl": "https://ceice.gva.es/261229_adj_def.pdf" }"""
        assertTrue(scraper.parseRemoteFeedJson(forbiddenJson) is com.example.data.network.RemoteFeedResult.Unavailable)
    }
}
