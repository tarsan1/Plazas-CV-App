package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Directions
import androidx.compose.material.icons.outlined.EditLocationAlt
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.db.CentroEntity
import com.example.data.db.PlazaConCentro
import com.example.data.geo.CvCityFilter
import com.example.data.geo.ValenciaGeoCatalog
import com.example.data.holidays.MadridTime
import com.example.data.model.MapBaseLayer
import com.example.data.model.PlazaTypes
import com.example.data.model.SpecialtyGroup
import com.example.ui.MainUiState
import com.example.ui.components.StatusPill
import com.example.ui.theme.BadgeSustitucion
import com.example.ui.theme.BadgeVacante
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import java.util.Locale

private val VALENCIA_CENTER = GeoPoint(39.4699, -0.3763)
private const val VALENCIA_DEFAULT_ZOOM = 13.4
private const val CV_OVERVIEW_ZOOM = 7.8

private val COLOR_VACANTE_INT = android.graphics.Color.parseColor("#1E7E6C")
private val COLOR_SUST_DET_INT = android.graphics.Color.parseColor("#C96A1B")
private val COLOR_SUST_INDET_INT = android.graphics.Color.parseColor("#A8325D")
private val COLOR_PLUM_COMPOSE = Color(0xFFA8325D)

private enum class MapHoursBucket(val label: String) {
    TODAS("Todas"),
    COMPLETA("Completa (23 h)"),
    PARCIAL("Parcial (<23 h)"),
    MENOS_12("< 12 h"),
    ENTRE_12_18("12–18 h"),
    ENTRE_18_22("18–22 h")
}

private data class MapFilterState(
    val query: String = "",
    val cities: Set<CvCityFilter> = emptySet(),
    val specialties: Set<String> = emptySet(),
    val tipos: Set<String> = emptySet(),
    val barrios: Set<String> = emptySet(),
    val localidades: Set<String> = emptySet(),
    val hoursBucket: MapHoursBucket = MapHoursBucket.TODAS,
    val onlyItinerante: Boolean = false,
    val onlySinReqLing: Boolean = false,
    val onlySustituciones: Boolean = false
) {
    val activeSheetCount: Int
        get() = listOf(
            cities.isNotEmpty(),
            specialties.isNotEmpty(),
            tipos.isNotEmpty(),
            barrios.isNotEmpty(),
            localidades.isNotEmpty(),
            hoursBucket != MapHoursBucket.TODAS,
            onlyItinerante,
            onlySinReqLing
        ).count { it }
}

private data class MapSchoolCluster(
    val centro: CentroEntity,
    val plazas: List<PlazaConCentro>,
    val vacantes: Int,
    val sustDet: Int,
    val sustIndet: Int,
    val minHours: Double,
    val maxHours: Double,
    val latestDate: String,
    val latestObs: String
) {
    val total: Int get() = plazas.size
    val dominantColorInt: Int
        get() = when {
            sustIndet >= sustDet && sustIndet >= vacantes && sustIndet > 0 -> COLOR_SUST_INDET_INT
            sustDet >= vacantes && sustDet > 0 -> COLOR_SUST_DET_INT
            else -> COLOR_VACANTE_INT
        }
}

private const val IGN_BASE_WMTS_URL = "https://www.ign.es/wmts/ign-base"
private const val IGN_PNOA_WMTS_URL = "https://www.ign.es/wmts/pnoa-ma"

internal fun createIgnWmtsTileSource(
    name: String,
    baseUrl: String,
    layer: String,
    format: String,
    attribution: String,
    minZoom: Int = 5,
    maxZoom: Int = 19
): OnlineTileSourceBase = object : OnlineTileSourceBase(
    name,
    minZoom,
    maxZoom,
    256,
    if (format == "image/png") ".png" else ".jpg",
    arrayOf(baseUrl),
    attribution
) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val z = MapTileIndex.getZoom(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        return "$baseUrl?SERVICE=WMTS&VERSION=1.0.0&REQUEST=GetTile&LAYER=$layer" +
            "&STYLE=default&FORMAT=$format&TILEMATRIXSET=GoogleMapsCompatible" +
            "&TILEMATRIX=$z&TILEROW=$y&TILECOL=$x"
    }
}

internal fun createEsriTileSource(
    name: String,
    serviceName: String,
    attribution: String,
    minZoom: Int = 2,
    maxZoom: Int = 19
): OnlineTileSourceBase = object : OnlineTileSourceBase(
    name,
    minZoom,
    maxZoom,
    256,
    "",
    arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/$serviceName/MapServer/tile/"),
    attribution
) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val z = MapTileIndex.getZoom(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        return "${baseUrl}$z/$y/$x"
    }
}

internal val ESRI_STREET_SOURCE: OnlineTileSourceBase = createEsriTileSource(
    name = "EsriWorldStreetMap",
    serviceName = "World_Street_Map",
    attribution = "Tiles © Esri"
)

internal val ESRI_TOPO_SOURCE: OnlineTileSourceBase = createEsriTileSource(
    name = "EsriWorldTopoMap",
    serviceName = "World_Topo_Map",
    attribution = "Tiles © Esri"
)

internal val IGN_TODO_SOURCE: OnlineTileSourceBase = createIgnWmtsTileSource(
    name = "IGNBaseTodo",
    baseUrl = IGN_BASE_WMTS_URL,
    layer = "IGNBaseTodo",
    format = "image/jpeg",
    attribution = "CC BY 4.0 scne.es · Instituto Geográfico Nacional"
)

