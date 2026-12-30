package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.backup.BackupManager
import com.example.data.backup.BackupValidationResult
import com.example.data.db.AppDatabase
import com.example.data.db.CentroEntity
import com.example.data.db.ConvocatoriaEntity
import com.example.data.db.PlazaConCentro
import com.example.data.db.PlazaEntity
import com.example.data.model.JornadaFilter
import com.example.data.model.PlazaFilter
import com.example.data.model.PlazaSortOrder
import com.example.data.model.SpecialtyGroup
import com.example.data.notifications.NotificationHelper
import com.example.data.pdf.PlazaFilterEngine
import com.example.data.pdf.StatsCalculator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FilterStatsAndBackupTest {

    private lateinit var context: android.content.Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        AppDatabase.seedDefaultsIfEmpty(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun sampleItems(): List<PlazaConCentro> {
        val cVal = CentroEntity(
            codigo = "46023900", nombre = "CEIP MARE NOSTRUM", localidad = "VALÈNCIA",
            provincia = "València", latitud = 39.4725, longitud = -0.3312,
            barrioValencia = "El Cabanyal", distritoValencia = "Poblats Marítims"
        )
        val cAlc = CentroEntity(
            codigo = "03012025", nombre = "CEIP VIRGEN DE LAS VIRTUDES", localidad = "COX",
            provincia = "Alacant", latitud = 38.1389, longitud = -0.8851
        )
        val p1 = PlazaEntity(
            id = 1, convocatoriaId = 1, dedupKey = "k1",
            especialidadGrupo = SpecialtyGroup.INFANTIL.name, especialidadCodigo = "120",
            especialidadNombre = "EDUCACIÓN INFANTIL", cuerpo = "MAESTROS",
            provincia = "València", localidad = "VALÈNCIA",
            centroCodigo = "46023900", centroNombre = "CEIP MARE NOSTRUM", lloc = "786437",
            horasRaw = "", horas = 23.0, horasInferidaCompleta = true,
            reqLing = "ING-B2.", itinerante = false,
            tipoPlaza = "VACANTE", esSustitucionConfirmada = false,
            pdfPage = 2, pdfRowNumber = 6, fechaAdjudicacion = "2026-12-15"
        )
        val p2 = PlazaEntity(
            id = 2, convocatoriaId = 1, dedupKey = "k2",
            especialidadGrupo = SpecialtyGroup.PRIMARIA.name, especialidadCodigo = "128",
            especialidadNombre = "EDUCACIÓN PRIMARIA", cuerpo = "MAESTROS",
            provincia = "Alacant", localidad = "COX",
            centroCodigo = "03012025", centroNombre = "CEIP VIRGEN DE LAS VIRTUDES", lloc = "999001",
            horasRaw = "11,5", horas = 11.5, horasInferidaCompleta = false,
            reqLing = "", itinerante = true,
            tipoPlaza = "SUSTITUCIÓN INDETERMINADA", esSustitucionConfirmada = true,
            pdfPage = 9, pdfRowNumber = 42, fechaAdjudicacion = "2026-12-15"
        )
        return listOf(PlazaConCentro(p1, cVal), PlazaConCentro(p2, cAlc))
    }

    @Test
    fun filterEngineAppliesCombinedCriteria() {
        val items = sampleItems()

        assertEquals(1, PlazaFilterEngine.filterAndSort(items, PlazaFilter(jornada = JornadaFilter.COMPLETA)).size)
        assertEquals(1, PlazaFilterEngine.filterAndSort(items, PlazaFilter(jornada = JornadaFilter.PARCIAL, itinerante = true)).size)
        assertEquals(1, PlazaFilterEngine.filterAndSort(items, PlazaFilter(barriosValencia = setOf("El Cabanyal"))).size)
        assertEquals("128", PlazaFilterEngine.filterAndSort(items, PlazaFilter(soloSinReqLing = true, sortOrder = PlazaSortOrder.HORAS_ASC))[0].plaza.especialidadCodigo)
    }

    @Test
    fun statsCalculatorSeparatesVacantesAndSustituciones() {
        val summary = StatsCalculator.calculate(sampleItems())
        assertEquals(2, summary.totalPlazasOfertadas)
        assertEquals(1, summary.totalVacantes)
        assertEquals(1, summary.totalSustitucionesConfirmadas)
        assertEquals(0, summary.totalSustitucionesDeterminadas)
        assertEquals(1, summary.totalSustitucionesIndeterminadas)
        assertEquals(1, summary.jornadaCompletaCount)
        assertEquals(1, summary.jornadaParcialCount)
        assertEquals(2, summary.centrosDistintos)
    }

    @Test
    fun restrictsAndPurgesNonAllowedSpecialties() = runBlocking {
        val allowed = setOf("120", "121", "128", "153", "156")
        val initial = com.example.data.db.SpecialtyDefaults.initialEquivalences().map { it.codigo }.toSet()
        assertEquals(allowed, initial)
        assertEquals(
            com.example.data.model.GlobalSpecialtyScope.PRIMARIA,
            com.example.data.model.AppPreferences().globalSpecialtyScope
        )

        val convId = db.convocatoriaDao().insert(
            ConvocatoriaEntity(
                fechaAdjudicacion = "2026-12-15",
                fechaDocumento = "2026-12-14",
                titulo = "Purge Test",
                pdfUrl = "https://ceice.gva.es/documents/1/2/test.pdf",
                pdfSha256 = "purge_sha",
                pdfLocalPath = "/tmp/purge.pdf",
                pdfFileSize = 10L,
                pdfPageCount = 1,
                source = "TEST",
                detectedAtMillis = 1L,
                processedAtMillis = 1L,
                estado = "PROCESADO",
                totalRowsInPdf = 2,
                matchingRowsExtracted = 2
            )
        )
        db.especialidadDao().upsertAll(
            listOf(
                com.example.data.db.EspecialidadEquivalenciaEntity(
                    codigo = "211", nombreOficial = "INGLÉS (SECUNDARIA)",
                    cuerpoEsperado = "SECUNDARIA", grupo = "INGLES", enabled = true, nota = ""
                ),
                com.example.data.db.EspecialidadEquivalenciaEntity(
                    codigo = "292", nombreOficial = "FPA COMUNICACIÓN",
                    cuerpoEsperado = "SECUNDARIA", grupo = "FPA", enabled = true, nota = ""
                )
            )
        )
        db.plazaDao().insertAll(
            listOf(
                sampleItems()[0].plaza.copy(id = 0, convocatoriaId = convId, dedupKey = "keep_120", especialidadCodigo = "120"),
                sampleItems()[1].plaza.copy(id = 0, convocatoriaId = convId, dedupKey = "drop_211", especialidadCodigo = "211")
            )
        )

        AppDatabase.seedDefaultsIfEmpty(db)

        assertEquals(allowed, db.especialidadDao().getAll().map { it.codigo }.toSet())
        val remainingPlazas = db.plazaDao().getAll()
        assertEquals(1, remainingPlazas.size)
        assertEquals("120", remainingPlazas[0].especialidadCodigo)
    }

    @Test
    fun backupRoundTripValidationAndCsvExport() = runBlocking {
        val convId = db.convocatoriaDao().insert(
            ConvocatoriaEntity(
                fechaAdjudicacion = "2026-12-15",
                fechaDocumento = "2026-12-14",
                titulo = "Test Conv",
                pdfUrl = "https://ceice.gva.es/documents/1/2/261215_pue_prov.pdf",
                pdfSha256 = "abc123",
                pdfLocalPath = "/tmp/test.pdf",
                pdfFileSize = 100L,
                pdfPageCount = 32,
                source = "TEST",
                detectedAtMillis = 1000L,
                processedAtMillis = 2000L,
                estado = "PROCESADO",
                totalRowsInPdf = 108,
                matchingRowsExtracted = 2
            )
        )
        val items = sampleItems()
        db.centroDao().upsertAll(items.mapNotNull { it.centro })
        db.plazaDao().insertAll(items.map { it.plaza.copy(id = 0, convocatoriaId = convId) })

        val backupManager = BackupManager(context, db)
        val json = backupManager.exportBackupJson()
        assertTrue(backupManager.validateBackupJson(json) is BackupValidationResult.Valid)
        assertTrue(backupManager.validateBackupJson("{bad json") is BackupValidationResult.Invalid)

        db.plazaDao().deleteAll()
        db.convocatoriaDao().deleteAll()
        assertEquals(0, db.plazaDao().getAll().size)

        val restore = backupManager.restoreFromValidatedJson(json)
        assertTrue(restore.isSuccess)
        assertEquals(2, db.plazaDao().getAll().size)
        assertEquals(1, db.convocatoriaDao().getAll().size)

        val csv = backupManager.exportCsv(items)
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains(";"))
        assertTrue(csv.contains("CEIP MARE NOSTRUM"))
    }

    @Test
    fun notificationHelperDeduplicatesLogEntries() = runBlocking {
        val helper = NotificationHelper(context, db.notificationLogDao())
        helper.notifyNewPlazasIfNotSent(
            convocatoriaId = 1L,
            pdfSha256 = "sha_test_001",
            fechaAdjudicacion = "2026-12-15",
            specialtyCounts = mapOf("PRIMARIA" to 24, "INFANTIL" to 7),
            notifiedSpecialties = setOf("PRIMARIA", "INFANTIL"),
            isUpdateVersion = false
        )
        val second = helper.notifyNewPlazasIfNotSent(
            convocatoriaId = 1L,
            pdfSha256 = "sha_test_001",
            fechaAdjudicacion = "2026-12-15",
            specialtyCounts = mapOf("PRIMARIA" to 24, "INFANTIL" to 7),
            notifiedSpecialties = setOf("PRIMARIA", "INFANTIL"),
            isUpdateVersion = false
        )
        assertFalse(second)
        assertEquals(1, db.notificationLogDao().observeRecent().first().size)
    }

    @Test
    fun automaticCheckNeverUsesPhoneNetwork() = runBlocking {
        val prefs = com.example.data.prefs.PreferencesRepository(context)
        val holidayManager = com.example.data.holidays.HolidayManager(db.festivoDao())
        val scraper = com.example.data.network.GvaScraper()
        val pdfExtractor = com.example.data.pdf.GvaPdfExtractor(context)
        val geoSync = com.example.data.geo.CentrosCatalogSync(context, db.centroDao())
        val notificationHelper = NotificationHelper(context, db.notificationLogDao())
        val backupManager = BackupManager(context, db)
        val repo = com.example.data.AppRepository(
            context = context,
            database = db,
            prefs = prefs,
            holidayManager = holidayManager,
            scraper = scraper,
            pdfExtractor = pdfExtractor,
            geoSync = geoSync,
            notificationHelper = notificationHelper,
            backupManager = backupManager
        )
        val outcome = repo.checkOfficialWebsite(trigger = "WORKMANAGER", bypassSchedule = false)
        assertTrue("Expected Skipped, got $outcome", outcome is com.example.data.SyncCheckOutcome.Skipped)
        val logs = db.checkLogDao().observeRecent().first()
        assertEquals("SOLO_SERVIDOR_EXTERNO", logs.firstOrNull()?.result)
    }
}
