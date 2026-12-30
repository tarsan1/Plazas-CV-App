package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.holidays.HolidayDefaults

@Database(
    entities = [
        ConvocatoriaEntity::class,
        PlazaEntity::class,
        CentroEntity::class,
        EspecialidadEquivalenciaEntity::class,
        FestivoEntity::class,
        CheckLogEntity::class,
        NotificationLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun convocatoriaDao(): ConvocatoriaDao
    abstract fun plazaDao(): PlazaDao
    abstract fun centroDao(): CentroDao
    abstract fun especialidadDao(): EspecialidadDao
    abstract fun festivoDao(): FestivoDao
    abstract fun checkLogDao(): CheckLogDao
    abstract fun notificationLogDao(): NotificationLogDao

    companion object {
        private const val DB_NAME = "plazas_docentes_cv.db"

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DB_NAME
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }

        suspend fun seedDefaultsIfEmpty(db: AppDatabase) {
            val allowed = SpecialtyDefaults.ALLOWED_CODES
            // Strictly keep ONLY the requested Maestros specialties (120, 121, 128, 153, 156)
            val existingSpecs = db.especialidadDao().getAll()
            if (existingSpecs.isEmpty()) {
                db.especialidadDao().insertIgnore(SpecialtyDefaults.initialEquivalences())
            } else {
                val hasLegacy = existingSpecs.any { it.codigo !in allowed }
                if (hasLegacy) {
                    db.especialidadDao().deleteNotIn(allowed.toList())
                    db.plazaDao().deleteBySpecialtyCodesNotIn(allowed.toList())
                }
                // Ensure all required specialties exist and remain enabled
                db.especialidadDao().insertIgnore(SpecialtyDefaults.initialEquivalences())
                SpecialtyDefaults.initialEquivalences().forEach { req ->
                    val current = existingSpecs.firstOrNull { it.codigo == req.codigo }
                    if (current != null && !current.enabled) {
                        db.especialidadDao().update(current.copy(enabled = true))
                    }
                }
            }
            // Extra safety: purge any plaza from outside the allowed codes
            db.plazaDao().deleteBySpecialtyCodesNotIn(allowed.toList())

            val existingHolidays = db.festivoDao().getAll()
            if (existingHolidays.isEmpty()) {
                db.festivoDao().insertIgnore(HolidayDefaults.officialHolidays2026And2027())
            }
        }
    }
}

object SpecialtyDefaults {
    val ALLOWED_CODES = setOf("120", "121", "128", "153", "156")

    fun initialEquivalences(): List<EspecialidadEquivalenciaEntity> = listOf(
        EspecialidadEquivalenciaEntity(
            codigo = "128",
            grupo = "PRIMARIA",
            nombreOficial = "EDUCACIÓN PRIMARIA",
            cuerpoEsperado = "MAESTROS",
            enabled = true,
            nota = "Código oficial GVA en el cuerpo de Maestros."
        ),
        EspecialidadEquivalenciaEntity(
            codigo = "120",
            grupo = "INFANTIL",
            nombreOficial = "EDUCACIÓN INFANTIL",
            cuerpoEsperado = "MAESTROS",
            enabled = true,
            nota = "Código oficial GVA en el cuerpo de Maestros."
        ),
        EspecialidadEquivalenciaEntity(
            codigo = "121",
            grupo = "INGLES",
            nombreOficial = "LENGUA EXTRANJERA: INGLÉS",
            cuerpoEsperado = "MAESTROS",
            enabled = true,
            nota = "Código oficial de Inglés en Primaria (Maestros)."
        ),
        EspecialidadEquivalenciaEntity(
            codigo = "153",
            grupo = "FPA",
            nombreOficial = "FPA - MAESTROS",
            cuerpoEsperado = "MAESTROS",
            enabled = true,
            nota = "Formación de Personas Adultas (cuerpo de Maestros)."
        ),
        EspecialidadEquivalenciaEntity(
            codigo = "156",
            grupo = "FPA",
            nombreOficial = "FPA COMUNICACIÓN (INGLÉS)",
            cuerpoEsperado = "MAESTROS",
            enabled = true,
            nota = "Formación de Personas Adultas - Comunicación Inglés (cuerpo de Maestros)."
        )
    )
}
