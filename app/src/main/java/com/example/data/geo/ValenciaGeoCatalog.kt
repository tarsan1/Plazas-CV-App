package com.example.data.geo

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.example.data.db.CentroEntity
import java.text.Normalizer
import java.util.Locale

enum class CvCityFilter(
    val label: String,
    val codePrefix: String,
    val provinciaAliases: Set<String>,
    val lat: Double,
    val lon: Double,
    val defaultZoom: Double
) {
    VALENCIA_CIUDAD(
        label = "València ciudad",
        codePrefix = "46",
        provinciaAliases = emptySet(),
        lat = 39.4699,
        lon = -0.3763,
        defaultZoom = 13.4
    ),
    VALENCIA(
        label = "València (prov.)",
        codePrefix = "46",
        provinciaAliases = setOf("valencia", "valència"),
        lat = 39.4699,
        lon = -0.3763,
        defaultZoom = 10.2
    ),
    ALICANTE(
        label = "Alicante (prov.)",
        codePrefix = "03",
        provinciaAliases = setOf("alacant", "alicante"),
        lat = 38.3452,
        lon = -0.4810,
        defaultZoom = 10.2
    ),
    CASTELLON(
        label = "Castellón (prov.)",
        codePrefix = "12",
        provinciaAliases = setOf("castello", "castelló", "castellon", "castellón"),
        lat = 39.9864,
        lon = -0.0513,
        defaultZoom = 10.2
    )
}

object ValenciaGeoCatalog {

    val DISTRICT_NAMES_BY_CODE: Map<String, String> = mapOf(
        "1" to "Ciutat Vella", "01" to "Ciutat Vella",
        "2" to "L'Eixample", "02" to "L'Eixample",
        "3" to "Extramurs", "03" to "Extramurs",
        "4" to "Campanar", "04" to "Campanar",
        "5" to "La Saïdia", "05" to "La Saïdia",
        "6" to "El Pla del Real", "06" to "El Pla del Real",
        "7" to "L'Olivereta", "07" to "L'Olivereta",
        "8" to "Patraix", "08" to "Patraix",
        "9" to "Jesús", "09" to "Jesús",
        "10" to "Quatre Carreres",
        "11" to "Poblats Marítims",
        "12" to "Camins al Grau",
        "13" to "Algirós",
        "14" to "Benimaclet",
        "15" to "Rascanya",
        "16" to "Benicalap",
        "17" to "Pobles del Nord",
        "18" to "Pobles de l'Oest",
        "19" to "Pobles del Sud"
    )

