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
    VALENCIA(
        label = "València",
        codePrefix = "46",
        provinciaAliases = setOf("valencia", "valència"),
        lat = 39.4699,
        lon = -0.3763,
        defaultZoom = 12.6
    ),
    ALICANTE(
        label = "Alicante",
        codePrefix = "03",
        provinciaAliases = setOf("alacant", "alicante"),
        lat = 38.3452,
        lon = -0.4810,
        defaultZoom = 12.6
    ),
    CASTELLON(
        label = "Castellón",
        codePrefix = "12",
        provinciaAliases = setOf("castello", "castelló", "castellon", "castellón"),
        lat = 39.9864,
        lon = -0.0513,
        defaultZoom = 12.6
    )
}

object ValenciaGeoCatalog {

    /**
     * Lista oficial de los 87 barrios de la ciudad de València (19 distritos, Ajuntament de València).
     */
    val OFFICIAL_BARRIOS: List<String> = listOf(
        // Ciutat Vella (6)
        "La Seu",
        "La Xerea",
        "El Carme",
        "El Pilar",
        "El Mercat",
        "Sant Francesc",
        // L'Eixample (3)
        "Russafa",
        "El Pla del Remei",
        "Gran Via",
        // Extramurs (4)
        "El Botànic",
        "La Roqueta",
        "La Petxina",
        "Arrancapins",
        // Campanar (4)
        "Campanar",
        "Les Tendetes",
        "El Calvari",
        "Sant Pau",
        // La Saïdia (5)
        "Marxalenes",
        "Morvedre",
        "Trinitat",
        "Tormos",
        "Sant Antoni",
        // El Pla del Real (4)
        "Exposició",
        "Mestalla",
        "Jaume Roig",
        "Ciutat Universitària",
        // L'Olivereta (5)
        "Nou Moles",
        "Soternes",
        "Tres Forques",
        "La Fontsanta",
        "La Llum",
        // Patraix (5)
        "Patraix",
        "Sant Isidre",
        "Vara de Quart",
        "Safranar",
        "Favara",
        // Jesús (5)
        "La Raiosa",
        "L'Hort de Senabre",
        "La Creu Coberta",
        "Sant Marcel·lí",
        "Camí Real",
        // Quatre Carreres (7)
        "Montolivet",
        "En Corts",
        "Malilla",
        "La Fonteta de Sant Lluís",
        "Na Rovella",
        "La Punta",
        "Ciutat de les Arts i les Ciències",
        // Poblats Marítims (5)
        "El Grau",
        "El Cabanyal-El Canyamelar",
        "La Malva-rosa",
        "Beteró",
        "Natzaret",
        // Camins al Grau (5)
        "Aiora",
        "Albors",
        "La Creu del Grau",
        "Camí Fondo",
        "Penya-roja",
        // Algirós (5)
        "L'Illa Perduda",
        "Ciutat Jardí",
        "L'Amistat",
        "La Bega Baixa",
        "La Carrasca",
        // Benimaclet (2)
        "Benimaclet",
        "Camí de Vera",
        // Rascanya (3)
        "Orriols",
        "Torrefiel",
        "Sant Llorenç",
        // Benicalap (2)
        "Benicalap",
        "Ciutat Fallera",
        // Pobles del Nord (7)
        "Benifaraig",
        "Poble Nou",
        "Carpesa",
        "Cases de Bàrcena",
        "Mauella",
        "Massarrojos",
        "Borbotó",
        // Pobles de l'Oest (2)
        "Benimàmet",
        "Beniferri",
        // Pobles del Sud (8)
        "Forn d'Alcedo",
        "Castellar-l'Oliveral",
        "Pinedo",
        "El Saler",
        "El Palmar",
        "El Perellonet",
        "La Torre",
        "Faitanar"
    ).sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { normalizeKey(it) })

    private val CANONICAL_ALIASES: Map<String, String> = mapOf(
        "ruzafa" to "russafa",
        "el carmen" to "el carme",
        "velluters" to "el pilar",
        "el pilar velluters" to "el pilar",
        "la fuensanta" to "la fontsanta",
        "monteolivete" to "montolivet",
        "fuente de san luis" to "la fonteta de sant lluis",
        "ciudad de las artes y las ciencias" to "ciutat de les arts i les ciencies",
        "cabanyal canyameral" to "el cabanyal el canyamelar",
        "el cabanyal canyameral" to "el cabanyal el canyamelar",
        "nazaret" to "natzaret",
        "ayora" to "aiora",
        "illa perduda" to "l illa perduda",
        "vega baixa" to "la bega baixa",
        "els orriols" to "orriols",
        "mahuella" to "mauella",
        "mahuella tauladella" to "mauella",
        "el forn d alcedo" to "forn d alcedo",
        "el castellar l oliveral" to "castellar l oliveral",
        "exposicion" to "exposicio",
        "la raiosa" to "la raiosa",
        "sant marcelli" to "sant marcel li",
        "ciudad jardin" to "ciutat jardi",
        "ciudad universitaria" to "ciutat universitaria",
        "la malvarrosa" to "la malva rosa",
        "pena roja" to "penya roja",
        "benimamet" to "benimamet",
        "cases de barcena" to "cases de barcena"
    )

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

    fun barrioMatches(centroBarrio: String?, selectedBarrios: Set<String>): Boolean {
        if (selectedBarrios.isEmpty()) return true
        val actual = centroBarrio?.takeIf { it.isNotBlank() } ?: return false
        val actualKey = canonicalBarrioKey(actual)
        return selectedBarrios.any { canonicalBarrioKey(it) == actualKey }
    }

    fun mergeAvailableBarrios(
        fromCentros: List<String>,
        fromPolygons: List<String>
    ): List<String> {
        val byKey = LinkedHashMap<String, String>()
        // Keep official Ajuntament names first, then any extra from Open Data polygons or centers
        OFFICIAL_BARRIOS.forEach { name ->
            byKey.putIfAbsent(canonicalBarrioKey(name), name)
        }
        fromPolygons.forEach { name ->
            val trimmed = name.trim()
            if (trimmed.isNotEmpty()) {
                byKey.putIfAbsent(canonicalBarrioKey(trimmed), trimmed)
            }
        }
        fromCentros.forEach { name ->
            val trimmed = name.trim()
            if (trimmed.isNotEmpty()) {
                byKey.putIfAbsent(canonicalBarrioKey(trimmed), trimmed)
            }
        }
        return byKey.values.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { normalizeKey(it) })
    }

    fun matchesCity(
        centro: CentroEntity?,
        provincia: String,
        centroCodigo: String,
        city: CvCityFilter
    ): Boolean {
        val provNorm = normalizeKey(provincia.ifBlank { centro?.provincia.orEmpty() })
        if (provNorm.isNotEmpty() && provNorm in city.provinciaAliases.map(::normalizeKey)) {
            return true
        }
        return centroCodigo.startsWith(city.codePrefix)
    }

    fun openGoogleMapsDirections(
        context: Context,
        lat: Double,
        lon: Double,
        label: String
    ) {
        val dirUri = Uri.parse(
            "https://www.google.com/maps/dir/?api=1&destination=$lat,$lon"
        )
        val googleMapsIntent = Intent(Intent.ACTION_VIEW, dirUri).apply {
            setPackage("com.google.android.apps.maps")
        }
        try {
            context.startActivity(googleMapsIntent)
            return
        } catch (_: ActivityNotFoundException) {
            // Fall through to generic maps/browser intent
        }

        val webIntent = Intent(Intent.ACTION_VIEW, dirUri)
        try {
            context.startActivity(webIntent)
            return
        } catch (_: ActivityNotFoundException) {
            // Fall through to geo: URI
        }

        val geoUri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(label)})")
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
}
