package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ConvocatoriaDao {
    @Query("SELECT * FROM convocatorias ORDER BY fechaAdjudicacion DESC, versionNumber DESC, id DESC")
    fun observeAll(): Flow<List<ConvocatoriaEntity>>

    @Query("SELECT * FROM convocatorias WHERE isActiveVersion = 1 ORDER BY fechaAdjudicacion DESC, id DESC")
    fun observeActive(): Flow<List<ConvocatoriaEntity>>

    @Query("SELECT * FROM convocatorias WHERE isActiveVersion = 1 ORDER BY fechaAdjudicacion DESC, id DESC LIMIT 1")
    suspend fun getLatestActive(): ConvocatoriaEntity?

    @Query("SELECT * FROM convocatorias WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ConvocatoriaEntity?

    @Query("SELECT * FROM convocatorias WHERE pdfSha256 = :sha256 LIMIT 1")
    suspend fun getBySha256(sha256: String): ConvocatoriaEntity?

    @Query("SELECT * FROM convocatorias WHERE fechaAdjudicacion = :fecha ORDER BY versionNumber DESC")
    suspend fun getByFecha(fecha: String): List<ConvocatoriaEntity>

    @Query("SELECT * FROM convocatorias ORDER BY fechaAdjudicacion DESC, versionNumber DESC")
    suspend fun getAll(): List<ConvocatoriaEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ConvocatoriaEntity): Long

    @Update
    suspend fun update(entity: ConvocatoriaEntity)

    @Query("UPDATE convocatorias SET isActiveVersion = 0 WHERE fechaAdjudicacion = :fecha AND id != :activeId")
    suspend fun markOldVersionsInactive(fecha: String, activeId: Long)

    @Query("DELETE FROM convocatorias")
    suspend fun deleteAll()
}

@Dao
interface PlazaDao {
    @Transaction
    @Query("SELECT * FROM plazas WHERE isVisible = 1 ORDER BY fechaAdjudicacion DESC, especialidadGrupo ASC, provincia ASC, localidad ASC, centroNombre ASC")
    fun observeVisibleWithCentro(): Flow<List<PlazaConCentro>>

    @Query("SELECT * FROM plazas WHERE isVisible = 1 ORDER BY fechaAdjudicacion DESC, especialidadGrupo ASC, provincia ASC, localidad ASC, centroNombre ASC")
    fun observeVisible(): Flow<List<PlazaEntity>>

    @Query("SELECT * FROM plazas ORDER BY fechaAdjudicacion DESC, pdfPage ASC, pdfRowNumber ASC")
    suspend fun getAll(): List<PlazaEntity>

    @Query("SELECT * FROM plazas WHERE convocatoriaId = :convocatoriaId ORDER BY pdfPage ASC, pdfRowNumber ASC")
    suspend fun getByConvocatoria(convocatoriaId: Long): List<PlazaEntity>

    @Query("SELECT * FROM plazas WHERE centroCodigo = :centroCodigo AND isVisible = 1 ORDER BY fechaAdjudicacion DESC, especialidadGrupo ASC")
    fun observeByCentro(centroCodigo: String): Flow<List<PlazaEntity>>

    @Query("SELECT * FROM plazas WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): PlazaEntity?

    @Query("SELECT COUNT(*) FROM plazas WHERE isVisible = 1")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM plazas WHERE isVisible = 1")
    suspend fun getTotalCount(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<PlazaEntity>): List<Long>

    @Query("UPDATE plazas SET isVisible = 0 WHERE convocatoriaId = :convocatoriaId")
    suspend fun hideByConvocatoria(convocatoriaId: Long)

    @Query("DELETE FROM plazas WHERE convocatoriaId = :convocatoriaId")
    suspend fun deleteByConvocatoria(convocatoriaId: Long)

    @Query("DELETE FROM plazas WHERE especialidadCodigo NOT IN (:allowedCodes)")
    suspend fun deleteBySpecialtyCodesNotIn(allowedCodes: List<String>)

    @Query("DELETE FROM plazas")
    suspend fun deleteAll()
}

@Dao
interface CentroDao {
    @Query("SELECT * FROM centros ORDER BY provincia ASC, localidad ASC, nombre ASC")
    fun observeAll(): Flow<List<CentroEntity>>