    /**
     * Los 70 barrios urbanos oficiales de la ciudad de València (distritos 1 a 16).
     * Se excluyen las 17 pedanías / pueblos (Pobles del Nord, de l'Oest y del Sud).
     */
    val URBAN_BARRIOS: List<String> = listOf(
        // 1. Ciutat Vella (6)
        "La Seu",
        "La Xerea",
        "El Carme",
        "El Pilar",
        "El Mercat",
        "Sant Francesc",
        // 2. L'Eixample (3)
        "Russafa",
        "El Pla del Remei",
        "Gran Via",
        // 3. Extramurs (4)
        "El Botànic",
        "La Roqueta",
        "La Petxina",
        "Arrancapins",
        // 4. Campanar (4)
        "Campanar",
        "Les Tendetes",
        "El Calvari",
        "Sant Pau",
        // 5. La Saïdia (5)
        "Marxalenes",
        "Morvedre",
        "Trinitat",
        "Tormos",
        "Sant Antoni",
        // 6. El Pla del Real (4)
        "Exposició",
        "Mestalla",
        "Jaume Roig",
        "Ciutat Universitària",
        // 7. L'Olivereta (5)
        "Nou Moles",
        "Soternes",
        "Tres Forques",
        "La Fontsanta",
        "La Llum",
        // 8. Patraix (5)
        "Patraix",
        "Sant Isidre",
        "Vara de Quart",
        "Safranar",
        "Favara",
        // 9. Jesús (5)
        "La Raiosa",
        "L'Hort de Senabre",
        "La Creu Coberta",
        "Sant Marcel·lí",
        "Camí Real",
        // 10. Quatre Carreres (7)
        "Montolivet",
        "En Corts",
        "Malilla",
        "La Fonteta de Sant Lluís",
        "Na Rovella",
        "La Punta",
        "Ciutat de les Arts i les Ciències",
        // 11. Poblats Marítims (5)
        "El Grau",
        "El Cabanyal-El Canyamelar",
        "La Malva-rosa",
        "Beteró",
        "Natzaret",
        // 12. Camins al Grau (5)
        "Aiora",
        "Albors",
        "La Creu del Grau",
        "Camí Fondo",
        "Penya-roja",
        // 13. Algirós (5)
        "L'Illa Perduda",
        "Ciutat Jardí",
        "L'Amistat",
        "La Bega Baixa",
        "La Carrasca",
        // 14. Benimaclet (2)
        "Benimaclet",
        "Camí de Vera",
        // 15. Rascanya (3)
        "Orriols",
        "Torrefiel",
        "Sant Llorenç",
        // 16. Benicalap (2)
        "Benicalap",
        "Ciutat Fallera"
    ).sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { normalizeKey(it) })

    /** Alias de compatibilidad: apunta exclusivamente a los 70 barrios urbanos. */
    val OFFICIAL_BARRIOS: List<String> get() = URBAN_BARRIOS

    private val PEDANIAS_EXCLUIDAS_KEYS: Set<String> = setOf(
        // Pobles del Nord (17)
        "benifaraig",
        "poble nou",
        "carpesa",
        "cases de barcena",
        "mauella",
        "mahuella",
        "mahuella tauladella",
        "massarrojos",
        "borboto",
        // Pobles de l'Oest (18)
        "benimamet",
        "beniferri",
        // Pobles del Sud (19)
        "forn d alcedo",
        "el forn d alcedo",
        "castellar l oliveral",
        "el castellar l oliveral",
        "pinedo",
        "el saler",
        "el palmar",
        "el perellonet",
        "la torre",
        "faitanar"
    )

    private val CANONICAL_ALIASES: Map<String, String> = mapOf(
        "ruzafa" to "russafa",
        "el carmen" to "el carme",
        "velluters" to "el pilar",
        "el pilar velluters" to "el pilar",
        "la fuensanta" to "la fontsanta",
        "monteolivete" to "montolivet",
        "fuente de san luis" to "la fonteta de sant lluis",
        "la fuente de san luis" to "la fonteta de sant lluis",
        "ciudad de las artes y las ciencias" to "ciutat de les arts i les ciencies",
        "ciutat de les arts i les ciencies" to "ciutat de les arts i les ciencies",
        "cabanyal canyameral" to "el cabanyal el canyamelar",
        "el cabanyal canyameral" to "el cabanyal el canyamelar",
        "cabanyal el canyamelar" to "el cabanyal el canyamelar",
        "nazaret" to "natzaret",
        "ayora" to "aiora",
        "illa perduda" to "l illa perduda",
        "vega baixa" to "la bega baixa",
        "els orriols" to "orriols",
        "exposicion" to "exposicio",
        "la raiosa" to "la raiosa",
        "sant marcelli" to "sant marcel li",
        "ciudad jardin" to "ciutat jardi",
        "ciudad universitaria" to "ciutat universitaria",
        "la malvarrosa" to "la malva rosa",
        "malvarrosa" to "la malva rosa",
        "malva rosa" to "la malva rosa",
        "pena roja" to "penya roja",
        "la cruz cubierta" to "la creu coberta",
        "la cruz del grado" to "la creu del grau",
        "el grao" to "el grau",
        "san marcelino" to "sant marcel li",
        "san isidro" to "sant isidre",
        "san antonio" to "sant antoni",
        "san lorenzo" to "sant llorenc",
        "san pablo" to "sant pau",
        "san francesc" to "sant francesc",
        "san francisco" to "sant francesc",
        "el botanico" to "el botanic",
        "el mercado" to "el mercat",
        "el calvario" to "el calvari",
        "las tendetes" to "les tendetes",
        "ciudad fallera" to "ciutat fallera",
        "camino real" to "cami real",
        "camino hondo" to "cami fondo",
        "camino de vera" to "cami de vera",
        "tres forques" to "tres forques",
        "hort de senabre" to "l hort de senabre",
        "mahuella" to "mauella",
        "mahuella tauladella" to "mauella",
        "el forn d alcedo" to "forn d alcedo",
        "el castellar l oliveral" to "castellar l oliveral"
    )

    private val URBAN_KEYS: Map<String, String> by lazy {
        URBAN_BARRIOS.associateBy { canonicalBarrioKey(it) }
    }

    fun normalizeKey(raw: String): String {
        val nfd = Normalizer.normalize(raw.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return nfd
            .replace(Regex("\\p{M}+"), "")
            .replace('·', ' ')
            .replace('-', ' ')
            .replace('\'', ' ')
            .replace('’', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun canonicalBarrioKey(raw: String): String {
        val norm = normalizeKey(raw)
        return CANONICAL_ALIASES[norm] ?: norm
    }

    fun isValenciaCapital(localidad: String?): Boolean {
        val norm = normalizeKey(localidad.orEmpty())
        return norm == "valencia" || norm.startsWith("valencia ")
    }

    /**
     * Comprueba estrictamente que un centro pertenezca al casco urbano de València ciudad:
     * excluye pueblos de la provincia (Mislata, Torrent, Burjassot, etc.) y las 17 pedanías.
     */
    fun isValenciaCiudadCenter(
        localidad: String?,
        pedania: String? = null,
        barrioValencia: String? = null
    ): Boolean {
        if (!isValenciaCapital(localidad)) return false
        val pedKey = canonicalBarrioKey(pedania.orEmpty())
        if (pedKey.isNotEmpty() && pedKey in PEDANIAS_EXCLUIDAS_KEYS) return false
        val barrioKey = canonicalBarrioKey(barrioValencia.orEmpty())
        if (barrioKey.isNotEmpty() && barrioKey in PEDANIAS_EXCLUIDAS_KEYS) return false
        return true
    }

    fun isUrbanBarrio(name: String, distrito: String = ""): Boolean {
        val distNorm = normalizeKey(distrito)
        if (distNorm == "17" || distNorm == "18" || distNorm == "19" ||
            distNorm.contains("pobles del nord") ||
            distNorm.contains("pobles de l oest") ||
            distNorm.contains("pobles del sud") ||
            distNorm.contains("poblats del nord") ||
            distNorm.contains("poblats de l oest") ||
            distNorm.contains("poblats del sud")
        ) {
            return false
        }
        val key = canonicalBarrioKey(name)
        if (key.isEmpty() || key in PEDANIAS_EXCLUIDAS_KEYS) return false
        return key in URBAN_KEYS
    }

    fun canonicalUrbanBarrioLabel(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return URBAN_KEYS[canonicalBarrioKey(raw)]
    }

    fun barrioMatches(centroBarrio: String?, selectedBarrios: Set<String>): Boolean {
        if (selectedBarrios.isEmpty()) return true
        val actual = centroBarrio?.takeIf { it.isNotBlank() } ?: return false
        val actualKey = canonicalBarrioKey(actual)
        return selectedBarrios.any { canonicalBarrioKey(it) == actualKey }
    }

    /**
     * Indica si un barrio concreto está marcado explícitamente en la selección de filtros.
     * A diferencia de [barrioMatches], devuelve false cuando [selectedBarrios] está vacío.
     */
    fun isBarrioSelected(barrio: String?, selectedBarrios: Set<String>): Boolean {
        if (selectedBarrios.isEmpty() || barrio.isNullOrBlank()) return false
        val key = canonicalBarrioKey(barrio)
        return selectedBarrios.any { canonicalBarrioKey(it) == key }
    }

    /**
     * Devuelve exclusivamente los 70 barrios urbanos oficiales de València ciudad
     * (sin pueblos ni pedanías).
     */
    fun mergeAvailableBarrios(
        fromCentros: List<String>,
        fromPolygons: List<String>
    ): List<String> {
        val result = LinkedHashMap<String, String>()
        URBAN_BARRIOS.forEach { name ->
            result[canonicalBarrioKey(name)] = name
        }
        // Only keep polygon/center entries that map to an official urban barrio (exclude towns/pedanías)
        (fromPolygons + fromCentros).forEach { candidate ->
            val label = canonicalUrbanBarrioLabel(candidate)
            if (label != null) {
                result.putIfAbsent(canonicalBarrioKey(label), label)
            }
        }
        return result.values.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { normalizeKey(it) })
    }

    fun matchesCity(
        centro: CentroEntity?,
        provincia: String,
        centroCodigo: String,
        city: CvCityFilter,
        localidad: String = "",
        pedania: String = ""
    ): Boolean {
        if (city == CvCityFilter.VALENCIA_CIUDAD) {
            return isValenciaCiudadCenter(
                localidad = localidad.ifBlank { centro?.localidad.orEmpty() },
                pedania = pedania.ifBlank { centro?.pedania.orEmpty() },
                barrioValencia = centro?.barrioValencia
            )
        }
        val provNorm = normalizeKey(provincia.ifBlank { centro?.provincia.orEmpty() })
        if (provNorm.isNotEmpty() && provNorm in city.provinciaAliases.map(::normalizeKey)) {
            return true
        }
        return centroCodigo.startsWith(city.codePrefix)
    }

    fun buildSchoolSearchQuery(
        nombre: String,
        localidad: String = "",
        provincia: String = "",
        codigo: String = ""
    ): String {
        val parts = mutableListOf<String>()
        val seenKeys = mutableSetOf<String>()

        fun addIfUnique(raw: String) {
            val cleaned = raw.trim().replace(Regex("""\s+"""), " ")
            if (cleaned.isEmpty()) return
            val key = normalizeKey(cleaned)
            if (key.isEmpty() || !seenKeys.add(key)) return
            parts.add(cleaned)
        }

        addIfUnique(nombre.ifBlank { codigo })
        addIfUnique(localidad)
        addIfUnique(provincia)
        return parts.joinToString(", ")
    }

    fun buildGoogleMapsSearchUrl(query: String): String {
        val encoded = java.net.URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
            .replace("+", "%20")
        return "https://www.google.com/maps/search/?api=1&query=$encoded"
    }

    fun buildGoogleWebSearchUrl(query: String): String {
        val encoded = java.net.URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
            .replace("+", "%20")
        return "https://www.google.com/search?q=$encoded"
    }

    fun openSchoolInGoogleMaps(
        context: Context,
        nombre: String,
        localidad: String = "",
        provincia: String = "",
        codigo: String = ""
    ) {
        val query = buildSchoolSearchQuery(
            nombre = nombre,
            localidad = localidad,
            provincia = provincia,
            codigo = codigo
        )
        if (query.isBlank()) {
            Toast.makeText(context, "Este centro no tiene nombre ni localidad para buscar.", Toast.LENGTH_SHORT).show()
            return
        }
        val mapsUri = Uri.parse(buildGoogleMapsSearchUrl(query))
        val googleMapsIntent = Intent(Intent.ACTION_VIEW, mapsUri).apply {
            setPackage("com.google.android.apps.maps")
        }
        try {
            context.startActivity(googleMapsIntent)
            return
        } catch (_: ActivityNotFoundException) {
            // Fall through to browser/generic handler
        }

        val webIntent = Intent(Intent.ACTION_VIEW, mapsUri)
        try {
            context.startActivity(webIntent)
            return
        } catch (_: ActivityNotFoundException) {
            // Fall through to generic geo: search URI
        }

        val geoUri = Uri.parse("geo:0,0?q=${Uri.encode(query)}")
        val geoIntent = Intent(Intent.ACTION_VIEW, geoUri)
        try {
            context.startActivity(geoIntent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                context,
                "No se encontró Google Maps ni ninguna aplicación de mapas.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun openSchoolInGoogleBrowser(
        context: Context,
        nombre: String,
        localidad: String = "",
        provincia: String = "",
        codigo: String = ""
    ) {
        val query = buildSchoolSearchQuery(
            nombre = nombre,
            localidad = localidad,
            provincia = provincia,
            codigo = codigo
        )
        if (query.isBlank()) {
            Toast.makeText(context, "Este centro no tiene nombre para buscar.", Toast.LENGTH_SHORT).show()
            return
        }
        val searchUri = Uri.parse(buildGoogleWebSearchUrl(query))
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, searchUri))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                context,
                "No se encontró un navegador para abrir la búsqueda en Google.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun openGoogleMapsDirections(
        context: Context,
        lat: Double,
        lon: Double,
        label: String
    ) {
        openSchoolInGoogleMaps(
            context = context,
            nombre = label
        )
    }
}