internal val IGN_PNOA_SOURCE: OnlineTileSourceBase = createIgnWmtsTileSource(
    name = "IGNPnoaSatelite",
    baseUrl = IGN_PNOA_WMTS_URL,
    layer = "OI.OrthoimageCoverage",
    format = "image/jpeg",
    attribution = "CC BY 4.0 scne.es · PNOA / IGN España"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapaScreen(
    state: MainUiState,
    onSyncGeo: () -> Unit,
    onSelectCentro: (CentroEntity?) -> Unit,
    onOpenColegioHistory: (String) -> Unit,
    onConsumeMapFocus: () -> Unit,
    modifier: Modifier = Modifier
) {
    var mapFilter by remember { mutableStateOf(MapFilterState()) }
    var baseLayer by remember { mutableStateOf(MapBaseLayer.ESRI_STREET) }
    var showBarriosOverlay by remember { mutableStateOf(true) }
    var showPendingList by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showLayersSheet by remember { mutableStateOf(false) }
    var selectedPinCodigo by remember { mutableStateOf<String?>(null) }

    val urbanBarriosPolygons = remember(state.barriosPolygons) {
        state.barriosPolygons.filter { ValenciaGeoCatalog.isUrbanBarrio(it.nombre, it.distrito) }
    }

    val availableBarrios = remember(state.centros, urbanBarriosPolygons) {
        ValenciaGeoCatalog.mergeAvailableBarrios(
            fromCentros = state.centros
                .filter { ValenciaGeoCatalog.isValenciaCiudadCenter(it.localidad, it.pedania, it.barrioValencia) }
                .mapNotNull { it.barrioValencia?.takeIf { b -> b.isNotBlank() } },
            fromPolygons = urbanBarriosPolygons.map { it.nombre }
        )
    }

    val availablePueblos = remember(state.scopedPlazas) {
        state.scopedPlazas
            .mapNotNull { item ->
                val loc = (item.centro?.localidad?.ifBlank { item.plaza.localidad } ?: item.plaza.localidad).trim()
                if (loc.isBlank() || ValenciaGeoCatalog.isValenciaCiudadCenter(loc, item.centro?.pedania ?: item.plaza.pedania, item.centro?.barrioValencia)) {
                    null
                } else {
                    loc
                }
            }
            .distinctBy { ValenciaGeoCatalog.normalizeKey(it) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { ValenciaGeoCatalog.normalizeKey(it) })
    }

    val barrioCounts = remember(state.scopedPlazas) {
        val counts = mutableMapOf<String, Int>()
        state.scopedPlazas.forEach { item ->
            val loc = item.centro?.localidad ?: item.plaza.localidad
            val ped = item.centro?.pedania ?: item.plaza.pedania
            val barrio = item.centro?.barrioValencia ?: return@forEach
            if (!ValenciaGeoCatalog.isValenciaCiudadCenter(loc, ped, barrio)) return@forEach
            if (!ValenciaGeoCatalog.isUrbanBarrio(barrio, item.centro.distritoValencia.orEmpty())) return@forEach
            val key = ValenciaGeoCatalog.canonicalBarrioKey(barrio)
            counts[key] = (counts[key] ?: 0) + 1
        }
        counts.toMap()
    }

    val puebloCounts = remember(state.scopedPlazas) {
        val counts = mutableMapOf<String, Int>()
        state.scopedPlazas.forEach { item ->
            val loc = (item.centro?.localidad?.ifBlank { item.plaza.localidad } ?: item.plaza.localidad).trim()
            if (loc.isBlank() || ValenciaGeoCatalog.isValenciaCiudadCenter(loc, item.centro?.pedania ?: item.plaza.pedania, item.centro?.barrioValencia)) {
                return@forEach
            }
            val key = ValenciaGeoCatalog.normalizeKey(loc)
            counts[key] = (counts[key] ?: 0) + 1
        }
        counts.toMap()
    }

    val matchingPlazasByCentro = remember(state.scopedPlazas, mapFilter) {
        val q = mapFilter.query.trim().lowercase(Locale.ROOT)
        val selectedPuebloKeys = mapFilter.localidades.map { ValenciaGeoCatalog.normalizeKey(it) }.toSet()
        state.scopedPlazas.filter { item ->
            val p = item.plaza
            val c = item.centro
            val effLoc = c?.localidad?.ifBlank { p.localidad } ?: p.localidad
            val effPed = c?.pedania?.ifBlank { p.pedania } ?: p.pedania
            val cityOk = mapFilter.cities.isEmpty() || mapFilter.cities.any { city ->
                ValenciaGeoCatalog.matchesCity(c, p.provincia, p.centroCodigo, city, effLoc, effPed)
            }
            val specOk = mapFilter.specialties.isEmpty() || p.especialidadGrupo in mapFilter.specialties
            val tipoOk = mapFilter.tipos.isEmpty() || p.tipoPlaza in mapFilter.tipos
            val sustOk = !mapFilter.onlySustituciones || p.esSustitucionConfirmada || p.tipoPlaza != PlazaTypes.VACANTE
            val itOk = !mapFilter.onlyItinerante || p.itinerante
            val reqOk = !mapFilter.onlySinReqLing || p.reqLing.isBlank()
            val barrioOk = mapFilter.barrios.isEmpty() || (
                ValenciaGeoCatalog.isValenciaCiudadCenter(effLoc, effPed, c?.barrioValencia) &&
                    ValenciaGeoCatalog.barrioMatches(c?.barrioValencia, mapFilter.barrios)
                )
            val puebloOk = selectedPuebloKeys.isEmpty() || (
                !ValenciaGeoCatalog.isValenciaCiudadCenter(effLoc, effPed, c?.barrioValencia) &&
                    ValenciaGeoCatalog.normalizeKey(effLoc) in selectedPuebloKeys
                )
            val hoursOk = when (mapFilter.hoursBucket) {
                MapHoursBucket.TODAS -> true
                MapHoursBucket.COMPLETA -> p.horas >= 22.99
                MapHoursBucket.PARCIAL -> p.horas < 22.99
                MapHoursBucket.MENOS_12 -> p.horas < 12.0
                MapHoursBucket.ENTRE_12_18 -> p.horas in 12.0..18.0
                MapHoursBucket.ENTRE_18_22 -> p.horas > 18.0 && p.horas < 22.99
            }
            val queryOk = q.isEmpty() || listOfNotNull(
                p.centroNombre,
                p.centroCodigo,
                p.localidad,
                p.provincia,
                c?.barrioValencia,
                c?.distritoValencia,
                p.observaciones
            ).any { it.lowercase(Locale.ROOT).contains(q) }
            cityOk && specOk && tipoOk && sustOk && itOk && reqOk && barrioOk && puebloOk && hoursOk && queryOk
        }.groupBy { it.plaza.centroCodigo }
    }

    val clusters = remember(state.centros, matchingPlazasByCentro) {
        state.centros.mapNotNull { centro ->
            val lat = centro.latitud ?: return@mapNotNull null
            val lon = centro.longitud ?: return@mapNotNull null
            if (lat == 0.0 && lon == 0.0) return@mapNotNull null
            val plazas = matchingPlazasByCentro[centro.codigo].orEmpty()
            if (plazas.isEmpty()) return@mapNotNull null
            val sortedByDate = plazas.sortedByDescending { it.plaza.fechaAdjudicacion }
            MapSchoolCluster(
                centro = centro,
                plazas = sortedByDate,
                vacantes = plazas.count { it.plaza.tipoPlaza == PlazaTypes.VACANTE },
                sustDet = plazas.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_DETERMINADA },
                sustIndet = plazas.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_INDETERMINADA },
                minHours = plazas.minOfOrNull { it.plaza.horas } ?: 0.0,
                maxHours = plazas.maxOfOrNull { it.plaza.horas } ?: 0.0,
                latestDate = sortedByDate.firstOrNull()?.plaza?.fechaAdjudicacion.orEmpty(),
                latestObs = sortedByDate.firstOrNull { it.plaza.observaciones.isNotBlank() }?.plaza?.observaciones.orEmpty()
            )
        }
    }

    val selectedCluster = remember(clusters, selectedPinCodigo) {
        selectedPinCodigo?.let { code -> clusters.firstOrNull { it.centro.codigo == code } }
    }

    val pending = remember(state.centros) {
        state.centros.filter { it.latitud == null || it.longitud == null }
    }
    val geolocatedTotal = remember(state.centros) {
        state.centros.count { it.latitud != null && it.longitud != null }
    }

    val context = LocalContext.current
    var hasFocusedFromSheet by remember { mutableStateOf(false) }
    val mapView = remember {
        MapView(context).apply {
            setTileSource(ESRI_STREET_SOURCE)
            setMultiTouchControls(true)
            setBuiltInZoomControls(false)
            minZoomLevel = 6.5
            maxZoomLevel = 19.0
            controller.setZoom(VALENCIA_DEFAULT_ZOOM)
            controller.setCenter(VALENCIA_CENTER)
            addOnFirstLayoutListener { _, _, _, _, _ ->
                if (!hasFocusedFromSheet) {
                    controller.setZoom(VALENCIA_DEFAULT_ZOOM)
                    controller.setCenter(VALENCIA_CENTER)
                }
            }
        }
    }

    // Apply requested focus from ColegioHistorySheet
    LaunchedEffect(state.focusCentroOnMap) {
        val target = state.focusCentroOnMap ?: return@LaunchedEffect
        val lat = target.latitud
        val lon = target.longitud
        showPendingList = false
        selectedPinCodigo = target.codigo
        if (lat != null && lon != null) {
            hasFocusedFromSheet = true
            mapView.controller.animateTo(GeoPoint(lat, lon), 15.5, 450L)
        }
        onConsumeMapFocus()
    }

    DisposableEffect(mapView) {
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDetach()
        }
    }

    BackHandler(enabled = showFilterSheet || showLayersSheet || showPendingList || selectedPinCodigo != null) {
        when {
            showFilterSheet -> showFilterSheet = false
            showLayersSheet -> showLayersSheet = false
            selectedPinCodigo != null -> selectedPinCodigo = null
            showPendingList -> showPendingList = false
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (showPendingList) {
            Column(modifier = Modifier.fillMaxSize()) {
                Spacer(modifier = Modifier.height(126.dp))
                if (pending.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Todos los colegios tienen coordenadas asignadas.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(pending, key = { it.codigo }) { c ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectCentro(c) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.EditLocationAlt,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            c.nombre.ifBlank { c.codigo },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            "${c.codigo} · ${c.localidad} (${c.provincia})",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    StatusPill(label = "Ubicar", color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val density = context.resources.displayMetrics.density
            AndroidView(
                factory = { mapView },
                update = { mv ->
                    val desiredSource = when (baseLayer) {
                        MapBaseLayer.ESRI_STREET -> ESRI_STREET_SOURCE
                        MapBaseLayer.ESRI_TOPO -> ESRI_TOPO_SOURCE
                        MapBaseLayer.IGN_TODO -> IGN_TODO_SOURCE
                        MapBaseLayer.OSM_STANDARD -> TileSourceFactory.MAPNIK
                        MapBaseLayer.PNOA_SATELITE -> IGN_PNOA_SOURCE
                    }
                    if (mv.tileProvider.tileSource.name() != desiredSource.name()) {
                        mv.setTileSource(desiredSource)
                    }

                    mv.overlays.clear()

                    // 1. Optional València urban neighborhoods polygons (no pedanías/pueblos)
                    if (showBarriosOverlay && urbanBarriosPolygons.isNotEmpty()) {
                        urbanBarriosPolygons.forEach { barrio ->
                            val canonicalName = ValenciaGeoCatalog.canonicalUrbanBarrioLabel(barrio.nombre) ?: barrio.nombre
                            val isSelected = ValenciaGeoCatalog.isBarrioSelected(canonicalName, mapFilter.barrios)
                            barrio.rings.forEach { ring ->
                                if (ring.size < 3) return@forEach
                                val poly = Polygon(mv).apply {
                                    points = ring.map { (lon, lat) -> GeoPoint(lat, lon) }
                                    title = "$canonicalName (${barrio.distrito})"
                                    fillPaint.color = if (isSelected) {
                                        android.graphics.Color.argb(65, 13, 88, 107)
                                    } else {
                                        android.graphics.Color.argb(20, 31, 122, 115)
                                    }
                                    outlinePaint.color = if (isSelected) {
                                        android.graphics.Color.argb(210, 13, 88, 107)
                                    } else {
                                        android.graphics.Color.argb(110, 31, 122, 115)
                                    }
                                    outlinePaint.strokeWidth = if (isSelected) 3.5f else 1.8f
                                    setOnClickListener { _, _, _ ->
                                        val key = ValenciaGeoCatalog.canonicalBarrioKey(canonicalName)
                                        val matched = mapFilter.barrios.firstOrNull {
                                            ValenciaGeoCatalog.canonicalBarrioKey(it) == key
                                        }
                                        val nextBarrios = if (matched != null) {
                                            mapFilter.barrios - matched
                                        } else {
                                            mapFilter.barrios + canonicalName
                                        }
                                        mapFilter = mapFilter.copy(
                                            barrios = nextBarrios,
                                            cities = if (nextBarrios.isNotEmpty() && mapFilter.cities.isNotEmpty() &&
                                                CvCityFilter.VALENCIA_CIUDAD !in mapFilter.cities &&
                                                CvCityFilter.VALENCIA !in mapFilter.cities
                                            ) {
                                                setOf(CvCityFilter.VALENCIA_CIUDAD)
                                            } else {
                                                mapFilter.cities
                                            }
                                        )
                                        true
                                    }
                                }
                                mv.overlays.add(poly)
                            }
                        }
                    }

                    // 2. Custom count-badge school markers
                    clusters.forEach { cluster ->
                        val lat = cluster.centro.latitud ?: return@forEach
                        val lon = cluster.centro.longitud ?: return@forEach
                        val isSelected = cluster.centro.codigo == selectedPinCodigo
                        val marker = Marker(mv).apply {
                            position = GeoPoint(lat, lon)
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            icon = createBadgeDrawable(
                                context = context,
                                count = cluster.total,
                                fillColorInt = cluster.dominantColorInt,
                                selected = isSelected,
                                density = density
                            )
                            title = cluster.centro.nombre.ifBlank { cluster.centro.codigo }
                            setOnMarkerClickListener { _, _ ->
                                selectedPinCodigo = cluster.centro.codigo
                                mv.controller.animateTo(GeoPoint(lat, lon))
                                true
                            }
                        }
                        mv.overlays.add(marker)
                    }

                    mv.invalidate()
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Floating Top Controls (Google Maps style)
        val totalVisiblePlazas = remember(matchingPlazasByCentro) {
            matchingPlazasByCentro.values.sumOf { it.size }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                shadowElevation = 6.dp,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GoogleMapsStylePin(modifier = Modifier.size(24.dp))
                    OutlinedTextField(
                        value = mapFilter.query,
                        onValueChange = { mapFilter = mapFilter.copy(query = it) },
                        placeholder = {
                            Text(
                                "Busca colegio, barrio o pueblo…",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        trailingIcon = {
                            if (mapFilter.query.isNotEmpty()) {
                                IconButton(onClick = { mapFilter = mapFilter.copy(query = "") }) {
                                    Icon(Icons.Outlined.Clear, contentDescription = "Limpiar búsqueda")
                                }
                            }
                        },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("map_search_input")
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = state.preferences.globalSpecialtyScope.shortLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 2.dp)
            ) {
                item {
                    val activeCount = mapFilter.activeSheetCount
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .height(48.dp)
                            .clickable(
                                interactionSource = null,
                                indication = null,
                                onClick = { showFilterSheet = true }
                            )
                            .testTag("map_filter_button")
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            shadowElevation = 3.dp,
                            color = if (activeCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .height(38.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { showFilterSheet = true }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                BadgedBox(
                                    badge = {
                                        if (activeCount > 0) {
                                            Badge { Text("$activeCount") }
                                        }
                                    }
                                ) {
                                    Icon(
                                        Icons.Outlined.FilterList,
                                        contentDescription = "Filtros del mapa",
                                        tint = if (activeCount > 0) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    "Filtros",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (activeCount > 0) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                CvCityFilter.entries.forEach { city ->
                    item(key = "city_${city.name}") {
                        MapFloatingChip(
                            label = city.label,
                            icon = Icons.Outlined.LocationOn,
                            selected = city in mapFilter.cities,
                            onClick = {
                                showPendingList = false
                                mapView.controller.animateTo(
                                    GeoPoint(city.lat, city.lon),
                                    city.defaultZoom,
                                    450L
                                )
                            },
                            modifier = Modifier.testTag("map_city_chip_${city.name.lowercase(Locale.ROOT)}")
                        )
                    }
                }

                item {
                    MapFloatingChip(
                        label = "Toda CV",
                        icon = Icons.Outlined.Public,
                        selected = false,
                        onClick = {
                            showPendingList = false
                            mapView.controller.animateTo(VALENCIA_CENTER, CV_OVERVIEW_ZOOM, 450L)
                        }
                    )
                }

                if (pending.isNotEmpty()) {
                    item {
                        MapFloatingChip(
                            label = "Pend. (${pending.size})",
                            icon = Icons.Outlined.LocationOff,
                            selected = showPendingList,
                            onClick = { showPendingList = !showPendingList }
                        )
                    }
                }
            }

            AnimatedVisibility(visible = state.isSyncingGeo && !state.geoSyncProgress.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    shadowElevation = 4.dp,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = state.geoSyncProgress.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 2
                        )
                    }
                }
            }
        }

        // Upper-right circular Layers button (Google Maps style)
        if (!showPendingList) {
            Surface(
                onClick = { showLayersSheet = true },
                shape = CircleShape,
                shadowElevation = 4.dp,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 132.dp, end = 12.dp)
                    .size(48.dp)
                    .testTag("map_layers_button")
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        Icons.Outlined.Layers,
                        contentDescription = "Capas del mapa",
                        tint = if (showLayersSheet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // Lower-right circular Recenter + rounded-square primary teal Sync buttons (Google Maps style)
        if (!showPendingList && selectedCluster == null) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    onClick = {
                        mapView.controller.animateTo(VALENCIA_CENTER, VALENCIA_DEFAULT_ZOOM, 450L)
                    },
                    shape = CircleShape,
                    shadowElevation = 4.dp,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("map_recenter_button")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            Icons.Outlined.MyLocation,
                            contentDescription = "Centrar en València",
                            tint = Color(0xFF1A73E8),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Surface(
                    onClick = { if (!state.isSyncingGeo) onSyncGeo() },
                    shape = RoundedCornerShape(16.dp),
                    shadowElevation = 5.dp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(52.dp)
                        .testTag("sync_geo_button")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        if (state.isSyncingGeo) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.4.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(
                                Icons.Outlined.Sync,
                                contentDescription = "Sincronizar colegios y barrios",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }
        }

        // Bottom Summary Sheet or Selected School Preview Card
        if (!showPendingList) {
            if (selectedCluster != null) {
                MapSchoolPreviewCard(
                    cluster = selectedCluster,
                    onClose = { selectedPinCodigo = null },
                    onOpenHistory = { onOpenColegioHistory(selectedCluster.centro.codigo) },
                    onOpenGoogleMaps = {
                        val c = selectedCluster.centro
                        ValenciaGeoCatalog.openSchoolInGoogleMaps(
                            context = context,
                            nombre = c.nombre,
                            localidad = c.localidad,
                            provincia = c.provincia,
                            codigo = c.codigo
                        )
                    },
                    onOpenGoogleSearch = {
                        val c = selectedCluster.centro
                        ValenciaGeoCatalog.openSchoolInGoogleBrowser(
                            context = context,
                            nombre = c.nombre,
                            localidad = c.localidad,
                            provincia = c.provincia,
                            codigo = c.codigo
                        )
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(12.dp)
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    shadowElevation = 10.dp,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .width(36.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.outlineVariant)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${clusters.size} de $geolocatedTotal colegios · $totalVisiblePlazas plazas",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = state.preferences.globalSpecialtyScope.shortLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(bottom = 2.dp)
                        ) {
                            LegendSwatch(color = BadgeVacante, label = "Vacante")
                            LegendSwatch(color = BadgeSustitucion, label = "Sust. det.")
                            LegendSwatch(color = COLOR_PLUM_COMPOSE, label = "Sust. indet.")
                        }
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        MapFilterSheet(
            filter = mapFilter,
            availableBarrios = availableBarrios,
            barrioCounts = barrioCounts,
            availablePueblos = availablePueblos,
            puebloCounts = puebloCounts,
            onChange = { mapFilter = it },
            onReset = { mapFilter = MapFilterState(query = mapFilter.query) },
            onApply = {
                showFilterSheet = false
                showPendingList = false
                when {
                    mapFilter.barrios.isNotEmpty() -> {
                        mapView.controller.animateTo(VALENCIA_CENTER, VALENCIA_DEFAULT_ZOOM, 450L)
                    }
                    mapFilter.cities.size == 1 -> {
                        val city = mapFilter.cities.first()
                        mapView.controller.animateTo(
                            GeoPoint(city.lat, city.lon),
                            city.defaultZoom,
                            450L
                        )
                    }
                }
            },
            onDismiss = { showFilterSheet = false }
        )
    }

    if (showLayersSheet) {
        MapLayersSheet(
            baseLayer = baseLayer,
            showBarriosOverlay = showBarriosOverlay,
            onlySustituciones = mapFilter.onlySustituciones,
            hasBarriosData = urbanBarriosPolygons.isNotEmpty(),
            onSelectBaseLayer = { baseLayer = it },
            onToggleBarrios = { showBarriosOverlay = it },
            onToggleOnlySust = { mapFilter = mapFilter.copy(onlySustituciones = it) },
            onSyncGeo = {
                showLayersSheet = false
                onSyncGeo()
            },
            onDismiss = { showLayersSheet = false }
        )
    }
}

@Composable
private fun GoogleMapsStylePin(modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val r = w * 0.38f
        val cy = h * 0.38f
        val pinPath = Path().apply {
            moveTo(cx, h * 0.94f)
            cubicTo(cx - w * 0.14f, h * 0.72f, cx - r, cy + r * 0.85f, cx - r, cy)
            cubicTo(cx - r, cy - r * 1.02f, cx + r, cy - r * 1.02f, cx + r, cy)
            cubicTo(cx + r, cy + r * 0.85f, cx + w * 0.14f, h * 0.72f, cx, h * 0.94f)
            close()
        }
        clipPath(pinPath) {
            drawRect(color = Color(0xFF4285F4), topLeft = Offset(0f, 0f), size = androidx.compose.ui.geometry.Size(w, h))
            drawCircle(color = Color(0xFFEA4335), radius = w * 0.42f, center = Offset(w * 0.25f, h * 0.2f))
            drawCircle(color = Color(0xFFFBBC04), radius = w * 0.38f, center = Offset(w * 0.18f, h * 0.6f))
            drawCircle(color = Color(0xFF34A853), radius = w * 0.42f, center = Offset(w * 0.6f, h * 0.8f))
        }
        drawCircle(color = Color.White, radius = w * 0.16f, center = Offset(cx, cy))
    }
}

@Composable
private fun MapFloatingChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(48.dp)
            .clickable(interactionSource = null, indication = null, onClick = onClick)
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            shadowElevation = 3.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .height(38.dp)
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onClick)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    icon,
                    contentDescription = label,
                    tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun LegendSwatch(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MapSchoolPreviewCard(
    cluster: MapSchoolCluster,
    onClose: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenGoogleMaps: () -> Unit,
    onOpenGoogleSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = cluster.centro
    val hoursText = if (cluster.minHours == cluster.maxHours) {
        "${formatHours(cluster.maxHours)} h/sem"
    } else {
        "${formatHours(cluster.minHours)}–${formatHours(cluster.maxHours)} h"
    }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = c.nombre.ifBlank { c.codigo },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Outlined.LocationOn,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = buildString {
                                append(c.localidad)
                                if (!c.barrioValencia.isNullOrBlank()) append(" · ").append(c.barrioValencia)
                                if (cluster.latestDate.isNotBlank()) append(" · ").append(MadridTime.formatDisplayDate(cluster.latestDate))
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Outlined.Close, contentDescription = "Cerrar tarjeta")
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(label = "${cluster.total} plaza(s)", color = MaterialTheme.colorScheme.primary)
                if (cluster.vacantes > 0) StatusPill(label = "${cluster.vacantes} vac.", color = BadgeVacante)
                if (cluster.sustDet > 0) StatusPill(label = "${cluster.sustDet} sust. det.", color = BadgeSustitucion)
                if (cluster.sustIndet > 0) StatusPill(label = "${cluster.sustIndet} sust. indet.", color = COLOR_PLUM_COMPOSE)
                StatusPill(label = hoursText, color = MaterialTheme.colorScheme.tertiary)
            }

            if (cluster.latestObs.isNotBlank()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        Icons.Outlined.Notes,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = cluster.latestObs,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Button(
                onClick = onOpenHistory,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("map_preview_history_button")
            ) {
                Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Ver historial")
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenGoogleMaps,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("map_preview_google_maps_button")
                ) {
                    Icon(Icons.Outlined.Directions, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Google Maps", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onOpenGoogleSearch,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("map_preview_google_search_button")
                ) {
                    Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Ver en Google", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MapFilterSheet(
    filter: MapFilterState,
    availableBarrios: List<String>,
    barrioCounts: Map<String, Int>,
    availablePueblos: List<String>,
    puebloCounts: Map<String, Int>,
    onChange: (MapFilterState) -> Unit,
    onReset: () -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit
) {
    var barrioQuery by remember { mutableStateOf("") }
    var puebloQuery by remember { mutableStateOf("") }
    val filteredBarrios = remember(availableBarrios, barrioQuery, filter.barrios, barrioCounts) {
        val normQuery = ValenciaGeoCatalog.normalizeKey(barrioQuery)
        val matching = if (normQuery.isEmpty()) {
            availableBarrios
        } else {
            availableBarrios.filter {
                ValenciaGeoCatalog.normalizeKey(it).contains(normQuery) ||
                    ValenciaGeoCatalog.canonicalBarrioKey(it).contains(normQuery)
            }
        }
        val selectedKeys = filter.barrios.map { ValenciaGeoCatalog.canonicalBarrioKey(it) }.toSet()
        matching.sortedWith(
            compareByDescending<String> { ValenciaGeoCatalog.canonicalBarrioKey(it) in selectedKeys }
                .thenByDescending { barrioCounts[ValenciaGeoCatalog.canonicalBarrioKey(it)] ?: 0 }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { ValenciaGeoCatalog.normalizeKey(it) }
        )
    }
    val filteredPueblos = remember(availablePueblos, puebloQuery, filter.localidades, puebloCounts) {
        val normQuery = ValenciaGeoCatalog.normalizeKey(puebloQuery)
        val matching = if (normQuery.isEmpty()) {
            availablePueblos
        } else {
            availablePueblos.filter { ValenciaGeoCatalog.normalizeKey(it).contains(normQuery) }
        }
        val selectedKeys = filter.localidades.map { ValenciaGeoCatalog.normalizeKey(it) }.toSet()
        matching.sortedWith(
            compareByDescending<String> { ValenciaGeoCatalog.normalizeKey(it) in selectedKeys }
                .thenByDescending { puebloCounts[ValenciaGeoCatalog.normalizeKey(it)] ?: 0 }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { ValenciaGeoCatalog.normalizeKey(it) }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Filtros del mapa", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                TextButton(onClick = onReset) { Text("Limpiar") }
            }

            Text("Provincia o València ciudad", style = MaterialTheme.typography.titleSmall)
            Text(
                "«València ciudad» muestra solo centros del casco urbano (sin pueblos de la provincia ni pedanías).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CvCityFilter.entries.forEach { city ->
                    val sel = city in filter.cities
                    FilterChip(
                        selected = sel,
                        onClick = {
                            val nextCities = if (sel) filter.cities - city else filter.cities + city
                            val allowsValenciaBarrios = nextCities.isEmpty() ||
                                CvCityFilter.VALENCIA_CIUDAD in nextCities ||
                                CvCityFilter.VALENCIA in nextCities
                            val nextBarrios = if (!allowsValenciaBarrios) emptySet() else filter.barrios
                            onChange(filter.copy(cities = nextCities, barrios = nextBarrios))
                        },
                        label = { Text(city.label) },
                        modifier = Modifier.testTag("filter_city_${city.name.lowercase(Locale.ROOT)}")
                    )
                }
            }

            Text("Especialidad (Maestros)", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpecialtyGroup.entries.forEach { g ->
                    val sel = g.name in filter.specialties
                    FilterChip(
                        selected = sel,
                        onClick = {
                            onChange(
                                filter.copy(
                                    specialties = if (sel) filter.specialties - g.name else filter.specialties + g.name
                                )
                            )
                        },
                        label = { Text(g.shortLabel) }
                    )
                }
            }

            Text("Tipo de plaza", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlazaTypes.CANONICAL_ORDER.forEach { tipo ->
                    val sel = tipo in filter.tipos
                    FilterChip(
                        selected = sel,
                        onClick = {
                            onChange(
                                filter.copy(
                                    tipos = if (sel) filter.tipos - tipo else filter.tipos + tipo
                                )
                            )
                        },
                        label = { Text(tipo) }
                    )
                }
            }

            Text("Jornada / horas semanales", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MapHoursBucket.entries.forEach { bucket ->
                    FilterChip(
                        selected = filter.hoursBucket == bucket,
                        onClick = { onChange(filter.copy(hoursBucket = bucket)) },
                        label = { Text(bucket.label) }
                    )
                }
            }

            Text("Condiciones", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = filter.onlyItinerante,
                    onClick = { onChange(filter.copy(onlyItinerante = !filter.onlyItinerante)) },
                    label = { Text("Solo itinerantes") }
                )
                FilterChip(
                    selected = filter.onlySinReqLing,
                    onClick = { onChange(filter.copy(onlySinReqLing = !filter.onlySinReqLing)) },
                    label = { Text("Sin req. lingüístico") }
                )
            }

            if (availableBarrios.isNotEmpty()) {
                val selectedBarrioKeys = filter.barrios.map { ValenciaGeoCatalog.canonicalBarrioKey(it) }.toSet()
                val selectedAvailableCount = availableBarrios.count {
                    ValenciaGeoCatalog.canonicalBarrioKey(it) in selectedBarrioKeys
                }
                val allBarriosSelected = selectedAvailableCount == availableBarrios.size
                val toggleAllBarriosState = when {
                    selectedAvailableCount == 0 -> ToggleableState.Off
                    allBarriosSelected -> ToggleableState.On
                    else -> ToggleableState.Indeterminate
                }
                val onToggleAllBarrios = {
                    val nextBarrios = if (allBarriosSelected) emptySet() else availableBarrios.toSet()
                    val nextCities = if (nextBarrios.isNotEmpty() && filter.cities.isNotEmpty() &&
                        CvCityFilter.VALENCIA_CIUDAD !in filter.cities &&
                        CvCityFilter.VALENCIA !in filter.cities
                    ) {
                        setOf(CvCityFilter.VALENCIA_CIUDAD)
                    } else {
                        filter.cities
                    }
                    onChange(filter.copy(cities = nextCities, barrios = nextBarrios))
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = buildString {
                                append("Barrios de València ciudad (${availableBarrios.size})")
                                if (selectedAvailableCount > 0) append(" · $selectedAvailableCount sel.")
                            },
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Solo casco urbano · sin pueblos ni pedanías",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (filter.barrios.isNotEmpty()) {
                        TextButton(
                            onClick = { onChange(filter.copy(barrios = emptySet())) },
                            modifier = Modifier.testTag("map_barrios_clear_all")
                        ) {
                            Text("Desmarcar todos")
                        }
                    }
                }
                Surface(
                    onClick = onToggleAllBarrios,
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("map_barrios_toggle_all")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TriStateCheckbox(
                            state = toggleAllBarriosState,
                            onClick = onToggleAllBarrios
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (allBarriosSelected) "Desmarcar todos los barrios" else "Marcar todos los barrios (${availableBarrios.size})",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (selectedAvailableCount == 0) "Todos visibles" else "$selectedAvailableCount/${availableBarrios.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                OutlinedTextField(
                    value = barrioQuery,
                    onValueChange = { barrioQuery = it },
                    placeholder = { Text("Buscar barrio (ej. Russafa, Benimaclet…)") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (barrioQuery.isNotEmpty()) {
                            IconButton(onClick = { barrioQuery = "" }) {
                                Icon(Icons.Outlined.Clear, contentDescription = "Limpiar búsqueda de barrio")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("filter_barrio_search")
                )
                if (filteredBarrios.isEmpty()) {
                    Text(
                        text = "No hay barrios que coincidan con «$barrioQuery».",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        filteredBarrios.forEach { barrio ->
                            val key = ValenciaGeoCatalog.canonicalBarrioKey(barrio)
                            val count = barrioCounts[key] ?: 0
                            val sel = ValenciaGeoCatalog.isBarrioSelected(barrio, filter.barrios)
                            FilterChip(
                                selected = sel,
                                onClick = {
                                    val nextBarrios = if (sel) {
                                        filter.barrios.filterNot {
                                            ValenciaGeoCatalog.canonicalBarrioKey(it) == key
                                        }.toSet()
                                    } else {
                                        filter.barrios + barrio
                                    }
                                    val nextCities = if (nextBarrios.isNotEmpty() && filter.cities.isNotEmpty() &&
                                        CvCityFilter.VALENCIA_CIUDAD !in filter.cities &&
                                        CvCityFilter.VALENCIA !in filter.cities
                                    ) {
                                        setOf(CvCityFilter.VALENCIA_CIUDAD)
                                    } else {
                                        filter.cities
                                    }
                                    onChange(filter.copy(cities = nextCities, barrios = nextBarrios))
                                },
                                label = { Text(if (count > 0) "$barrio ($count)" else barrio) }
                            )
                        }
                    }
                }
            }

            if (availablePueblos.isNotEmpty()) {
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = buildString {
                                append("Pueblos y municipios (${availablePueblos.size})")
                                if (filter.localidades.isNotEmpty()) append(" · ${filter.localidades.size} sel.")
                            },
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Separados de los barrios de València ciudad",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (filter.localidades.isNotEmpty()) {
                        TextButton(onClick = { onChange(filter.copy(localidades = emptySet())) }) {
                            Text("Quitar")
                        }
                    }
                }
                OutlinedTextField(
                    value = puebloQuery,
                    onValueChange = { puebloQuery = it },
                    placeholder = { Text("Buscar pueblo (ej. Torrent, Mislata, Cox…)") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (puebloQuery.isNotEmpty()) {
                            IconButton(onClick = { puebloQuery = "" }) {
                                Icon(Icons.Outlined.Clear, contentDescription = "Limpiar búsqueda de pueblo")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("filter_pueblo_search")
                )
                if (filteredPueblos.isEmpty()) {
                    Text(
                        text = "No hay pueblos que coincidan con «$puebloQuery».",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        filteredPueblos.take(40).forEach { pueblo ->
                            val key = ValenciaGeoCatalog.normalizeKey(pueblo)
                            val count = puebloCounts[key] ?: 0
                            val sel = filter.localidades.any { ValenciaGeoCatalog.normalizeKey(it) == key }
                            FilterChip(
                                selected = sel,
                                onClick = {
                                    val next = if (sel) {
                                        filter.localidades.filterNot {
                                            ValenciaGeoCatalog.normalizeKey(it) == key
                                        }.toSet()
                                    } else {
                                        filter.localidades + pueblo
                                    }
                                    onChange(filter.copy(localidades = next))
                                },
                                label = { Text(if (count > 0) "$pueblo ($count)" else pueblo) }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = onApply,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("map_filter_apply_button")
            ) {
                Text("Aplicar al mapa")
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MapLayersSheet(
    baseLayer: MapBaseLayer,
    showBarriosOverlay: Boolean,
    onlySustituciones: Boolean,
    hasBarriosData: Boolean,
    onSelectBaseLayer: (MapBaseLayer) -> Unit,
    onToggleBarrios: (Boolean) -> Unit,
    onToggleOnlySust: (Boolean) -> Unit,
    onSyncGeo: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Capas del mapa", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

            Text("Mapa base", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MapBaseLayer.entries.forEach { layer ->
                    FilterChip(
                        selected = baseLayer == layer,
                        onClick = { onSelectBaseLayer(layer) },
                        label = { Text(layer.label) }
                    )
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Barrios de València", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        if (hasBarriosData) "Muestra los 70 barrios urbanos oficiales de València ciudad (sin pueblos ni pedanías)."
                        else "Pulsa «Sincronizar» para descargar los límites de barrios.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = showBarriosOverlay, onCheckedChange = onToggleBarrios)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Solo sustituciones", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        "Oculta vacantes y muestra determinadas e indeterminadas.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = onlySustituciones, onCheckedChange = onToggleOnlySust)
            }

            HorizontalDivider()
            Text("Leyenda por tipo predominante", style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                LegendSwatch(color = BadgeVacante, label = "Vacante")
                LegendSwatch(color = BadgeSustitucion, label = "Sust. determinada")
                LegendSwatch(color = COLOR_PLUM_COMPOSE, label = "Sust. indeterminada")
            }

            OutlinedButton(
                onClick = onSyncGeo,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Actualizar colegios y barrios")
            }
            Text(
                text = "Mapas gratuitos sin clave API: © Esri, © OpenStreetMap contributors e IGN España / PNOA (CC BY 4.0 scne.es).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

private fun createBadgeDrawable(
    context: android.content.Context,
    count: Int,
    fillColorInt: Int,
    selected: Boolean,
    density: Float
): BitmapDrawable {
    val sizeDp = if (selected) 36f else 28f
    val px = (sizeDp * density).toInt().coerceAtLeast(28)
    val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val center = px / 2f
    val strokeWidth = (if (selected) 3.2f else 2.2f) * density

    // Soft outer halo for contrast on any map tile
    val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(if (selected) 90 else 55, 0, 0, 0)
        style = Paint.Style.FILL
    }
    canvas.drawCircle(center, center + 1f * density, center - 0.5f * density, haloPaint)

    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fillColorInt
        style = Paint.Style.FILL
    }
    canvas.drawCircle(center, center, center - strokeWidth * 0.9f, fillPaint)

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.STROKE
        this.strokeWidth = strokeWidth
    }
    canvas.drawCircle(center, center, center - strokeWidth * 0.9f, borderPaint)

    val label = if (count > 99) "99+" else count.toString()
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textSize = (if (label.length >= 3) 9.5f else if (selected) 13f else 11.5f) * density
    }
    val textY = center - (textPaint.descent() + textPaint.ascent()) / 2f
    canvas.drawText(label, center, textY, textPaint)

    return BitmapDrawable(context.resources, bitmap)
}

private fun formatHours(hours: Double): String =
    String.format(Locale.forLanguageTag("es-ES"), "%.1f", hours).removeSuffix(",0")
