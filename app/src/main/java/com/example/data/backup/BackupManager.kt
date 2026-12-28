package com.example.data.backup

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.data.db.AppDatabase
import com.example.data.db.CentroEntity
import com.example.data.db.ConvocatoriaEntity
import com.example.data.db.EspecialidadEquivalenciaEntity
import com.example.data.db.FestivoEntity
import com.example.data.db.PlazaConCentro
import com.example.data.db.PlazaEntity
import com.example.data.holidays.MadridTime
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class BackupSummary(
    val version: Int,
    val exportedAtMillis: Long,
    val convocatorias: Int,
    val plazas: Int,
    val centros: Int,
    val especialidades: Int,
    val festivos: Int
)

sealed class BackupValidationResult {
    data class Valid(val summary: BackupSummary, val rawJson: String) : BackupValidationResult()
    data class Invalid(val message: String) : BackupValidationResult()
}

class BackupManager(
    private val context: Context,
    private val db: AppDatabase
) {
    suspend fun exportBackupJson(): String {
        val convs = db.convocatoriaDao().getAll()
        val plazas = db.plazaDao().getAll()
        val centros = db.centroDao().getAll()
        val especialidades = db.especialidadDao().getAll()
        val festivos = db.festivoDao().getAll()

        val root = JSONObject().apply {
            put("app", "Plazas Docentes CV")
            put("schemaVersion", BACKUP_SCHEMA_VERSION)
            put("exportedAtMillis", System.currentTimeMillis())

            put("convocatorias", JSONArray().apply {
                convs.forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id)
                        put("fechaAdjudicacion", c.fechaAdjudicacion)
                        put("fechaDocumento", c.fechaDocumento)
                        put("titulo", c.titulo)
                        put("pdfUrl", c.pdfUrl)
                        put("pdfSha256", c.pdfSha256)
                        put("pdfLocalPath", c.pdfLocalPath)
                        put("pdfFileSize", c.pdfFileSize)
                        put("pdfPageCount", c.pdfPageCount)
                        put("versionNumber", c.versionNumber)
                        put("isActiveVersion", c.isActiveVersion)
                        put("source", c.source)
                        put("detectedAtMillis", c.detectedAtMillis)
                        put("processedAtMillis", c.processedAtMillis)
                        put("estado", c.estado)
                        put("totalRowsInPdf", c.totalRowsInPdf)
                        put("matchingRowsExtracted", c.matchingRowsExtracted)
                        put("addedCount", c.addedCount)
                        put("modifiedCount", c.modifiedCount)
                        put("removedCount", c.removedCount)
                        put("etag", c.etag ?: JSONObject.NULL)
                        put("lastModifiedHeader", c.lastModifiedHeader ?: JSONObject.NULL)
                        put("errorMessage", c.errorMessage ?: JSONObject.NULL)
                    })
                }
            })

            put("plazas", JSONArray().apply {
                plazas.forEach { p ->
                    put(JSONObject().apply {
                        put("convocatoriaId", p.convocatoriaId)
                        put("dedupKey", p.dedupKey)
                        put("especialidadGrupo", p.especialidadGrupo)
                        put("especialidadCodigo", p.especialidadCodigo)
                        put("especialidadNombre", p.especialidadNombre)
                        put("cuerpo", p.cuerpo)
                        put("provincia", p.provincia)
                        put("localidad", p.localidad)
                        put("pedania", p.pedania)
                        put("centroCodigo", p.centroCodigo)
                        put("centroNombre", p.centroNombre)
                        put("lloc", p.lloc)
                        put("horasRaw", p.horasRaw)
                        put("horas", p.horas)
                        put("horasInferidaCompleta", p.horasInferidaCompleta)
                        put("reqLing", p.reqLing)
                        put("itinerante", p.itinerante)
                        put("itineranteDetalleJson", p.itineranteDetalleJson)
                        put("observaciones", p.observaciones)
                        put("tipoPlaza", p.tipoPlaza)
                        put("esSustitucionConfirmada", p.esSustitucionConfirmada)
                        put("pdfPage", p.pdfPage)
                        put("pdfRowNumber", p.pdfRowNumber)
                        put("fechaAdjudicacion", p.fechaAdjudicacion)
                        put("diffStatus", p.diffStatus)
                        put("isVisible", p.isVisible)
                    })
                }
            })

            put("centros", JSONArray().apply {
                centros.forEach { c ->
                    put(JSONObject().apply {
                        put("codigo", c.codigo)
                        put("nombre", c.nombre)
                        put("localidad", c.localidad)
                        put("pedania", c.pedania)
                        put("provincia", c.provincia)
                        put("direccion", c.direccion)
                        put("codigoPostal", c.codigoPostal)
                        put("latitud", c.latitud ?: JSONObject.NULL)
                        put("longitud", c.longitud ?: JSONObject.NULL)
                        put("geoSource", c.geoSource)
                        put("geoLockedByUser", c.geoLockedByUser)
                        put("barrioValencia", c.barrioValencia ?: JSONObject.NULL)
                        put("distritoValencia", c.distritoValencia ?: JSONObject.NULL)
                        put("barrioSource", c.barrioSource)
                        put("updatedAtMillis", c.updatedAtMillis)
                    })
                }
            })

            put("especialidades", JSONArray().apply {
                especialidades.forEach { e ->
                    put(JSONObject().apply {
                        put("codigo", e.codigo)
                        put("grupo", e.grupo)
                        put("nombreOficial", e.nombreOficial)
                        put("cuerpoEsperado", e.cuerpoEsperado)
                        put("enabled", e.enabled)
                        put("nota", e.nota)
                        put("isSystemDefault", e.isSystemDefault)
                    })
                }
            })

            put("festivos", JSONArray().apply {
                festivos.forEach { f ->
                    put(JSONObject().apply {
                        put("fecha", f.fecha)
                        put("nombre", f.nombre)
                        put("ambito", f.ambito)
                        put("anio", f.anio)
                        put("enabled", f.enabled)
                        put("fuente", f.fuente)
                    })
                }
            })
        }
        return root.toString(2)
    }

    fun validateBackupJson(rawJson: String): BackupValidationResult {
        return try {
            val root = JSONObject(rawJson)
            val app = root.optString("app")
            if (app != "Plazas Docentes CV") {
                return BackupValidationResult.Invalid("El archivo no parece una copia de seguridad de Plazas Docentes CV.")
            }
            val version = root.optInt("schemaVersion", -1)
            if (version <= 0 || version > BACKUP_SCHEMA_VERSION) {
                return BackupValidationResult.Invalid("Versión de esquema de copia no compatible ($version).")
            }
            val convs = root.optJSONArray("convocatorias") ?: JSONArray()
            val plazas = root.optJSONArray("plazas") ?: JSONArray()
            val centros = root.optJSONArray("centros") ?: JSONArray()
            val esps = root.optJSONArray("especialidades") ?: JSONArray()
            val fests = root.optJSONArray("festivos") ?: JSONArray()

            BackupValidationResult.Valid(
                summary = BackupSummary(
                    version = version,
                    exportedAtMillis = root.optLong("exportedAtMillis", 0L),
                    convocatorias = convs.length(),
                    plazas = plazas.length(),
                    centros = centros.length(),
                    especialidades = esps.length(),
                    festivos = fests.length()
                ),
                rawJson = rawJson
            )
        } catch (e: Exception) {
            BackupValidationResult.Invalid("JSON inválido o dañado: ${e.message ?: "error de formato"}")
        }
    }

    suspend fun restoreFromValidatedJson(rawJson: String): Result<BackupSummary> {
        val check = validateBackupJson(rawJson)
        if (check is BackupValidationResult.Invalid) {
            return Result.failure(IllegalArgumentException(check.message))
        }
        val summary = (check as BackupValidationResult.Valid).summary

        return try {
            val root = JSONObject(rawJson)
            val convArr = root.optJSONArray("convocatorias") ?: JSONArray()
            val plazaArr = root.optJSONArray("plazas") ?: JSONArray()
            val centroArr = root.optJSONArray("centros") ?: JSONArray()
            val espArr = root.optJSONArray("especialidades") ?: JSONArray()
            val festArr = root.optJSONArray("festivos") ?: JSONArray()

            val convEntities = (0 until convArr.length()).map { i ->
                val o = convArr.getJSONObject(i)
                ConvocatoriaEntity(
                    id = o.optLong("id", 0L),
                    fechaAdjudicacion = o.getString("fechaAdjudicacion"),
                    fechaDocumento = o.optString("fechaDocumento", o.getString("fechaAdjudicacion")),
                    titulo = o.optString("titulo"),
                    pdfUrl = o.optString("pdfUrl"),
                    pdfSha256 = o.getString("pdfSha256"),
                    pdfLocalPath = o.optString("pdfLocalPath"),
                    pdfFileSize = o.optLong("pdfFileSize", 0L),
                    pdfPageCount = o.optInt("pdfPageCount", 0),
                    versionNumber = o.optInt("versionNumber", 1),
                    isActiveVersion = o.optBoolean("isActiveVersion", true),
                    source = o.optString("source", "RESTORE"),
                    detectedAtMillis = o.optLong("detectedAtMillis", System.currentTimeMillis()),
                    processedAtMillis = o.optLong("processedAtMillis", System.currentTimeMillis()),
                    estado = o.optString("estado", "PROCESADO"),
                    totalRowsInPdf = o.optInt("totalRowsInPdf", 0),
                    matchingRowsExtracted = o.optInt("matchingRowsExtracted", 0),
                    addedCount = o.optInt("addedCount", 0),
                    modifiedCount = o.optInt("modifiedCount", 0),
                    removedCount = o.optInt("removedCount", 0),
                    etag = o.optString("etag").takeIf { it.isNotBlank() && it != "null" },
                    lastModifiedHeader = o.optString("lastModifiedHeader").takeIf { it.isNotBlank() && it != "null" },
                    errorMessage = o.optString("errorMessage").takeIf { it.isNotBlank() && it != "null" }
                )
            }

            val plazaEntities = (0 until plazaArr.length()).map { i ->
                val o = plazaArr.getJSONObject(i)
                PlazaEntity(
                    id = 0L,
                    convocatoriaId = o.getLong("convocatoriaId"),
                    dedupKey = o.getString("dedupKey"),
                    especialidadGrupo = o.getString("especialidadGrupo"),
                    especialidadCodigo = o.getString("especialidadCodigo"),
                    especialidadNombre = o.optString("especialidadNombre"),
                    cuerpo = o.optString("cuerpo"),
                    provincia = o.optString("provincia"),
                    localidad = o.optString("localidad"),
                    pedania = o.optString("pedania"),
                    centroCodigo = o.optString("centroCodigo"),
                    centroNombre = o.optString("centroNombre"),
                    lloc = o.optString("lloc"),
                    horasRaw = o.optString("horasRaw"),
                    horas = o.optDouble("horas", 23.0),
                    horasInferidaCompleta = o.optBoolean("horasInferidaCompleta", false),
                    reqLing = o.optString("reqLing"),
                    itinerante = o.optBoolean("itinerante", false),
                    itineranteDetalleJson = o.optString("itineranteDetalleJson", "[]"),
                    observaciones = o.optString("observaciones"),
                    tipoPlaza = o.optString("tipoPlaza", "SIN ESPECIFICAR"),
                    esSustitucionConfirmada = o.optBoolean("esSustitucionConfirmada", false),
                    pdfPage = o.optInt("pdfPage", 0),
                    pdfRowNumber = o.optInt("pdfRowNumber", 0),
                    fechaAdjudicacion = o.getString("fechaAdjudicacion"),
                    diffStatus = o.optString("diffStatus", "NORMAL"),
                    isVisible = o.optBoolean("isVisible", true)
                )
            }

            val centroEntities = (0 until centroArr.length()).map { i ->
                val o = centroArr.getJSONObject(i)
                CentroEntity(
                    codigo = o.getString("codigo"),
                    nombre = o.optString("nombre"),
                    localidad = o.optString("localidad"),
                    pedania = o.optString("pedania"),
                    provincia = o.optString("provincia"),
                    direccion = o.optString("direccion"),
                    codigoPostal = o.optString("codigoPostal"),
                    latitud = if (o.isNull("latitud")) null else o.optDouble("latitud"),
                    longitud = if (o.isNull("longitud")) null else o.optDouble("longitud"),
                    geoSource = o.optString("geoSource", "PENDIENTE"),
                    geoLockedByUser = o.optBoolean("geoLockedByUser", false),
                    barrioValencia = o.optString("barrioValencia").takeIf { it.isNotBlank() && it != "null" },
                    distritoValencia = o.optString("distritoValencia").takeIf { it.isNotBlank() && it != "null" },
                    barrioSource = o.optString("barrioSource", "PENDIENTE"),
                    updatedAtMillis = o.optLong("updatedAtMillis", 0L)
                )
            }

            val espEntities = (0 until espArr.length()).map { i ->
                val o = espArr.getJSONObject(i)
                EspecialidadEquivalenciaEntity(
                    codigo = o.getString("codigo"),
                    grupo = o.getString("grupo"),
                    nombreOficial = o.optString("nombreOficial"),
                    cuerpoEsperado = o.optString("cuerpoEsperado"),
                    enabled = o.optBoolean("enabled", true),
                    nota = o.optString("nota"),
                    isSystemDefault = o.optBoolean("isSystemDefault", true)
                )
            }

            val festEntities = (0 until festArr.length()).map { i ->
                val o = festArr.getJSONObject(i)
                FestivoEntity(
                    fecha = o.getString("fecha"),
                    nombre = o.optString("nombre"),
                    ambito = o.optString("ambito", "MANUAL"),
                    anio = o.optInt("anio", 2026),
                    enabled = o.optBoolean("enabled", true),
                    fuente = o.optString("fuente")
                )
            }

            db.plazaDao().deleteAll()
            db.convocatoriaDao().deleteAll()
            convEntities.forEach { db.convocatoriaDao().insert(it) }
            if (centroEntities.isNotEmpty()) db.centroDao().upsertAll(centroEntities)
            if (plazaEntities.isNotEmpty()) {
                plazaEntities.chunked(300).forEach { db.plazaDao().insertAll(it) }
            }
            if (espEntities.isNotEmpty()) db.especialidadDao().upsertAll(espEntities)
            if (festEntities.isNotEmpty()) festEntities.forEach { db.festivoDao().upsert(it) }

            Result.success(summary)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun exportCsv(items: List<PlazaConCentro>): String {
        val sb = StringBuilder()
        // UTF-8 BOM so Excel opens Spanish/Valencian accents cleanly
        sb.append('\uFEFF')
        sb.appendLine(
            listOf(
                "Fecha Adjudicación",
                "Grupo",
                "Código Esp.",
                "Especialidad",
                "Cuerpo",
                "Provincia",
                "Localidad",
                "Pedanía",
                "Barrio València",
                "Cód. Centro",
                "Centro",
                "Lloc",
                "Horas",
                "Inferida 23h",
                "Req. Ling.",
                "Itinerante",
                "Tipo Plaza",
                "Observaciones",
                "Página PDF",
                "Fila PDF"
            ).joinToString(";")
        )
        items.forEach { item ->
            val p = item.plaza
            val c = item.centro
            val row = listOf(
                MadridTime.formatDisplayDate(p.fechaAdjudicacion),
                p.especialidadGrupo,
                p.especialidadCodigo,
                p.especialidadNombre,
                p.cuerpo,
                p.provincia,
                p.localidad,
                p.pedania,
                c?.barrioValencia.orEmpty(),
                p.centroCodigo,
                p.centroNombre,
                p.lloc,
                String.format(java.util.Locale.forLanguageTag("es-ES"), "%.1f", p.horas),
                if (p.horasInferidaCompleta) "Sí" else "No",
                p.reqLing,
                if (p.itinerante) "Sí" else "No",
                p.tipoPlaza,
                p.observaciones,
                p.pdfPage.toString(),
                p.pdfRowNumber.toString()
            ).map { escapeCsv(it) }
            sb.appendLine(row.joinToString(";"))
        }
        return sb.toString()
    }

    fun shareFile(file: File, mimeType: String, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    fun openLocalPdf(pdfPath: String): Result<Unit> {
        val file = File(pdfPath)
        if (!file.exists()) return Result.failure(IllegalStateException("El PDF local ya no existe en el dispositivo."))
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun escapeCsv(raw: String): String {
        val clean = raw.replace("\r", " ").replace("\n", " ").trim()
        return if (clean.contains(";") || clean.contains("\"")) {
            "\"${clean.replace("\"", "\"\"")}\""
        } else clean
    }

    companion object {
        const val BACKUP_SCHEMA_VERSION = 1
    }
}
