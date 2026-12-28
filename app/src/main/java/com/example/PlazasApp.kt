package com.example

import android.app.Application
import android.content.Context
import com.example.data.AppRepository
import com.example.data.backup.BackupManager
import com.example.data.db.AppDatabase
import com.example.data.geo.CentrosCatalogSync
import com.example.data.holidays.HolidayManager
import com.example.data.network.GvaScraper
import com.example.data.notifications.NotificationHelper
import com.example.data.pdf.GvaPdfExtractor
import com.example.data.prefs.PreferencesRepository
import com.example.monitor.MonitoringScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import java.io.File

class AppContainer(context: Context) {
    val database: AppDatabase = AppDatabase.getInstance(context)
    val prefs: PreferencesRepository = PreferencesRepository(context)
    val holidayManager: HolidayManager = HolidayManager(database.festivoDao())
    val scraper: GvaScraper = GvaScraper(context)
    val pdfExtractor: GvaPdfExtractor = GvaPdfExtractor(context)
    val geoSync: CentrosCatalogSync = CentrosCatalogSync(context, database.centroDao())
    val notificationHelper: NotificationHelper = NotificationHelper(context, database.notificationLogDao())
    val backupManager: BackupManager = BackupManager(context, database)
    val repository: AppRepository = AppRepository(
        context = context,
        database = database,
        prefs = prefs,
        holidayManager = holidayManager,
        scraper = scraper,
        pdfExtractor = pdfExtractor,
        geoSync = geoSync,
        notificationHelper = notificationHelper,
        backupManager = backupManager
    )
}

class PlazasApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Configure osmdroid local offline tile cache strictly inside app storage (no external storage perms!)
        val osmBase = File(cacheDir, "osmdroid").apply { mkdirs() }
        val tilesDir = File(osmBase, "tiles").apply { mkdirs() }
        // Purge stale cached tiles (old CARTO API-key watermarks and removed empty gray layer)
        listOf("CartoPositron", "CartoVoyager", "IGNBaseGris").forEach { oldName ->
            File(tilesDir, oldName).takeIf { it.exists() }?.deleteRecursively()
        }
        Configuration.getInstance().apply {
            userAgentValue = "PlazasDocentesCV/1.0 ($packageName)"
            osmdroidBasePath = osmBase
            osmdroidTileCache = tilesDir
        }

        container = AppContainer(this)
        appScope.launch {
            AppDatabase.seedDefaultsIfEmpty(container.database)
            MonitoringScheduler.syncSchedule(this@PlazasApp)
        }
    }
}
