package com.example.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(
    tableName = "convocatorias",
    indices = [
        Index(value = ["pdfSha256"], unique = true),
        Index(value = ["fechaAdjudicacion"])
    ]
)
data class ConvocatoriaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fechaAdjudicacion: String,
    val fechaDocumento: String,
    val titulo: String,
    val pdfUrl: String,
    val pdfSha256: String,
    val pdfLocalPath: String,
    val pdfFileSize: Long,
    val pdfPageCount: Int,
    val versionNumber: Int = 1,
    val isActiveVersion: Boolean = true,
    val source: String, // WEB_AUTO | WEB_MANUAL | IMPORT_LOCAL
    val detectedAtMillis: Long,
    val processedAtMillis: Long,
    val estado: String, // PROCESADO | ERROR | REEMPLAZADO
    val totalRowsInPdf: Int,
    val matchingRowsExtracted: Int,
    val addedCount: Int = 0,
    val modifiedCount: Int = 0,
    val removedCount: Int = 0,
    val etag: String? = null,
    val lastModifiedHeader: String? = null,
    val errorMessage: String? = null,
    val tipoDocumento: String = "PUESTOS_PROVISIONALES",
    val caracter: String = "PROVISIONAL"
)

@Entity(
    tableName = "plazas",
    indices = [
        Index(value = ["convocatoriaId"]),
        Index(value = ["centroCodigo"]),
        Index(value = ["fechaAdjudicacion"]),
        Index(value = ["especialidadGrupo"]),
        Index(value = ["convocatoriaId", "dedupKey"], unique = true)
    ]
)
data class PlazaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val convocatoriaId: Long,
    val dedupKey: String,
    val especialidadGrupo: String,
    val especialidadCodigo: String,
    val especialidadNombre: String,
    val cuerpo: String,
    val provincia: String,
    val localidad: String,
    val pedania: String = "",
    val centroCodigo: String,
    val centroNombre: String,
    val lloc: String,
    val horasRaw: String,
    val horas: Double,
    val horasInferidaCompleta: Boolean,
    val reqLing: String,
    val itinerante: Boolean,
    val itineranteDetalleJson: String = "[]",
    val observaciones: String = "",
    val tipoPlaza: String,
    val esSustitucionConfirmada: Boolean,
    val pdfPage: Int,
    val pdfRowNumber: Int,
    val fechaAdjudicacion: String,
    val diffStatus: String = "NORMAL", // NORMAL | NUEVA | MODIFICADA | RETIRADA
    val isVisible: Boolean = true,
    val situacionPlaza: String = "OFERTADA" // OFERTADA | ADJUDICADA
)

@Entity(tableName = "centros")
data class CentroEntity(
    @PrimaryKey val codigo: String,
    val nombre: String,
    val localidad: String,
    val pedania: String = "",
    val provincia: String,
    val direccion: String = "",
    val codigoPostal: String = "",
    val latitud: Double? = null,
    val longitud: Double? = null,
    val geoSource: String = "PENDIENTE", // GVA_ICV | MANUAL | PENDIENTE
    val geoLockedByUser: Boolean = false,
    val barrioValencia: String? = null,
    val distritoValencia: String? = null,
    val barrioSource: String = "PENDIENTE", // AJUNTAMENT_GEOJSON | MANUAL | PENDIENTE
    val updatedAtMillis: Long = 0L
)

@Entity(tableName = "especialidades_equivalencia")
data class EspecialidadEquivalenciaEntity(
    @PrimaryKey val codigo: String,
    val grupo: String, // PRIMARIA | INFANTIL | INGLES | FPA
    val nombreOficial: String,
    val cuerpoEsperado: String,
    val enabled: Boolean,
    val nota: String,
    val isSystemDefault: Boolean = true
)

@Entity(tableName = "festivos")
data class FestivoEntity(
    @PrimaryKey val fecha: String, // yyyy-MM-dd
    val nombre: String,
    val ambito: String, // NACIONAL | COMUNITAT_VALENCIANA | MANUAL
    val anio: Int,
    val enabled: Boolean = true,
    val fuente: String
)

@Entity(
    tableName = "check_logs",
    indices = [Index(value = ["timestampMillis"])]
)
data class CheckLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMillis: Long,
    val trigger: String, // FGS | ALARM | WORKMANAGER | MANUAL | IMPORT
    val result: String, // SIN_CAMBIOS | NUEVA_PUBLICACION | ACTUALIZACION_PDF | ERROR | FUERA_DE_HORARIO | FESTIVO | SIN_RED | ENLACE_NO_ENCONTRADO
    val httpStatus: Int? = null,
    val detectedUrl: String? = null,
    val message: String,
    val durationMs: Long = 0L
)

@Entity(
    tableName = "notification_logs",
    indices = [Index(value = ["dedupKey"], unique = true)]
)
data class NotificationLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dedupKey: String,
    val convocatoriaId: Long,
    val sentAtMillis: Long,
    val title: String,
    val body: String,
    val plazasCount: Int
)

data class PlazaConCentro(
    @Embedded val plaza: PlazaEntity,
    @Relation(
        parentColumn = "centroCodigo",
        entityColumn = "codigo"
    )
    val centro: CentroEntity?
)
