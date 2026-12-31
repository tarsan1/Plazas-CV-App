package com.example.data.cloud

import android.content.Context
import android.util.Base64
import com.example.R
import java.io.ByteArrayOutputStream
import com.example.data.db.AppDatabase
import com.example.data.db.CentroEntity
import com.example.data.db.ConvocatoriaEntity
import com.example.data.db.PlazaConCentro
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
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.memoryCacheSettings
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
        val path = PUBLIC_CONVOCATORIAS_COLLECTION
        emitAll(
            db.collection(PUBLIC_CONVOCATORIAS_COLLECTION)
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

    /**
     * Real-time in-memory stream of all convocatorias & plazas from the shared
     * read-only collection (`convocatorias_publicas`) so EVERY Google-signed-in user
     * immediately sees the entire history and weekly updates with zero importing.
     * Falls back to `users/{uid}/convocatorias` only when the shared collection is empty.
     * Caches chunk arrays strictly in RAM to avoid re-reading unchanged chunks.
     */
    fun observeLiveHistory(userId: String): Flow<CloudHistoryData> = flow {
        val uid = requireAuthenticatedUid(userId)
        val path = PUBLIC_CONVOCATORIAS_COLLECTION
        data class ChunkCacheKey(
            val chunkCount: Int,
            val updatedAtSeconds: Long,
            val updatedAtNanos: Int,
            val matchingRowsExtracted: Int
        )
        val chunkCache = HashMap<String, Pair<ChunkCacheKey, List<ExtractedPlaza>>>()
        val publicCol = db.collection(PUBLIC_CONVOCATORIAS_COLLECTION)
        val userCol = db.collection("users").document(uid).collection("convocatorias")

        emitAll(
            publicCol.orderBy("fechaAdjudicacion", Query.Direction.DESCENDING)
                .snapshots()
                .map { publicSnapshot ->
                    val publicDocs = publicSnapshot.toObjects(
                        ConvocatoriaCloudDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    val (activeCol, cloudDocs) = if (publicDocs.isNotEmpty()) {
                        publicCol to publicDocs
                    } else {
                        val legacySnap = userCol.orderBy("fechaAdjudicacion", Query.Direction.DESCENDING)
                            .get()
                            .await()
                        userCol to legacySnap.toObjects(
                            ConvocatoriaCloudDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
                    val convCol = activeCol
                    val convEntities = mutableListOf<ConvocatoriaEntity>()
                    val plazasWithCentro = mutableListOf<PlazaConCentro>()
                    val centrosMap = LinkedHashMap<String, CentroEntity>()
                    var nextPlazaId = 1L

                    val liveDocIds = HashSet<String>()
                    cloudDocs.forEachIndexed { idx, doc ->
                        if (doc.sha256.isBlank()) return@forEachIndexed
                        val docId = doc.id.ifBlank { docIdForSha(doc.sha256) }
                        liveDocIds.add(docId)
                        val convId = idx + 1L

                        val cacheKey = ChunkCacheKey(
                            chunkCount = doc.chunkCount,
                            updatedAtSeconds = doc.updatedAt?.seconds ?: 0L,
                            updatedAtNanos = doc.updatedAt?.nanoseconds ?: 0,
                            matchingRowsExtracted = doc.matchingRowsExtracted
                        )
                        val cached = chunkCache[docId]
                        val extractedPlazas: List<ExtractedPlaza> = if (cached != null && cached.first == cacheKey) {
                            cached.second
                        } else if (doc.chunkCount <= 0) {
                            emptyList()
                        } else {
                            val chunksSnap = convCol.document(docId).collection("chunks")
                                .orderBy("chunkIndex", Query.Direction.ASCENDING)
                                .get()
                                .await()
                            val loaded = mutableListOf<ExtractedPlaza>()
                            for (chunkDoc in chunksSnap.documents) {
                                val rawList = chunkDoc.get("plazas") as? List<*> ?: continue
                                for (entry in rawList) {
                                    val map = entry as? Map<*, *> ?: continue
                                    val parsed = mapToExtractedPlaza(map, doc.fechaAdjudicacion) ?: continue
                                    if (parsed.especialidadCodigo in SpecialtyDefaults.ALLOWED_CODES) {
                                        loaded.add(parsed)
                                    }
                                }
                            }
                            chunkCache[docId] = cacheKey to loaded
                            loaded
                        }

                        val inferredTipoDoc = doc.tipoDocumento?.takeIf { it.isNotBlank() }
                            ?: if (doc.pdfUrl.orEmpty().contains("lis_mae", ignoreCase = true) ||
                                doc.nombreArchivo.orEmpty().contains("lis_mae", ignoreCase = true) ||
                                doc.titulo.contains("Resolución", ignoreCase = true)
                            ) {
                                "ADJUDICACION_MAESTROS"
                            } else {
                                "PUESTOS_PROVISIONALES"
                            }
                        val inferredCaracter = doc.caracter?.takeIf { it.isNotBlank() }
                            ?: if (inferredTipoDoc == "ADJUDICACION_MAESTROS" || inferredTipoDoc == "ANEXO_ADJUDICACION") {
                                "DEFINITIVO"
                            } else {
                                "PROVISIONAL"
                            }

                        val createdMillis = doc.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                        val updatedMillis = doc.updatedAt?.toDate()?.time ?: createdMillis
                        convEntities.add(
                            ConvocatoriaEntity(
                                id = convId,
                                fechaAdjudicacion = doc.fechaAdjudicacion,
                                fechaDocumento = doc.fechaDocumento.ifBlank { doc.fechaAdjudicacion },
                                titulo = doc.titulo.ifBlank { "Adjudicación continua ${doc.fechaAdjudicacion}" },
                                pdfUrl = doc.pdfUrl.orEmpty(),
                                pdfSha256 = doc.sha256,
                                pdfLocalPath = "",
                                pdfFileSize = 0L,
                                pdfPageCount = doc.pageCount,
                                versionNumber = doc.versionNumber.coerceAtLeast(1),
                                isActiveVersion = doc.activeVersion,
                                source = doc.source.ifBlank { "FIRESTORE_SYNC" },
                                detectedAtMillis = createdMillis,
                                processedAtMillis = updatedMillis,
                                estado = "PROCESADO",
                                totalRowsInPdf = doc.totalRowsInPdf,
                                matchingRowsExtracted = extractedPlazas.size,
                                etag = doc.etag,
                                lastModifiedHeader = doc.lastModifiedHeader,
                                tipoDocumento = inferredTipoDoc,
                                caracter = inferredCaracter
                            )
                        )

                        for (p in extractedPlazas) {
                            val centroCode = p.centroCodigo.ifBlank { p.centroNombre }
                            val centro = if (centroCode.isNotBlank()) {
                                centrosMap.getOrPut(centroCode) {
                                    CentroEntity(
                                        codigo = centroCode,
                                        nombre = p.centroNombre.ifBlank { centroCode },
                                        localidad = p.localidad,
                                        pedania = p.pedania,
                                        provincia = p.provincia
                                    )
                                }
                            } else {
                                null
                            }
                            val effectiveSituacion = if (
                                p.situacionPlaza.equals("ADJUDICADA", ignoreCase = true) ||
                                inferredTipoDoc == "ADJUDICACION_MAESTROS" ||
                                inferredTipoDoc == "ANEXO_ADJUDICACION"
                            ) {
                                "ADJUDICADA"
                            } else {
                                "OFERTADA"
                            }
                            val entity = PlazaEntity(
                                id = nextPlazaId++,
                                convocatoriaId = convId,
                                dedupKey = p.dedupKey,
                                especialidadGrupo = p.especialidadGrupo,
                                especialidadCodigo = p.especialidadCodigo,
                                especialidadNombre = p.especialidadNombre,
                                cuerpo = p.cuerpo,
                                provincia = p.provincia,
                                localidad = p.localidad,
                                pedania = p.pedania,
                                centroCodigo = p.centroCodigo,
                                centroNombre = p.centroNombre,
                                lloc = p.lloc,
                                horasRaw = p.horasRaw,
                                horas = p.horas,
                                horasInferidaCompleta = p.horasInferidaCompleta,
                                reqLing = p.reqLing,
                                itinerante = p.itinerante,
                                itineranteDetalleJson = p.itineranteJson(),
                                observaciones = p.observaciones,
                                tipoPlaza = p.tipoPlaza,
                                esSustitucionConfirmada = p.esSustitucionConfirmada,
                                pdfPage = p.pdfPage,
                                pdfRowNumber = p.pdfRowNumber,
                                fechaAdjudicacion = p.fechaAdjudicacion,
                                isVisible = doc.activeVersion,
                                situacionPlaza = effectiveSituacion
                            )
                            plazasWithCentro.add(PlazaConCentro(plaza = entity, centro = centro))
                        }
                    }

                    // Drop deleted docs from RAM cache
                    chunkCache.keys.retainAll(liveDocIds)

                    CloudHistoryData(
                        convocatorias = convEntities,
                        plazas = plazasWithCentro,
                        centros = centrosMap.values.toList(),
                        rawDocs = cloudDocs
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

    suspend fun uploadExtractedConvocatoria(
        userId: String,
        sha256: String,
        fechaAdjudicacion: String,
        fechaDocumento: String,
        titulo: String,
        pdfUrl: String,
        pageCount: Int,
        totalRowsInPdf: Int,
        source: String,
        plazas: List<ExtractedPlaza>,
        etag: String? = null,
        lastModifiedHeader: String? = null,
        tipoDocumento: String = "PUESTOS_PROVISIONALES",
        caracter: String = "PROVISIONAL"
    ): Result<CloudUploadResult> = withContext(Dispatchers.IO) {
        var currentPath = "users/$userId/convocatorias"
        var currentOp = OperationType.GET
        try {
            val uid = requireAuthenticatedUid(userId)
            if (sha256.length < 16) {
                return@withContext Result.failure(IllegalArgumentException("SHA-256 inválido para subir a Firestore."))
            }
            val strictPlazas = plazas.filter { it.especialidadCodigo in SpecialtyDefaults.ALLOWED_CODES }
            val convCol = db.collection("users").document(uid).collection("convocatorias")
            val docId = docIdForSha(sha256)
            val convDocRef = convCol.document(docId)
            currentPath = convDocRef.path

            val existing = convDocRef.get().await()
            if (existing.exists()) {
                return@withContext Result.success(
                    CloudUploadResult(
                        uploadedDocs = 0,
                        uploadedPlazas = 0,
                        skippedExisting = 1,
                        message = "Esta convocatoria ya estaba en Firestore (${strictPlazas.size} plazas)."
                    )
                )
            }

            currentOp = OperationType.CREATE
            val convModel = ConvocatoriaCloudDoc(
                userId = uid,
                sha256 = sha256,
                fechaAdjudicacion = fechaAdjudicacion,
                fechaDocumento = fechaDocumento,
                titulo = titulo,
                pdfUrl = pdfUrl,
                pageCount = pageCount,
                versionNumber = 1,
                activeVersion = true,
                source = source,
                totalRowsInPdf = totalRowsInPdf,
                matchingRowsExtracted = strictPlazas.size,
                chunkCount = 0,
                etag = etag,
                lastModifiedHeader = lastModifiedHeader,
                tipoDocumento = tipoDocumento,
                caracter = caracter
            )
            convDocRef.set(convModel.toCreateMap()).await()

            val chunks = strictPlazas.chunked(MAX_PLAZAS_PER_CHUNK)
            chunks.forEachIndexed { idx, chunkPlazas ->
                val chunkRef = convDocRef.collection("chunks").document("chunk_$idx")
                currentPath = chunkRef.path
                currentOp = OperationType.CREATE
                val chunkDoc = ConvocatoriaChunkDoc(
                    userId = uid,
                    convSha256 = sha256,
                    chunkIndex = idx,
                    plazas = chunkPlazas.map { extractedPlazaToCloudMap(it) }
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

            Result.success(
                CloudUploadResult(
                    uploadedDocs = 1,
                    uploadedPlazas = strictPlazas.size,
                    skippedExisting = 0,
                    message = "Guardadas ${strictPlazas.size} plazas (120, 121, 128, 153) directamente en Firestore."
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, currentOp, currentPath)
            Result.failure(e)
        }
    }

    suspend fun uploadHistoricalConvocatoria(
        userId: String,
        sha256: String,
        fechaAdjudicacion: String,
        fechaDocumento: String,
        fechaPublicacion: String,
        titulo: String,
        pdfUrl: String,
        nombreArchivo: String,
        pageCount: Int,
        source: String,
        tipoProcedimiento: String,
        tipoDocumento: String,
        caracter: String,
        cuerpoDocente: String,
        esDificilCobertura: Boolean,
        aiAnalyzed: Boolean,
        aiSummary: String,
        notaValidacion: String,
        totalRowsInPdf: Int,
        rowMaps: List<Map<String, Any>>,
        etag: String? = null,
        lastModifiedHeader: String? = null
    ): Result<CloudUploadResult> = withContext(Dispatchers.IO) {
        var currentPath = "users/$userId/convocatorias"
        var currentOp = OperationType.GET
        try {
            val uid = requireAuthenticatedUid(userId)
            if (sha256.length < 16) {
                return@withContext Result.failure(IllegalArgumentException("SHA-256 inválido para guardar en Firestore."))
            }
            val convCol = db.collection("users").document(uid).collection("convocatorias")
            val docId = docIdForSha(sha256)
            val convDocRef = convCol.document(docId)
            currentPath = convDocRef.path

            val existing = convDocRef.get().await()
            if (existing.exists()) {
                return@withContext Result.success(
                    CloudUploadResult(
                        uploadedDocs = 0,
                        uploadedPlazas = 0,
                        skippedExisting = 1,
                        message = "Duplicado detectado por SHA-256 (ya guardado como $docId)."
                    )
                )
            }

            // Preserve all distinct versions for the same date & document type (do not overwrite/mix provisional vs definitive).
            currentOp = OperationType.LIST
            val sameDateSnap = convCol.whereEqualTo("fechaAdjudicacion", fechaAdjudicacion).get().await()
            var maxVer = 0
            for (snap in sameDateSnap.documents) {
                val otherType = snap.getString("tipoDocumento").orEmpty()
                val otherCaracter = snap.getString("caracter").orEmpty()
                if (otherType == tipoDocumento && otherCaracter == caracter) {
                    val v = (snap.getLong("versionNumber") ?: 1L).toInt()
                    if (v > maxVer) maxVer = v
                }
            }
            val versionNumber = (maxVer + 1).coerceIn(1, 1000)

            currentOp = OperationType.CREATE
            val convModel = ConvocatoriaCloudDoc(
                userId = uid,
                sha256 = sha256,
                fechaAdjudicacion = fechaAdjudicacion.ifBlank { "2020-01-01" },
                fechaDocumento = fechaDocumento.ifBlank { fechaAdjudicacion },
                titulo = titulo.take(300).ifBlank { "$tipoDocumento $fechaAdjudicacion" },
                pdfUrl = pdfUrl,
                pageCount = pageCount,
                versionNumber = versionNumber,
                activeVersion = true,
                source = source,
                totalRowsInPdf = totalRowsInPdf,
                matchingRowsExtracted = rowMaps.size,
                chunkCount = 0,
                etag = etag,
                lastModifiedHeader = lastModifiedHeader,
                nombreArchivo = nombreArchivo,
                tipoProcedimiento = tipoProcedimiento,
                tipoDocumento = tipoDocumento,
                caracter = caracter,
                cuerpoDocente = cuerpoDocente,
                fechaPublicacion = fechaPublicacion,
                esDificilCobertura = esDificilCobertura,
                aiAnalyzed = aiAnalyzed,
                aiSummary = aiSummary,
                notaValidacion = notaValidacion
            )
            convDocRef.set(convModel.toCreateMap()).await()

            // Use 100 rows per chunk so rich historical maps remain well below Firestore's 1 MB doc limit.
            val chunks = rowMaps.chunked(HISTORICAL_MAX_PLAZAS_PER_CHUNK)
            chunks.forEachIndexed { idx, chunkRows ->
                val enrichedRows = chunkRows.map { row ->
                    row.toMutableMap().apply {
                        put("versionDocumento", versionNumber)
                    }
                }
                val chunkRef = convDocRef.collection("chunks").document("chunk_$idx")
                currentPath = chunkRef.path
                currentOp = OperationType.CREATE
                val chunkDoc = ConvocatoriaChunkDoc(
                    userId = uid,
                    convSha256 = sha256,
                    chunkIndex = idx,
                    plazas = enrichedRows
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

            Result.success(
                CloudUploadResult(
                    uploadedDocs = 1,
                    uploadedPlazas = rowMaps.size,
                    skippedExisting = 0,
                    message = "Guardado $nombreArchivo ($tipoDocumento · v$versionNumber): ${rowMaps.size} filas."
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, currentOp, currentPath)
            Result.failure(e)
        }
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
                        lastModifiedHeader = conv.lastModifiedHeader,
                        tipoDocumento = conv.tipoDocumento,
                        caracter = conv.caracter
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
        "fechaAdjudicacion" to p.fechaAdjudicacion,
        "situacionPlaza" to p.situacionPlaza
    )

    private fun extractedPlazaToCloudMap(p: ExtractedPlaza): Map<String, Any> = mapOf(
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
        "itineranteDetalleJson" to p.itineranteJson(),
        "observaciones" to p.observaciones,
        "tipoPlaza" to p.tipoPlaza,
        "esSustitucionConfirmada" to p.esSustitucionConfirmada,
        "pdfPage" to p.pdfPage,
        "pdfRowNumber" to p.pdfRowNumber,
        "fechaAdjudicacion" to p.fechaAdjudicacion,
        "situacionPlaza" to p.situacionPlaza
    )

    private fun mapToExtractedPlaza(map: Map<*, *>, fallbackDate: String): ExtractedPlaza? {
        val code = (map["especialidadCodigo"] as? String).orEmpty().trim()
        if (code !in SpecialtyDefaults.ALLOWED_CODES) return null
        val dedup = (map["dedupKey"] as? String).orEmpty()
        val itineranteJson = (map["itineranteDetalleJson"] as? String).orEmpty().ifBlank { "[]" }
        val itineranteList = parseItineranteJson(itineranteJson)
        val fueAdjudicada = (map["fueAdjudicada"] as? Boolean) ?: false
        val rawSituacion = (map["situacionPlaza"] as? String).orEmpty().trim().uppercase()
        val resolvedSituacion = when {
            rawSituacion == "ADJUDICADA" || fueAdjudicada -> "ADJUDICADA"
            rawSituacion.isNotBlank() -> rawSituacion
            else -> "OFERTADA"
        }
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
            dedupKey = dedup,
            situacionPlaza = resolvedSituacion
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

    /**
     * Fetches a pre-trimmed 4-specialty PDF stored permanently in Firestore
     * (`convocatorias_publicas/{docId}/pdf_chunks`) so the user's phone never has to
     * download or transform the full raw GVA PDF.
     */
    suspend fun downloadTrimmedPdfFromCloud(
        sha256: String,
        docIdHint: String? = null
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        try {
            requireAuthenticatedUid()
            val docId = docIdHint?.takeIf { it.isNotBlank() } ?: docIdForSha(sha256)
            val snap = db.collection(PUBLIC_CONVOCATORIAS_COLLECTION)
                .document(docId)
                .collection("pdf_chunks")
                .orderBy("chunkIndex", Query.Direction.ASCENDING)
                .get()
                .await()

            if (snap.isEmpty) {
                return@withContext Result.failure(
                    IllegalStateException("El PDF recortado todavía no está guardado en la base de datos.")
                )
            }
            val out = ByteArrayOutputStream()
            for (doc in snap.documents) {
                val b64 = doc.getString("dataBase64").orEmpty()
                if (b64.isNotBlank()) {
                    out.write(Base64.decode(b64, Base64.DEFAULT))
                }
            }
            val bytes = out.toByteArray()
            if (bytes.size < 4 || bytes[0] != '%'.code.toByte() || bytes[1] != 'P'.code.toByte() ||
                bytes[2] != 'D'.code.toByte() || bytes[3] != 'F'.code.toByte()
            ) {
                return@withContext Result.failure(
                    IllegalStateException("El archivo PDF descargado de la base de datos no es válido.")
                )
            }
            Result.success(bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        const val PUBLIC_CONVOCATORIAS_COLLECTION = "convocatorias_publicas"
        const val MAX_PLAZAS_PER_CHUNK = 150
        const val HISTORICAL_MAX_PLAZAS_PER_CHUNK = 100

        fun createMemoryOnlyFirestore(context: Context): FirebaseFirestore {
            val databaseId = context.applicationContext.getString(R.string.firestore_database_id)
            val instance = FirebaseFirestore.getInstance(databaseId)
            try {
                instance.firestoreSettings = FirebaseFirestoreSettings.Builder()
                    .setLocalCacheSettings(memoryCacheSettings {})
                    .build()
            } catch (_: IllegalStateException) {
                // Already started with settings in this process; reuse safely.
            }
            return instance
        }

        fun docIdForSha(sha256: String): String {
            val clean = sha256.lowercase().replace(Regex("[^a-z0-9_-]"), "")
            return "conv_${clean.take(24).ifBlank { "doc" }}"
        }
    }
}
