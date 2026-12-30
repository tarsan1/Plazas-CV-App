package com.example.data.geo

import android.content.Context
import com.example.data.db.CentroDao
import com.example.data.db.CentroEntity
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.nio.charset.Charset
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class GeoSyncResult(
    val success: Boolean,
    val updatedCount: Int,
    val skippedManualCount: Int,
    val totalProcessed: Int,
    val message: String
)

data class BarrioPolygon(
    val nombre: String,
    val distrito: String,
    val rings: List<List<Pair<Double, Double>>>
)

class CentrosCatalogSync(
    private val context: Context,
    private val centroDao: CentroDao,
    private val client: OkHttpClient = defaultClient()
) {

    private val barriosCacheFile: File
        get() = File(context.filesDir, "valencia_barrios_cache.geojson")

    /**
     * Descarga y cruza coordenadas reales de centros docentes desde fuentes públicas gratuitas (sin API key):
     * 1) Dades Obertes GVA (CKAN API -> descubre el CSV vigente "Centros docentes de la Comunitat Valenciana")
     * 2) Open Data València (GeoJSON oficial de centros educativos en la ciudad de València)
     * 3) WFS oficial del Institut Cartogràfic Valencià (CSV)
     * 4) Fallback Nominatim (OpenStreetMap) para centros que sigan sin coordenadas (respetando 1 req/s).
     */
    suspend fun syncGvaCentrosCatalog(
        onProgress: ((String) -> Unit)? = null
    ): GeoSyncResult {
        val existingMap = centroDao.getAll().associateBy { it.codigo }.toMutableMap()
        val barrios = loadCachedBarrios()
        var totalParsed = 0
        var updatedTotal = 0
        var skippedManual = 0
        val notes = mutableListOf<String>()

        // --- Fuente 1: Dades Obertes GVA (CKAN API -> CSV oficial actualizado semanalmente) ---
        onProgress?.invoke("Consultando Dades Obertes GVA…")
        val gvaCsvUrl = discoverGvaCentrosCsvUrl()
        val csvCandidates = buildList {
            if (!gvaCsvUrl.isNullOrBlank()) add(gvaCsvUrl to "GVA_DADES_OBERTES")
            add(GVA_ICV_CENTROS_CSV_URL to "GVA_ICV")
        }

        for ((url, sourceTag) in csvCandidates) {
            onProgress?.invoke("Descargando catálogo de centros ($sourceTag)…")
            val csvText = fetchText(url)
            if (csvText.isNullOrBlank()) continue
            val parsed = parseGvaCsv(csvText)
            if (parsed.isEmpty()) continue

            totalParsed += parsed.size
            val res = applyParsedRows(parsed, sourceTag, existingMap, barrios)
            updatedTotal += res.first
            skippedManual = maxOf(skippedManual, res.second)
            // When we have the complete official GVA public catalog, purge stale non-public catalog rows
            if (parsed.size >= 500) {
                val publicCodes = parsed.mapTo(HashSet(parsed.size)) { it.codigo }
                val catalogSources = setOf("GVA_DADES_OBERTES", "GVA_ICV", "VALENCIA_OPENDATA", "OSM_NOMINATIM")
                val staleCodes = existingMap.values
                    .filter { !it.geoLockedByUser && it.geoSource in catalogSources && it.codigo !in publicCodes }
                    .map { it.codigo }
                if (staleCodes.isNotEmpty()) {
                    staleCodes.chunked(500).forEach { chunk ->
                        centroDao.deleteByCodigos(chunk)
                        chunk.forEach { existingMap.remove(it) }
                    }
                }
            }
            notes.add("$sourceTag: ${res.first} centros públicos")
            if (res.first > 0) break // ya obtuvimos el catálogo principal completo
        }

        // --- Fuente 2: Open Data València (Centros Educativos en València city) ---
        onProgress?.invoke("Consultando Open Data València (colegios)…")
        val vlcGeoResult = syncValenciaCitySchools(existingMap, barrios)
        if (vlcGeoResult.first > 0) {
            updatedTotal += vlcGeoResult.first
            totalParsed += vlcGeoResult.second
            notes.add("València Open Data: ${vlcGeoResult.first}")
        }

        // --- Fuente 3: Geocodificación gratuita Nominatim (OSM) para colegios pendientes ---
        val stillMissing = centroDao.getAll().filter {
            (it.latitud == null || it.longitud == null) && !it.geoLockedByUser
        }
        if (stillMissing.isNotEmpty()) {
            // Limit automatic Nominatim batch to avoid long blocking on first run
            val batch = stillMissing.take(40)
            var nomUpdated = 0
            val nomModified = mutableListOf<CentroEntity>()
            batch.forEachIndexed { idx, centro ->
                onProgress?.invoke("Localizando colegios (${idx + 1}/${batch.size})…")
                val coords = geocodeViaNominatim(centro)
                if (coords != null) {
                    val isVal = isValenciaCapital(centro.localidad)
                    val rawMatch = if (isVal && barrios.isNotEmpty()) {
                        findBarrioForPoint(coords.second, coords.first, barrios)
                    } else null
                    val barrioMatch = rawMatch?.takeIf { ValenciaGeoCatalog.isUrbanBarrio(it.first, it.second) }
                    val barrioLabel = barrioMatch?.let { ValenciaGeoCatalog.canonicalUrbanBarrioLabel(it.first) ?: it.first }
                    nomModified.add(
                        centro.copy(
                            latitud = coords.first,
                            longitud = coords.second,
                            geoSource = "OSM_NOMINATIM",
                            barrioValencia = if (centro.barrioSource == "MANUAL") centro.barrioValencia else (barrioLabel ?: centro.barrioValencia),
                            distritoValencia = if (centro.barrioSource == "MANUAL") centro.distritoValencia else (barrioMatch?.second ?: centro.distritoValencia),
                            barrioSource = if (centro.barrioSource == "MANUAL") "MANUAL" else if (barrioMatch != null) "AJUNTAMENT_GEOJSON" else centro.barrioSource,
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                    nomUpdated++
                }
                if (idx < batch.lastIndex) delay(1050L) // respetar política de uso de Nominatim (max 1 req/s)
            }
            if (nomModified.isNotEmpty()) {
                centroDao.upsertAll(nomModified)
                updatedTotal += nomUpdated
                notes.add("OSM Nominatim: $nomUpdated")
            }
        }

        val summaryText = if (updatedTotal > 0) {
            "Centros públicos actualizados: $updatedTotal (${notes.joinToString(" · ")})" +
                if (skippedManual > 0) " · $skippedManual manuales respetados." else "."
        } else {
            "No se pudieron obtener nuevos centros públicos desde Internet. Revisa tu conexión o vuelve a intentarlo."
        }

        return GeoSyncResult(
            success = updatedTotal > 0,
            updatedCount = updatedTotal,
            skippedManualCount = skippedManual,
            totalProcessed = totalParsed,
            message = summaryText
        )
    }

    private suspend fun discoverGvaCentrosCsvUrl(): String? {
        return try {
            val apiUrl = "https://dadesobertes.gva.es/api/3/action/package_search?q=centros+docentes&rows=10"
            val json = fetchText(apiUrl) ?: return null
            val root = JSONObject(json)
            if (!root.optBoolean("success", false)) return null
            val results = root.optJSONObject("result")?.optJSONArray("results") ?: return null
            for (i in 0 until results.length()) {
                val pkg = results.optJSONObject(i) ?: continue
                val title = pkg.optString("title").lowercase(Locale.ROOT)
                if (!title.contains("centros") && !title.contains("centres")) continue
                val resources = pkg.optJSONArray("resources") ?: continue
                for (r in 0 until resources.length()) {
                    val res = resources.optJSONObject(r) ?: continue
                    val fmt = res.optString("format").lowercase(Locale.ROOT)
                    val url = res.optString("url").trim()
                    if (url.startsWith("https://") && (fmt == "csv" || url.endsWith(".csv", true))) {
                        return url
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun syncValenciaCitySchools(
        existingMap: MutableMap<String, CentroEntity>,
        barrios: List<BarrioPolygon>
    ): Pair<Int, Int> {
        val candidates = listOf(
            "https://valencia.opendatasoft.com/api/explore/v2.1/catalog/datasets/centros-educativos-en-valencia/exports/geojson",
            "https://valencia.opendatasoft.com/api/explore/v2.1/catalog/datasets/centres-educatius-en-valencia/exports/geojson",
            "https://valencia.opendatasoft.com/api/explore/v2.1/catalog/datasets/centros-educativos/exports/geojson"
        )
        for (url in candidates) {
            val text = fetchText(url) ?: continue
            val rows = parseValenciaOpenDataSchoolsGeoJson(text)
            if (rows.isNotEmpty()) {
                val res = applyParsedRows(rows, "VALENCIA_OPENDATA", existingMap, barrios)
                return res.first to rows.size
            }
        }
        return 0 to 0
    }

    private suspend fun applyParsedRows(
        parsed: List<CsvCentroRow>,
        sourceTag: String,
        existingMap: MutableMap<String, CentroEntity>,
        barrios: List<BarrioPolygon>
    ): Pair<Int, Int> {
        val now = System.currentTimeMillis()
        var updated = 0
        var skippedManual = 0
        val toUpsert = mutableListOf<CentroEntity>()

        for (row in parsed) {
            val prev = existingMap[row.codigo]
            // Only overwrite if user hasn't manually locked coordinates
            if (prev != null && prev.geoLockedByUser) {
                skippedManual++
                continue
            }
            val effLat = row.lat ?: prev?.latitud
            val effLon = row.lon ?: prev?.longitud
            val effLoc = prev?.localidad?.ifBlank { row.localidad } ?: row.localidad
            val isValencia = isValenciaCapital(effLoc)
            val rawMatch = if (isValencia && effLat != null && effLon != null && barrios.isNotEmpty()) {
                findBarrioForPoint(effLon, effLat, barrios)
            } else null
            val barrioMatch = rawMatch?.takeIf { ValenciaGeoCatalog.isUrbanBarrio(it.first, it.second) }
            val barrioLabel = barrioMatch?.let { ValenciaGeoCatalog.canonicalUrbanBarrioLabel(it.first) ?: it.first }
            val keepManual = prev?.barrioSource == "MANUAL"

            val updatedEntity = CentroEntity(
                codigo = row.codigo,
                nombre = prev?.nombre?.ifBlank { row.nombre } ?: row.nombre,
                localidad = effLoc,
                pedania = prev?.pedania.orEmpty(),
                provincia = prev?.provincia?.ifBlank { row.provincia } ?: row.provincia,
                direccion = row.direccion.ifBlank { prev?.direccion.orEmpty() },
                codigoPostal = row.cp.ifBlank { prev?.codigoPostal.orEmpty() },
                latitud = effLat,
                longitud = effLon,
                geoSource = if (row.lat != null && row.lon != null) sourceTag else (prev?.geoSource ?: "PENDIENTE"),
                geoLockedByUser = false,
                barrioValencia = when {
                    keepManual -> prev?.barrioValencia
                    !isValencia -> null
                    barrioLabel != null -> barrioLabel
                    else -> prev?.barrioValencia?.takeIf { ValenciaGeoCatalog.isUrbanBarrio(it) }
                },
                distritoValencia = when {
                    keepManual -> prev?.distritoValencia
                    !isValencia -> null
                    barrioMatch != null -> barrioMatch.second
                    else -> prev?.distritoValencia
                },
                barrioSource = when {
                    keepManual -> "MANUAL"
                    !isValencia -> "PENDIENTE"
                    barrioMatch != null -> "AJUNTAMENT_GEOJSON"
                    else -> prev?.barrioSource ?: "PENDIENTE"
                },
                updatedAtMillis = now
            )
            existingMap[row.codigo] = updatedEntity
            toUpsert.add(updatedEntity)
            if (row.lat != null && row.lon != null) updated++
        }

        if (toUpsert.isNotEmpty()) {
            toUpsert.chunked(250).forEach { centroDao.upsertAll(it) }
        }
        return updated to skippedManual
    }

    private fun geocodeViaNominatim(centro: CentroEntity): Pair<Double, Double>? {
        val cleanName = centro.nombre.trim().ifBlank { return null }
        val cleanLoc = centro.localidad.trim().ifBlank { centro.provincia.trim() }
        val queries = listOf(
            "$cleanName, $cleanLoc, España",
            "${cleanName.replace(Regex("""\b(CEIP|CP|EEI|CEP|FPA|CPFPA|CRA)\b""", RegexOption.IGNORE_CASE), "").trim()}, $cleanLoc, Comunitat Valenciana, España"
        )
        for (q in queries) {
            if (q.length < 5) continue
            val encoded = URLEncoder.encode(q, "UTF-8")
            val url = "https://nominatim.openstreetmap.org/search?q=$encoded&format=json&limit=1&countrycodes=es"
            val body = fetchText(url) ?: continue
            try {
                val arr = JSONArray(body)
                if (arr.length() > 0) {
                    val o = arr.getJSONObject(0)
                    val lat = o.optString("lat").toDoubleOrNull()
                    val lon = o.optString("lon").toDoubleOrNull()
                    if (lat != null && lon != null && lat in 37.5..41.2 && lon in -2.0..1.0) {
                        return lat to lon
                    }
                }
            } catch (_: Exception) {
                continue
            }
        }
        return null
    }

    suspend fun syncValenciaBarriosGeoJson(): GeoSyncResult {
        val candidates = listOf(
            VALENCIA_BARRIOS_GEOJSON_URL,
            "https://valencia.opendatasoft.com/api/explore/v2.1/catalog/datasets/barrios/exports/geojson?lang=es&timezone=Europe%2FMadrid",
            "https://valencia.opendatasoft.com/api/explore/v2.1/catalog/datasets/barris-barrios/records?limit=100",
            "https://valencia.opendatasoft.com/api/explore/v2.1/catalog/datasets/barrios/records?limit=100",
            "https://valencia.opendatasoft.com/api/explore/v2.1/catalog/datasets/barris/exports/geojson?lang=es&timezone=Europe%2FMadrid"
        )
        var lastError = ""
        for (url in candidates) {
            val (text, error) = fetchTextWithStatus(url)
            if (text == null) {
                if (!error.isNullOrBlank()) lastError = error
                continue
            }
            val polygons = parseBarriosGeoJson(text)
            if (polygons.isNotEmpty()) {
                val urbanOnly = polygons.filter { ValenciaGeoCatalog.isUrbanBarrio(it.nombre, it.distrito) }
                if (urbanOnly.isNotEmpty()) {
                    runCatching { barriosCacheFile.writeText(text) }
                    return applyBarriosToCenters(urbanOnly)
                } else {
                    lastError = "Sin barrios urbanos reconocidos en el archivo."
                }
            } else {
                lastError = "Respuesta recibida pero sin polígonos válidos."
            }
        }
        return GeoSyncResult(
            success = false,
            updatedCount = 0,
            skippedManualCount = 0,
            totalProcessed = 0,
            message = "No se pudieron cargar los barrios de València${if (lastError.isNotBlank()) " ($lastError)" else ""}."
        )
    }

    suspend fun assignBarriosFromCacheIfAvailable(): Int {
        val polygons = loadCachedBarrios()
        if (polygons.isEmpty()) return 0
        return applyBarriosToCenters(polygons).updatedCount
    }

    private suspend fun applyBarriosToCenters(polygons: List<BarrioPolygon>): GeoSyncResult {
        val centers = centroDao.getAll()
        var updated = 0
        var skippedManual = 0
        val modified = mutableListOf<CentroEntity>()

        for (c in centers) {
            if (c.barrioSource == "MANUAL") {
                skippedManual++
                continue
            }
            val lat = c.latitud ?: continue
            val lon = c.longitud ?: continue
            // Strictly assign València barrios ONLY to centers located in València capital (never nearby towns!)
            if (!isValenciaCapital(c.localidad)) {
                if (!c.barrioValencia.isNullOrBlank() || !c.distritoValencia.isNullOrBlank()) {
                    modified.add(
                        c.copy(
                            barrioValencia = null,
                            distritoValencia = null,
                            barrioSource = "PENDIENTE",
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                }
                continue
            }

            val match = findBarrioForPoint(lon, lat, polygons)
            val isUrban = match != null && ValenciaGeoCatalog.isUrbanBarrio(match.first, match.second)
            val newBarrio = if (isUrban) {
                ValenciaGeoCatalog.canonicalUrbanBarrioLabel(match!!.first) ?: match.first
            } else null
            val newDistrito = if (isUrban) match!!.second else null

            if (newBarrio != c.barrioValencia || newDistrito != c.distritoValencia) {
                modified.add(
                    c.copy(
                        barrioValencia = newBarrio,
                        distritoValencia = newDistrito,
                        barrioSource = if (newBarrio != null) "AJUNTAMENT_GEOJSON" else "PENDIENTE",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
                if (newBarrio != null) updated++
            }
        }
        if (modified.isNotEmpty()) {
            centroDao.upsertAll(modified)
        }
        val urbanCount = polygons.count { ValenciaGeoCatalog.isUrbanBarrio(it.nombre, it.distrito) }
        return GeoSyncResult(
            success = true,
            updatedCount = updated,
            skippedManualCount = skippedManual,
            totalProcessed = urbanCount,
            message = "Barrios urbanos de València ($urbanCount): $updated asignados."
        )
    }

    fun loadCachedBarrios(): List<BarrioPolygon> {
        return try {
            if (!barriosCacheFile.exists()) return emptyList()
            val parsed = parseBarriosGeoJson(barriosCacheFile.readText())
            if (parsed.isEmpty()) {
                barriosCacheFile.delete()
                emptyList()
            } else {
                parsed.filter { ValenciaGeoCatalog.isUrbanBarrio(it.nombre, it.distrito) }
            }
        } catch (_: Exception) {
            runCatching { barriosCacheFile.delete() }
            emptyList()
        }
    }

    private fun fetchTextWithStatus(url: String): Pair<String?, String?> {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "PlazasDocentesCV-Android/1.0 (uso personal educativo)")
                .header("Accept", "application/geo+json, application/json, */*")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null to "HTTP ${resp.code}"
                val bytes = resp.body?.bytes() ?: return null to "Respuesta vacía"
                val charset = resp.body?.contentType()?.charset(Charsets.UTF_8) ?: detectCharset(bytes)
                String(bytes, charset) to null
            }
        } catch (e: Exception) {
            null to (e.localizedMessage ?: "error de conexión")
        }
    }

    private fun fetchText(url: String): String? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "PlazasDocentesCV-Android/1.0 (uso personal educativo)")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes() ?: return null
                val charset = resp.body?.contentType()?.charset(Charsets.UTF_8) ?: detectCharset(bytes)
                String(bytes, charset)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun detectCharset(bytes: ByteArray): Charset {
        val sample = String(bytes, 0, minOf(bytes.size, 4096), Charsets.UTF_8)
        return if (sample.contains('\uFFFD')) Charset.forName("ISO-8859-1") else Charsets.UTF_8
    }

    internal data class CsvCentroRow(
        val codigo: String,
        val nombre: String,
        val localidad: String,
        val provincia: String,
        val direccion: String,
        val cp: String,
        val lat: Double?,
        val lon: Double?
    )

    internal fun parseValenciaOpenDataSchoolsGeoJson(jsonText: String): List<CsvCentroRow> {
        return try {
            val root = JSONObject(jsonText)
            val features = root.optJSONArray("features") ?: return emptyList()
            val out = mutableListOf<CsvCentroRow>()
            for (i in 0 until features.length()) {
                val f = features.optJSONObject(i) ?: continue
                val props = f.optJSONObject("properties") ?: continue
                val geom = f.optJSONObject("geometry") ?: continue
                val coords = geom.optJSONArray("coordinates") ?: continue
                if (geom.optString("type") != "Point" || coords.length() < 2) continue

                val lon = coords.optDouble(0, Double.NaN)
                val lat = coords.optDouble(1, Double.NaN)
                if (lat.isNaN() || lon.isNaN() || lat !in 39.20..39.65 || lon !in -0.60..-0.20) continue

                val rawCode = props.optString("codcen").ifBlank {
                    props.optString("codigo").ifBlank { props.optString("codi") }
                }.replace(Regex("""\D"""), "")
                val codigo = if (rawCode.length in 6..8) rawCode.padStart(8, '0') else continue

                val regimen = props.optString("regimen")
                    .ifBlank { props.optString("regim") }
                    .ifBlank { props.optString("naturaleza") }
                    .ifBlank { props.optString("naturalesa") }
                val titular = props.optString("titularidad")
                    .ifBlank { props.optString("titularitat") }
                    .ifBlank { props.optString("titular") }
                val denGen = props.optString("dgenerica")
                    .ifBlank { props.optString("denominacion_generica") }
                if (!isPublicSchoolRegimen(regimen, titular, denGen)) continue

                val nombre = props.optString("dlibre").ifBlank {
                    props.optString("despecific").ifBlank { props.optString("nombre") }
                }.trim()
                val dir = props.optString("direccion").trim()
                val cp = props.optString("codpos").trim()
                out.add(CsvCentroRow(codigo, nombre, "VALÈNCIA", "València", dir, cp, lat, lon))
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun isPublicSchoolRegimen(
        regimenRaw: String,
        titularRaw: String,
        denGenericaRaw: String = ""
    ): Boolean {
        fun norm(s: String): String =
            Normalizer.normalize(s, Normalizer.Form.NFD)
                .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
                .uppercase(Locale.ROOT)
                .trim()

        val reg = norm(regimenRaw)
        val tit = norm(titularRaw)
        val gen = norm(denGenericaRaw)
        val combined = "$reg $tit $gen"

        val privateTokens = listOf(
            "PRIVAD", "PRIVAT", "CONCERT", "SUBVENCION", "COOPERATIV",
            "FUNDACION", "FUNDACIO", "DIOCES", "PARROQ", "RELIGIOS",
            "S.L.", "S.A.", "S.L.L", "SOCIEDAD"
        )
        if (privateTokens.any { combined.contains(it) }) return false
        if (gen == "CC" || gen == "CPR" || gen.startsWith("CPR ") || gen.startsWith("CC ")) return false

        if (reg.isNotBlank() || tit.isNotBlank()) {
            val publicTokens = listOf(
                "PUBLIC", "GENERALITAT", "CONSELLERIA", "AJUNTAMENT",
                "AYUNTAMIENTO", "MUNICIPAL", "MINISTERIO", "DIPUTACI", "ESTATAL"
            )
            val regTit = "$reg $tit"
            return publicTokens.any { regTit.contains(it) }
        }
        return true
    }

    internal fun parseGvaCsv(csvText: String): List<CsvCentroRow> {
        val cleaned = csvText.removePrefix("\uFEFF")
        val lines = cleaned.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.size < 2) return emptyList()

        val separator = when {
            lines.first().count { it == ';' } >= lines.first().count { it == ',' } &&
                lines.first().count { it == ';' } >= lines.first().count { it == '\t' } -> ';'
            lines.first().count { it == '\t' } > lines.first().count { it == ',' } -> '\t'
            else -> ','
        }
        val headers = splitCsvLine(lines.first(), separator).map { it.trim().lowercase(Locale.ROOT) }

        fun findCol(vararg candidates: String): Int =
            headers.indexOfFirst { h -> candidates.any { c -> h == c || h.contains(c) } }

        val idxCod = findCol("codigo", "codi", "cod_centro", "codcen", "ccodcentro", "id_centro")
        val idxNom = findCol("denominacion", "nombre", "denominacio", "dlibre", "nom", "centro")
        val idxLoc = findCol("localidad", "localitat", "municipio", "municipi")
        val idxProv = findCol("provincia")
        val idxDir = findCol("direccion", "direccio", "domicilio", "domicili", "via")
        val idxCp = findCol("codpostal", "codpos", "cp", "codigo_postal", "codi_postal")
        val idxLat = findCol("latitud", "lat", "coord_y")
        val idxLon = findCol("longitud", "lon", "lng", "coord_x")
        val idxGeom = findCol("geom", "the_geom", "geometry")
        val idxRegimen = findCol("regimen", "regim", "règim", "naturaleza", "naturalesa", "tipus_titularitat")
        val idxTitular = findCol("titularidad", "titularitat", "titular", "dependencia")
        val idxDenGen = findCol("denominacion_generica", "denominacio_generica", "dgenerica", "tipo_centro", "tipus_centre")

        if (idxCod < 0) return emptyList()

        val result = mutableListOf<CsvCentroRow>()
        for (i in 1 until lines.size) {
            val cols = splitCsvLine(lines[i], separator)
            val regimenRaw = if (idxRegimen >= 0) cols.getOrNull(idxRegimen).orEmpty() else ""
            val titularRaw = if (idxTitular >= 0) cols.getOrNull(idxTitular).orEmpty() else ""
            val denGenRaw = if (idxDenGen >= 0) cols.getOrNull(idxDenGen).orEmpty() else ""
            if (!isPublicSchoolRegimen(regimenRaw, titularRaw, denGenRaw)) continue

            val rawCod = cols.getOrNull(idxCod)?.trim()?.replace(Regex("""\D"""), "").orEmpty()
            val codigo = if (rawCod.length in 6..8) rawCod.padStart(8, '0') else continue

            var lat = cols.getOrNull(idxLat)?.replace(",", ".")?.toDoubleOrNull()
            var lon = cols.getOrNull(idxLon)?.replace(",", ".")?.toDoubleOrNull()

            if ((lat == null || lon == null) && idxGeom >= 0) {
                val geom = cols.getOrNull(idxGeom).orEmpty()
                val pt = Regex("""POINT\s*\(\s*(-?\d+(?:\.\d+)?)\s+(-?\d+(?:\.\d+)?)\s*\)""", RegexOption.IGNORE_CASE)
                    .find(geom)
                if (pt != null) {
                    val x = pt.groupValues[1].toDoubleOrNull()
                    val y = pt.groupValues[2].toDoubleOrNull()
                    if (x != null && y != null && abs(x) <= 180 && abs(y) <= 90) {
                        lon = x
                        lat = y
                    }
                }
            }

            // Detect swapped lat/lon if needed (CV is ~lat 37.5..41.2, lon -2.0..1.0)
            if (lat != null && lon != null && lat in -2.0..1.0 && lon in 37.5..41.2) {
                val tmp = lat
                lat = lon
                lon = tmp
            }

            val validCoords = lat != null && lon != null && lat in 37.5..41.2 && lon in -2.0..1.0

            val provRaw = cols.getOrNull(idxProv)?.trim().orEmpty()
            val prov = when {
                codigo.startsWith("03") || provRaw.contains("alac", true) || provRaw.contains("alic", true) -> "Alacant"
                codigo.startsWith("12") || provRaw.contains("cast", true) -> "Castelló"
                codigo.startsWith("46") || provRaw.contains("val", true) -> "València"
                else -> provRaw
            }

            result.add(
                CsvCentroRow(
                    codigo = codigo,
                    nombre = cols.getOrNull(idxNom)?.trim().orEmpty(),
                    localidad = cols.getOrNull(idxLoc)?.trim().orEmpty(),
                    provincia = prov,
                    direccion = cols.getOrNull(idxDir)?.trim().orEmpty(),
                    cp = cols.getOrNull(idxCp)?.trim().orEmpty(),
                    lat = if (validCoords) lat else null,
                    lon = if (validCoords) lon else null
                )
            )
        }
        return result
    }

    internal fun parseBarriosGeoJson(jsonText: String): List<BarrioPolygon> {
        return try {
            val cleaned = jsonText.trim().removePrefix("\uFEFF")
            if (!cleaned.startsWith("{")) return emptyList()
            val root = JSONObject(cleaned)
            val result = mutableListOf<BarrioPolygon>()

            // Case 1: Standard GeoJSON FeatureCollection
            val features = root.optJSONArray("features")
            if (features != null) {
                for (i in 0 until features.length()) {
                    val f = features.optJSONObject(i) ?: continue
                    val props = f.optJSONObject("properties") ?: continue
                    val geom = f.optJSONObject("geometry") ?: continue
                    addBarrioPolygonFromPropsAndGeom(props, geom, result)
                }
                if (result.isNotEmpty()) return result
            }

            // Case 2: OpenDataSoft v2.1 /records JSON ({ "results": [ { ..., "geo_shape": { "geometry": ... } } ] })
            val results = root.optJSONArray("results")
            if (results != null) {
                for (i in 0 until results.length()) {
                    val row = results.optJSONObject(i) ?: continue
                    val geom = row.optJSONObject("geo_shape")?.optJSONObject("geometry")
                        ?: row.optJSONObject("geometry")
                        ?: row.optJSONObject("geo_shape")
                        ?: continue
                    addBarrioPolygonFromPropsAndGeom(row, geom, result)
                }
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun addBarrioPolygonFromPropsAndGeom(
        props: JSONObject,
        geom: JSONObject,
        out: MutableList<BarrioPolygon>
    ) {
        val nombre = firstNonBlankProp(
            props,
            "nombre", "nom", "barri", "nom_barrio", "nom_barri", "BARRIO", "NOMBRE", "NOM"
        )
        if (nombre.isBlank()) return

        val rawDistrito = firstNonBlankProp(
            props,
            "nomdistrit", "nom_districte", "nom_distrito", "distrito", "districte", "DISTRITO", "coddistrit", "cod_districte"
        )
        val distrito = ValenciaGeoCatalog.DISTRICT_NAMES_BY_CODE[rawDistrito.trim()] ?: rawDistrito

        val type = geom.optString("type")
        val coords = geom.optJSONArray("coordinates") ?: return
        val rings = mutableListOf<List<Pair<Double, Double>>>()

        when (type) {
            "Polygon" -> extractPolygonRings(coords, rings)
            "MultiPolygon" -> {
                for (p in 0 until coords.length()) {
                    val poly = coords.optJSONArray(p) ?: continue
                    extractPolygonRings(poly, rings)
                }
            }
        }
        if (rings.isNotEmpty()) {
            out.add(BarrioPolygon(nombre, distrito, rings))
        }
    }

    private fun firstNonBlankProp(obj: JSONObject, vararg keys: String): String {
        for (k in keys) {
            if (obj.has(k) && !obj.isNull(k)) {
                val v = obj.opt(k)?.toString()?.trim().orEmpty()
                if (v.isNotEmpty() && v != "null") return v
            }
        }
        return ""
    }

    private fun extractPolygonRings(polyCoords: JSONArray, out: MutableList<List<Pair<Double, Double>>>) {
        val outer = polyCoords.optJSONArray(0) ?: return
        val pts = mutableListOf<Pair<Double, Double>>()
        for (j in 0 until outer.length()) {
            val pair = outer.optJSONArray(j) ?: continue
            val lon = pair.optDouble(0, Double.NaN)
            val lat = pair.optDouble(1, Double.NaN)
            if (!lon.isNaN() && !lat.isNaN()) {
                pts.add(lon to lat)
            }
        }
        if (pts.size >= 3) out.add(pts)
    }

    internal fun findBarrioForPoint(lon: Double, lat: Double, polygons: List<BarrioPolygon>): Pair<String, String>? {
        for (poly in polygons) {
            for (ring in poly.rings) {
                if (isPointInPolygon(lon, lat, ring)) {
                    return poly.nombre to poly.distrito
                }
            }
        }
        return null
    }

    internal fun isPointInPolygon(x: Double, y: Double, ring: List<Pair<Double, Double>>): Boolean {
        var inside = false
        var j = ring.size - 1
        for (i in ring.indices) {
            val xi = ring[i].first
            val yi = ring[i].second
            val xj = ring[j].first
            val yj = ring[j].second
            val intersect = ((yi > y) != (yj > y)) &&
                (x < (xj - xi) * (y - yi) / ((yj - yi).takeIf { abs(it) > 1e-12 } ?: 1e-12) + xi)
            if (intersect) inside = !inside
            j = i
        }
        return inside
    }

    private fun splitCsvLine(line: String, separator: Char): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == separator && !inQuotes -> {
                    result.add(current.toString())
                    current.clear()
                }
                else -> current.append(ch)
            }
        }
        result.add(current.toString())
        return result
    }

    private fun isValenciaCapital(localidad: String): Boolean =
        ValenciaGeoCatalog.isValenciaCapital(localidad)

    companion object {
        const val GVA_ICV_CENTROS_CSV_URL =
            "https://terramapas.icv.gva.es/12_Centros_wfs?request=GetFeature&service=WFS&version=2.0.0&typename=CentrosDocentesRegimen&outputformat=csv"
        const val VALENCIA_BARRIOS_GEOJSON_URL =
            "https://valencia.opendatasoft.com/api/explore/v2.1/catalog/datasets/barris-barrios/exports/geojson?lang=es&timezone=Europe%2FMadrid"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}
