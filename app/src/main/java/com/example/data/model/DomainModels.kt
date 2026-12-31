package com.example.data.model

enum class SpecialtyGroup(val label: String, val shortLabel: String) {
    PRIMARIA("Educación Primaria", "Primaria"),
    INFANTIL("Educación Infantil", "Infantil"),
    INGLES("Inglés", "Inglés"),
    FPA("Formación de Personas Adultas", "FPA");

    companion object {
        fun fromNameOrDefault(name: String): SpecialtyGroup =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: PRIMARIA
    }
}

enum class GlobalSpecialtyScope(
    val shortLabel: String,
    val fullLabel: String,
    val groupName: String?
) {
    PRIMARIA("Primaria", "Solo Primaria", SpecialtyGroup.PRIMARIA.name),
    INGLES("Inglés", "Solo Inglés", SpecialtyGroup.INGLES.name),
    INFANTIL("Infantil", "Solo Infantil", SpecialtyGroup.INFANTIL.name),
    ADULTOS("FPA", "Solo FPA", SpecialtyGroup.FPA.name),
    TODAS("Todo", "Todo a la vez", null);

    companion object {
        fun fromNameOrDefault(raw: String?): GlobalSpecialtyScope =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PRIMARIA
    }
}

enum class ThemeMode(val label: String) {
    SYSTEM("Sistema"),
    LIGHT("Claro"),
    DARK("Oscuro")
}

enum class PlazaSortOrder(val label: String) {
    FECHA_DESC("Más recientes"),
    FECHA_ASC("Más antiguas"),
    LOCALIDAD_ASC("Localidad A–Z"),
    CENTRO_ASC("Centro A–Z"),
    HORAS_DESC("Más horas"),
    HORAS_ASC("Menos horas")
}

enum class JornadaFilter(val label: String) {
    TODAS("Todas"),
    COMPLETA("Completa (23 h)"),
    PARCIAL("Parcial (<23 h)")
}

enum class DateRangePreset(val label: String) {
    TODAS("Todo"),
    ULTIMA("Última"),
    DIAS_7("7 días"),
    DIAS_30("30 días"),
    MESES_3("3 meses"),
    MESES_12("12 meses"),
    PERSONALIZADO("Fechas")
}

data class ItineranteCentro(
    val codigo: String = "",
    val nombre: String = "",
    val localidad: String = "",
    val horas: String = "",
    val especialidad: String = ""
)

data class PlazaFilter(
    val specialties: Set<String> = emptySet(),
    val provincias: Set<String> = emptySet(),
    val onlyValenciaCiudad: Boolean = false,
    val localidades: Set<String> = emptySet(),
    val barriosValencia: Set<String> = emptySet(),
    val horasMin: Double? = null,
    val horasMax: Double? = null,
    val horasExactas: Double? = null,
    val jornada: JornadaFilter = JornadaFilter.TODAS,
    val datePreset: DateRangePreset = DateRangePreset.TODAS,
    val fechaDesde: String? = null,
    val fechaHasta: String? = null,
    val reqLingFilter: Set<String> = emptySet(),
    val soloSinReqLing: Boolean = false,
    val tiposPlaza: Set<String> = emptySet(),
    val itinerante: Boolean? = null,
    val searchQuery: String = "",
    val sortOrder: PlazaSortOrder = PlazaSortOrder.FECHA_DESC,
    val onlyLatestConvocatoria: Boolean = false,
    val onlyActiveVersion: Boolean = true
) {
    val activeFilterCount: Int
        get() = listOf(
            specialties.isNotEmpty(),
            provincias.isNotEmpty() || onlyValenciaCiudad,
            localidades.isNotEmpty(),
            barriosValencia.isNotEmpty(),
            horasMin != null || horasMax != null || horasExactas != null,
            jornada != JornadaFilter.TODAS,
            datePreset != DateRangePreset.TODAS,
            reqLingFilter.isNotEmpty() || soloSinReqLing,
            tiposPlaza.isNotEmpty(),
            itinerante != null,
            onlyLatestConvocatoria
        ).count { it }
}

data class NamedCount(
    val name: String,
    val subtitle: String = "",
    val count: Int,
    val secondaryCount: Int = 0,
    val key: String = ""
)

data class TimePoint(
    val label: String,
    val isoKey: String,
    val totalOfertadas: Int,
    val vacantes: Int,
    val sustituciones: Int
)

