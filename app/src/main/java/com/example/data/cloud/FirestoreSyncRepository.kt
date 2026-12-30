package com.example.data.cloud

import android.content.Context
import com.example.R
import com.example.data.db.AppDatabase
import com.example.data.db.ConvocatoriaEntity
import com.example.data.db.PlazaEntity
import com.example.data.db.SpecialtyDefaults
import com.example.data.model.ItineranteCentro
import com.example.data.pdf.ExtractedPlaza
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray

class FirestoreSyncRepository(
    private val db: FirebaseFirestore,
    private val database: AppDatabase,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context, database: AppDatabase) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        database = database
    )

    private fun requireAuthenticatedUid(expectedUid: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("Inicia sesión con Google para usar Firestore.")
        if (uid.isBlank()) {
            throw IllegalStateException("UID de usuario vacío.")
        }
        if (expectedUid != null) {
            check(uid == expectedUid) { "La sesión de Google cambió durante la sincronización." }
        }
        return uid
    }

    fun observeCloudConvocatorias(userId: String): Flow<List<ConvocatoriaCloudDoc>> = flow {
        val uid = requireAuthenticatedUid(userId)
        val path = "users/$uid/convocatorias"
        emitAll(
            db.collection("users").document(uid)
                .collection("convocatorias")
                .orderBy("fechaAdjudicacion", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ConvocatoriaCloudDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun uploadLocalConvocatorias(userId: String): Result<CloudUploadResult> =
        withContext(Dispatchers.IO) {
            var currentPath = "users/$userId/convocatorias"
            var currentOp = OperationType.LIST
            try {
                val uid = requireAuthenticatedUid(userId)
                val convCol = db.collection("users").document(uid).collection("convocatorias")
                val existingSnap = convCol.get().await()
                val existingShas = existingSnap.documents
                    .mapNotNull { it.getString("sha256") }
                    .toSet()

                val localConvs = database.convocatoriaDao().getAll()
                var uploadedDocs = 0
                var uploadedPlazas = 0
                var skippedExisting = 0

                for (conv in localConvs.sortedBy { it.fechaAdjudicacion }) {
                    if (conv.pdfSha256.length < 16) continue
                    if (conv.pdfSha256 in existingShas) {
                        skippedExisting++
                        continue
                    }

                    // Strict 4-specialty guard: never store rows from other specialties
                    val filteredPlazas = database.plazaDao().getByConvocatoria(conv.id)
                        .filter { it.especialidadCodigo in SpecialtyDefaults.ALLOWED_CODES }

                    val docId = docIdForSha(conv.pdfSha256)
                    val convDocRef = convCol.document(docId)
                    currentPath = convDocRef.path
                    currentOp = OperationType.CREATE

                    val convModel = ConvocatoriaCloudDoc(
                        userId = uid,
                        sha256 = conv.pdfSha256,
                        fechaAdjudicacion = conv.fechaAdjudicacion,
                        fechaDocumento = conv.fechaDocumento,
                        titulo = conv.titulo,
                        pdfUrl = conv.pdfUrl,
                        pageCount = conv.pdfPageCount,
                        versionNumber = conv.versionNumber,
                        activeVersion = conv.isActiveVersion,
                        source = conv.source,
                        totalRowsInPdf = conv.totalRowsInPdf,
                        matchingRowsExtracted = filteredPlazas.size,
                        chunkCount = 0,
                        etag = conv.etag,
                        lastModifiedHeader = conv.lastModifiedHeader
                    )
                    convDocRef.set(convModel.toCreateMap()).await()

                    val chunks = filteredPlazas.chunked(MAX_PLAZAS_PER_CHUNK)
                    chunks.forEachIndexed { idx, chunkPlazas ->
                        val chunkRef = convDocRef.collection("chunks").document("chunk_$idx")
                        currentPath = chunkRef.path
                        currentOp = OperationType.CREATE
                        val chunkDoc = ConvocatoriaChunkDoc(
                            userId = uid,
                            convSha256 = conv.pdfSha256,
                            chunkIndex = idx,
                            plazas = chunkPlazas.map { plazaToCloudMap(it) }
                        )
                        chunkRef.set(chunkDoc.toCreateMap()).await()
                    }

                    if (chunks.isNotEmpty()) {
                        currentPath = convDocRef.path
                        currentOp = OperationType.UPDATE
                        convDocRef.update(
                            mapOf(
                                "chunkCount" to chunks.size,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }

                    uploadedDocs++
                    uploadedPlazas += filteredPlazas.size
                }

                val msg = if (uploadedDocs > 0) {
                    "Subidas $uploadedDocs convocatorias ($uploadedPlazas plazas de las 4 especialidades) a Firestore."
                } else {
                    "Firestore al día ($skippedExisting convocatorias ya guardadas)."
                }
                Result.success(
                    CloudUploadResult(
                        uploadedDocs = uploadedDocs,
                        uploadedPlazas = uploadedPlazas,
                        skippedExisting = skippedExisting,
                        message = msg
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, currentOp, currentPath)
                Result.failure(e)
            }
        }

    suspend fun restoreMissingConvocatorias(
        userId: String,
        onIngestConvocatoria: suspend (ConvocatoriaCloudDoc, List<ExtractedPlaza>) -> Boolean
    ): Result<CloudRestoreResult> = withContext(Dispatchers.IO) {
        var currentPath = "users/$userId/convocatorias"
        val currentOp = OperationType.LIST
        try {
            val uid = requireAuthenticatedUid(userId)
            val convCol = db.collection("users").document(uid).collection("convocatorias")
            val docsSnap = convCol.orderBy("fechaAdjudicacion", Query.Direction.ASCENDING).get().await()
            val cloudDocs = docsSnap.toObjects(
                ConvocatoriaCloudDoc::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )

            var restoredDocs = 0
            var restoredPlazas = 0

            for (doc in cloudDocs) {
                if (doc.sha256.isBlank()) continue
                if (database.convocatoriaDao().getBySha256(doc.sha256) != null) continue

                val docId = doc.id.ifBlank { docIdForSha(doc.sha256) }
                currentPath = "users/$uid/convocatorias/$docId/chunks"
                val chunksSnap = convCol.document(docId).collection("chunks")
                    .orderBy("chunkIndex", Query.Direction.ASCENDING)
                    .get()
                    .await()

                val extractedPlazas = mutableListOf<ExtractedPlaza>()
                for (chunkDoc in chunksSnap.documents) {
                    val rawList = chunkDoc.get("plazas") as? List<*> ?: continue
                    for (entry in rawList) {
                        val map = entry as? Map<*, *> ?: continue
                        val parsed = mapToExtractedPlaza(map, doc.fechaAdjudicacion) ?: continue
                        if (parsed.especialidadCodigo in SpecialtyDefaults.ALLOWED_CODES) {
                            extractedPlazas.add(parsed)
                        }
                    }
                }

                if (onIngestConvocatoria(doc, extractedPlazas)) {
                    restoredDocs++
                    restoredPlazas += extractedPlazas.size
                }
            }

            val msg = if (restoredDocs > 0) {
                "Restauradas $restoredDocs convocatorias ($restoredPlazas plazas) desde Firestore."
            } else {
                "Ya tienes en el móvil todas tus convocatorias de Firestore (${cloudDocs.size})."
            }
            Result.success(
                CloudRestoreResult(
                    restoredDocs = restoredDocs,
                    restoredPlazas = restoredPlazas,
                    totalCloudDocs = cloudDocs.size,
                    message = msg
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, currentOp, currentPath)
            Result.failure(e)
        }
    }

    private fun plazaToCloudMap(p: PlazaEntity): Map<String, Any> = mapOf(
        "dedupKey" to p.dedupKey,
        "especialidadGrupo" to p.especialidadGrupo,
        "especialidadCodigo" to p.especialidadCodigo,
        "especialidadNombre" to p.especialidadNombre,
        "cuerpo" to p.cuerpo,
        "provincia" to p.provincia,
        "localidad" to p.localidad,
        "pedania" to p.pedania,
        "centroCodigo" to p.centroCodigo,
        "centroNombre" to p.centroNombre,
        "lloc" to p.lloc,
        "horasRaw" to p.horasRaw,
        "horas" to p.horas,
        "horasInferidaCompleta" to p.horasInferidaCompleta,
        "reqLing" to p.reqLing,
        "itinerante" to p.itinerante,
        "itineranteDetalleJson" to p.itineranteDetalleJson,
        "observaciones" to p.observaciones,
        "tipoPlaza" to p.tipoPlaza,
        "esSustitucionConfirmada" to p.esSustitucionConfirmada,
        "pdfPage" to p.pdfPage,
        "pdfRowNumber" to p.pdfRowNumber,
        "fechaAdjudicacion" to p.fechaAdjudicacion
    )

    private fun mapToExtractedPlaza(map: Map<*, *>, fallbackDate: String): ExtractedPlaza? {
        val code = (map["especialidadCodigo"] as? String).orEmpty().trim()
        if (code !in SpecialtyDefaults.ALLOWED_CODES) return null
        val dedup = (map["dedupKey"] as? String).orEmpty()
        val itineranteJson = (map["itineranteDetalleJson"] as? String).orEmpty().ifBlank { "[]" }
        val itineranteList = parseItineranteJson(itineranteJson)
        return ExtractedPlaza(
            especialidadGrupo = (map["especialidadGrupo"] as? String).orEmpty(),
            especialidadCodigo = code,
            especialidadNombre = (map["especialidadNombre"] as? String).orEmpty(),
            cuerpo = (map["cuerpo"] as? String).orEmpty(),
            provincia = (map["provincia"] as? String).orEmpty(),
            localidad = (map["localidad"] as? String).orEmpty(),
            pedania = (map["pedania"] as? String).orEmpty(),
            centroCodigo = (map["centroCodigo"] as? String).orEmpty(),
            centroNombre = (map["centroNombre"] as? String).orEmpty(),
            lloc = (map["lloc"] as? String).orEmpty(),
            horasRaw = (map["horasRaw"] as? String).orEmpty(),
            horas = (map["horas"] as? Number)?.toDouble() ?: 0.0,
            horasInferidaCompleta = (map["horasInferidaCompleta"] as? Boolean) ?: false,
            reqLing = (map["reqLing"] as? String).orEmpty(),
            itinerante = (map["itinerante"] as? Boolean) ?: false,
            itineranteCentros = itineranteList,
            observaciones = (map["observaciones"] as? String).orEmpty(),
            tipoPlaza = (map["tipoPlaza"] as? String).orEmpty(),
            esSustitucionConfirmada = (map["esSustitucionConfirmada"] as? Boolean) ?: false,
            pdfPage = (map["pdfPage"] as? Number)?.toInt() ?: 0,
            pdfRowNumber = (map["pdfRowNumber"] as? Number)?.toInt() ?: 0,
            fechaAdjudicacion = (map["fechaAdjudicacion"] as? String).orEmpty().ifBlank { fallbackDate },
            dedupKey = dedup
        )
    }

    private fun parseItineranteJson(raw: String): List<ItineranteCentro> {
        if (raw.isBlank() || raw == "[]") return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        ItineranteCentro(
                            codigo = obj.optString("codigo", ""),
                            nombre = obj.optString("nombre", ""),
                            localidad = obj.optString("localidad", ""),
                            horas = obj.optString("horas", ""),
                            especialidad = obj.optString("especialidad", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    companion object {
        const val MAX_PLAZAS_PER_CHUNK = 150

        fun docIdForSha(sha256: String): String {
            val clean = sha256.lowercase().replace(Regex("[^a-z0-9_-]"), "")
            return "conv_${clean.take(24).ifBlank { "doc" }}"
        }
    }
}
