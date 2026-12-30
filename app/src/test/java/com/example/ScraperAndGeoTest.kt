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
    fun findsResolucionMaestrosLinkAndRejectsSecundaria() {
        val resolucionHtml = """
            <html><body>
              <p>Resolución de adjudicación: 15/12/2026</p>
              <a href="/documents/162909733/418086107/261215_lis_mae_R6P00P0.pdf">
                Listado de adjudicación Maestros - Lista única
              </a>
              <a href="/documents/162909733/418086107/261215_lis_sec_especialitat.pdf">
                Listado de adjudicación Secundaria y otros cuerpos - Especialidad y número de orden
              </a>
            </body></html>
        """.trimIndent()

        val result = GvaScraper().parseResolucionPageHtml(resolucionHtml)
        assertTrue("Expected Found, got $result", result is ScrapeDiscoveryResult.Found)
        val found = (result as ScrapeDiscoveryResult.Found).link
        assertEquals(
            "https://ceice.gva.es/documents/162909733/418086107/261215_lis_mae_R6P00P0.pdf",
            found.url
        )
        assertEquals("2026-12-15", found.contextDateIso)

        val secundariaOnlyHtml = """
            <html><body>
              <a href="/documents/1/2/261215_lis_sec.pdf">Listado de adjudicación Secundaria y otros cuerpos</a>
            </body></html>
        """.trimIndent()
        assertTrue(GvaScraper().parseResolucionPageHtml(secundariaOnlyHtml) is ScrapeDiscoveryResult.NotFound)

        assertEquals(
            "https://ceice.gva.es/documents/162909733/169479639/200225_pue_prov.pdf/abc",
            GvaScraper.normalizeHttpsGvaUrl("http://www.ceice.gva.es/documents/162909733/169479639/200225_pue_prov.pdf/abc")
        )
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
        val streetUrl = com.example.ui.screens.ESRI_STREET_SOURCE.getTileURLString(idx)
        val topoUrl = com.example.ui.screens.ESRI_TOPO_SOURCE.getTileURLString(idx)
        val todoUrl = com.example.ui.screens.IGN_TODO_SOURCE.getTileURLString(idx)
        val pnoaUrl = com.example.ui.screens.IGN_PNOA_SOURCE.getTileURLString(idx)

        listOf(streetUrl, topoUrl).forEach { url ->
            assertTrue("Esri tile URL must be HTTPS: $url", url.startsWith("https://server.arcgisonline.com/"))
            assertTrue("Esri tile URL must be keyless: $url", !url.contains("key=", ignoreCase = true) && !url.contains("token=", ignoreCase = true))
            assertTrue("Esri tile URL must use z/y/x order: $url", url.endsWith("/tile/13/3117/4087"))
        }
        assertTrue(streetUrl.contains("/World_Street_Map/"))
        assertTrue(topoUrl.contains("/World_Topo_Map/"))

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

    @Test
    fun parsesArchiveDataPathIndexAndDocumentJsonWithoutPdfDownload() {
        val scraper = GvaScraper()
        val feedWithArchive = """
            {
              "status": "FOUND",
              "pdfUrl": "https://ceice.gva.es/documents/1/2/261229_pue_prov.pdf",
              "fileName": "261229_pue_prov.pdf",
              "archiveDataPath": "archive/2026-12-29_abc1234567.json"
            }
        """.trimIndent()
        val feedRes = scraper.parseRemoteFeedJson(feedWithArchive) as com.example.data.network.RemoteFeedResult.Found
        assertEquals("archive/2026-12-29_abc1234567.json", feedRes.archiveDataPath)

        val unsafeArchive = """
            {
              "status": "FOUND",
              "pdfUrl": "https://ceice.gva.es/documents/1/2/261229_pue_prov.pdf",
              "archiveDataPath": "../secrets.json"
            }
        """.trimIndent()
        val unsafeRes = scraper.parseRemoteFeedJson(unsafeArchive) as com.example.data.network.RemoteFeedResult.Found
        assertNull(unsafeRes.archiveDataPath)

        val indexJson = """
            {
              "schemaVersion": 1,
              "items": [
                {
                  "sha256": "abc1234567890",
                  "fechaAdjudicacion": "2026-12-29",
                  "fechaDocumento": "2026-12-28",
                  "titulo": "Adjudicación continua 29/12/2026",
                  "pdfUrl": "https://ceice.gva.es/documents/1/2/261229_pue_prov.pdf",
                  "fileName": "261229_pue_prov.pdf",
                  "pageCount": 10,
                  "usefulPageCount": 4,
                  "totalRowsInPdf": 200,
                  "matchingRowsExtracted": 1,
                  "dataPath": "archive/2026-12-29_abc1234567.json"
                }
              ]
            }
        """.trimIndent()
        val entries = scraper.parseArchiveIndexJson(indexJson)
        assertEquals(1, entries.size)
        assertEquals("abc1234567890", entries[0].sha256)
        assertEquals("archive/2026-12-29_abc1234567.json", entries[0].dataPath)

        val docJson = """
            {
              "schemaVersion": 1,
              "sha256": "abc1234567890",
              "fechaAdjudicacion": "2026-12-29",
              "fechaDocumento": "2026-12-28",
              "titulo": "Adjudicación continua 29/12/2026",
              "pdfUrl": "https://ceice.gva.es/documents/1/2/261229_pue_prov.pdf",
              "pageCount": 10,
              "usefulPageCount": 4,
              "totalRowsInPdf": 200,
              "plazas": [
                {
                  "g": "PRIMARIA",
                  "ec": "128",
                  "en": "EDUCACIÓN PRIMARIA",
                  "cu": "CUERPO DE MAESTROS",
                  "pr": "València",
                  "lo": "VALÈNCIA",
                  "pe": "",
                  "cc": "46023900",
                  "cn": "CEIP MARE NOSTRUM",
                  "ll": "123456",
                  "hr": "23,0",
                  "h": 23.0,
                  "hi": false,
                  "rl": "VAL",
                  "it": false,
                  "itd": "[]",
                  "ob": "",
                  "tp": "VACANTE",
                  "su": false,
                  "pg": 3,
                  "rn": 15,
                  "fa": "2026-12-29",
                  "dk": "2026-12-29|PRIMARIA|128|46023900|123456|23.00|VAL|VACANTE"
                }
              ]
            }
        """.trimIndent()
        val doc = scraper.parseArchiveDocumentJson(docJson)
        assertEquals(1, doc.plazas.size)
        assertEquals("PRIMARIA", doc.plazas[0].especialidadGrupo)
        assertEquals("46023900", doc.plazas[0].centroCodigo)
        assertEquals(23.0, doc.plazas[0].horas, 0.01)
    }
}