data class HistoricalSummary(
    val totalPlazasOfertadas: Int = 0,
    val totalVacantes: Int = 0,
    val totalSustitucionesConfirmadas: Int = 0,
    val totalSustitucionesDeterminadas: Int = 0,
    val totalSustitucionesIndeterminadas: Int = 0,
    val convocatoriasDistintas: Int = 0,
    val centrosDistintos: Int = 0,
    val localidadesDistintas: Int = 0,
    val jornadaCompletaCount: Int = 0,
    val jornadaParcialCount: Int = 0,
    val topCentrosOfertadas: List<NamedCount> = emptyList(),
    val topCentrosSustituciones: List<NamedCount> = emptyList(),
    val topLocalidades: List<NamedCount> = emptyList(),
    val topBarriosValencia: List<NamedCount> = emptyList(),
    val porEspecialidad: List<NamedCount> = emptyList(),
    val porProvincia: List<NamedCount> = emptyList(),
    val distribucionHoras: List<NamedCount> = emptyList(),
    val evolucionPorConvocatoria: List<TimePoint> = emptyList(),
    val evolucionMensual: List<TimePoint> = emptyList()
)

data class AppPreferences(
    val monitoringEnabled: Boolean = true,
    val checkIntervalMinutes: Int = 30,
    val activeStartHour: Int = 8,
    val activeStartMinute: Int = 0,
    val activeEndHour: Int = 22,
    val activeEndMinute: Int = 0,
    val activeDays: Set<Int> = setOf(java.util.Calendar.MONDAY, java.util.Calendar.WEDNESDAY),
    val wifiOnly: Boolean = false,
    val notifiedSpecialties: Set<String> = SpecialtyGroup.entries.map { it.name }.toSet(),
    val silentMode: Boolean = false,
    val notifyOnNewDocument: Boolean = true,
    val notifyOnResolucion: Boolean = true,
    val notifyOnErrors: Boolean = false,
    val notifyOnUpdatedVersion: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val textScaleLarge: Boolean = false,
    val lastBatteryGuidanceDismissed: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val voiceReplyEnabled: Boolean = true,
    val updateSourceUrl: String = com.example.data.update.AppUpdater.DEFAULT_UPDATE_SOURCE,
    val autoCheckUpdates: Boolean = true,
    val lastUpdateCheckEpochMs: Long = 0L,
    val dismissedUpdateVersion: String = "",
    val lastPublishedDateIso: String = "",
    val useServerFeed: Boolean = true,
    val serverFeedEtag: String = "",
    val globalSpecialtyScope: GlobalSpecialtyScope = GlobalSpecialtyScope.PRIMARIA,
    val showAllHistory: Boolean = false,
    val keepOnlyLatestLocalPdf: Boolean = false,
    val autoFirestoreBackup: Boolean = true
)

data class StorageUsageSummary(
    val localPdfCount: Int = 0,
    val localPdfBytes: Long = 0L,
    val mapCacheBytes: Long = 0L,
    val tempCacheBytes: Long = 0L
) {
    val totalBytes: Long get() = localPdfBytes + mapCacheBytes + tempCacheBytes
}

object PlazaTypes {
    const val VACANTE = "VACANTE"
    const val SUSTITUCION_DETERMINADA = "SUSTITUCIÓN DETERMINADA"
    const val SUSTITUCION_INDETERMINADA = "SUSTITUCIÓN INDETERMINADA"

    val CANONICAL_ORDER = listOf(
        VACANTE,
        SUSTITUCION_DETERMINADA,
        SUSTITUCION_INDETERMINADA
    )
}

enum class MapBaseLayer(val label: String) {
    ESRI_STREET("Estilo calles (Esri)"),
    ESRI_TOPO("Mapa claro (Topo)"),
    IGN_TODO("Calles color (IGN)"),
    OSM_STANDARD("Calles (OSM)"),
    PNOA_SATELITE("Satélite (PNOA)")
}

data class ColegioSummary(
    val codigo: String,
    val nombre: String,
    val localidad: String,
    val pedania: String,
    val provincia: String,
    val barrioValencia: String?,
    val distritoValencia: String?,
    val latitud: Double?,
    val longitud: Double?,
    val geoSource: String,
    val totalOfertadas: Int,
    val vacantes: Int,
    val sustitucionesDeterminadas: Int,
    val sustitucionesIndeterminadas: Int,
    val horasMin: Double,
    val horasMax: Double,
    val ultimaFecha: String,
    val especialidades: Set<String>
)