    @Query("SELECT * FROM centros")
    suspend fun getAll(): List<CentroEntity>

    @Query("SELECT * FROM centros WHERE codigo = :codigo LIMIT 1")
    suspend fun getByCodigo(codigo: String): CentroEntity?

    @Query("SELECT * FROM centros WHERE codigo = :codigo LIMIT 1")
    fun observeByCodigo(codigo: String): Flow<CentroEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<CentroEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: CentroEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(items: List<CentroEntity>)

    @Query("DELETE FROM centros WHERE codigo IN (:codigos)")
    suspend fun deleteByCodigos(codigos: List<String>)

    @Query("DELETE FROM centros")
    suspend fun deleteAll()
}

@Dao
interface EspecialidadDao {
    @Query("SELECT * FROM especialidades_equivalencia ORDER BY grupo ASC, codigo ASC")
    fun observeAll(): Flow<List<EspecialidadEquivalenciaEntity>>

    @Query("SELECT * FROM especialidades_equivalencia WHERE enabled = 1")
    suspend fun getEnabled(): List<EspecialidadEquivalenciaEntity>

    @Query("SELECT * FROM especialidades_equivalencia ORDER BY grupo ASC, codigo ASC")
    suspend fun getAll(): List<EspecialidadEquivalenciaEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<EspecialidadEquivalenciaEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(items: List<EspecialidadEquivalenciaEntity>)

    @Update
    suspend fun update(item: EspecialidadEquivalenciaEntity)

    @Query("DELETE FROM especialidades_equivalencia WHERE codigo NOT IN (:allowedCodes)")
    suspend fun deleteNotIn(allowedCodes: List<String>)

    @Query("DELETE FROM especialidades_equivalencia")
    suspend fun deleteAll()
}

@Dao
interface FestivoDao {
    @Query("SELECT * FROM festivos ORDER BY fecha ASC")
    fun observeAll(): Flow<List<FestivoEntity>>

    @Query("SELECT * FROM festivos ORDER BY fecha ASC")
    suspend fun getAll(): List<FestivoEntity>

    @Query("SELECT * FROM festivos WHERE fecha = :fecha AND enabled = 1 LIMIT 1")
    suspend fun getEnabledByFecha(fecha: String): FestivoEntity?

    @Query("SELECT MAX(anio) FROM festivos WHERE ambito != 'MANUAL' AND enabled = 1")
    suspend fun getMaxOfficialYear(): Int?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: FestivoEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(items: List<FestivoEntity>)

    @Query("DELETE FROM festivos WHERE fecha = :fecha")
    suspend fun deleteByFecha(fecha: String)

    @Query("DELETE FROM festivos")
    suspend fun deleteAll()
}

@Dao
interface CheckLogDao {
    @Query("SELECT * FROM check_logs ORDER BY timestampMillis DESC LIMIT 200")
    fun observeRecent(): Flow<List<CheckLogEntity>>

    @Query("SELECT * FROM check_logs ORDER BY timestampMillis DESC LIMIT 1")
    suspend fun getLatest(): CheckLogEntity?

    @Query("SELECT * FROM check_logs WHERE timestampMillis >= :sinceMillis ORDER BY timestampMillis DESC")
    suspend fun getSince(sinceMillis: Long): List<CheckLogEntity>

    @Insert
    suspend fun insert(item: CheckLogEntity)

    @Query("DELETE FROM check_logs WHERE timestampMillis < :cutoffMillis")
    suspend fun pruneOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM check_logs")
    suspend fun deleteAll()
}

@Dao
interface NotificationLogDao {
    @Query("SELECT * FROM notification_logs ORDER BY sentAtMillis DESC LIMIT 100")
    fun observeRecent(): Flow<List<NotificationLogEntity>>

    @Query("SELECT * FROM notification_logs WHERE dedupKey = :dedupKey LIMIT 1")
    suspend fun getByDedupKey(dedupKey: String): NotificationLogEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: NotificationLogEntity): Long

    @Query("DELETE FROM notification_logs")
    suspend fun deleteAll()
}
