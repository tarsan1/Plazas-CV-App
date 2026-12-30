package com.example.ai

import android.util.Log
import com.example.data.cloud.AiAnalyzedDocument
import com.example.data.cloud.HistoricalUrlEntry
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private const val HIST_AI_TAG = "HistoricalPdfAi"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

/**
 * Analyzes official GVA historical adjudication PDFs using Firebase AI Logic (no API key required).
 * Primary model: gemini-4-hydrogen (ThinkingLevel.LOW) with automatic failover to
 * gemini-3.5-flash-lite (ThinkingLevel.MINIMAL).
 */
class HistoricalPdfAiAnalyzer {

    private val metadataSchema = Schema.obj(
        properties = mapOf(
            "esMaestros" to Schema.boolean(
                description = "True si el documento pertenece o contiene puestos del Cuerpo de Maestros. False si es exclusivamente Secundaria, FP, EOI u otro cuerpo distinto."
            ),
            "cuerpoDocente" to Schema.string(
                description = "Cuerpo docente detectado (ej. 'CUERPO DE MAESTROS', 'SECUNDARIA', 'VARIOS - INCLUYE MAESTROS')."
            ),
            "tipoProcedimiento" to Schema.enumeration(
                values = listOf("CONTINUA", "DIFICIL_COBERTURA", "DEFINITIVA", "OTRO"),
                description = "Tipo de procedimiento oficial."
            ),
            "tipoDocumento" to Schema.enumeration(
                values = listOf(
                    "PUESTOS_PROVISIONALES",
                    "ADJUDICACION_MAESTROS",
                    "PARTICIPANTES",
                    "PUESTOS_DEFINITIVOS",
                    "ANEXO_ADJUDICACION",
                    "OTRO"
                ),
                description = "Tipo exacto del documento."
            ),
            "caracter" to Schema.enumeration(
                values = listOf("PROVISIONAL", "DEFINITIVO", "NO_ESPECIFICADO"),
                description = "Carácter del documento; no mezclar provisional y definitivo."
            ),
            "fechaAdjudicacion" to Schema.string(
                description = "Fecha efectiva de adjudicación en formato YYYY-MM-DD si aparece."
            ),
            "fechaPublicacion" to Schema.string(
                description = "Fecha de publicación en formato YYYY-MM-DD si aparece."
            ),
            "titulo" to Schema.string(
                description = "Título oficial breve y claro en español (máx. 140 caracteres)."
            ),
            "resumen" to Schema.string(
                description = "Resumen de 1 a 3 frases sobre el contenido real del PDF (máx. 400 caracteres)."
            ),
            "notaValidacion" to Schema.string(
                description = "Discrepancias de fecha, avisos de suspensión (p. ej. DANA) o incidencias observadas. Vacío si todo cuadra."
            ),
            "filas" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "especialidadCodigo" to Schema.string(description = "Código oficial de especialidad (ej. 120, 121, 128, 153 o el de Maestros que aparezca)."),
                        "especialidadNombre" to Schema.string(description = "Nombre de la especialidad."),
                        "lloc" to Schema.string(description = "Código de puesto (lloc) si aparece."),
                        "nombrePuesto" to Schema.string(description = "Denominación del puesto."),
                        "centroCodigo" to Schema.string(description = "Código de 8 dígitos del centro."),
                        "centroNombre" to Schema.string(description = "Nombre del centro educativo."),
                        "localidad" to Schema.string(description = "Localidad."),
                        "provincia" to Schema.string(description = "Provincia (València, Alacant o Castelló)."),
                        "jornada" to Schema.string(description = "COMPLETA o PARCIAL o vacío."),
                        "horas" to Schema.double(description = "Horas semanales numéricas (0 si no consta)."),
                        "tipoPlaza" to Schema.string(description = "VACANTE, SUSTITUCIÓN DETERMINADA, SUSTITUCIÓN INDETERMINADA u otro texto oficial."),
                        "fueAdjudicada" to Schema.boolean(description = "True si la plaza figura como adjudicada o asignada en el listado (sin incluir ningún nombre ni DNI). False en listados de puestos ofertados."),
                        "numeroOrden" to Schema.string(description = "Número de orden o posición anónimo si aparece."),
                        "situacionPlaza" to Schema.enumeration(
                            values = listOf("OFERTADA", "ADJUDICADA", "NO_ADJUDICADA", "DESIERTA", "RETIRADA"),
                            description = "Estado anónimo de la plaza en este documento."
                        ),
                        "observaciones" to Schema.string(description = "Observaciones oficiales de la plaza (sin nombres propios, apellidos, DNI, NIF ni NIE).")
                    ),
                    optionalProperties = listOf(
                        "nombrePuesto", "centroCodigo", "localidad", "provincia",
                        "jornada", "horas", "tipoPlaza", "fueAdjudicada",
                        "numeroOrden", "situacionPlaza", "observaciones"
                    )
                ),
                description = "Solo si el documento NO es un pue_prov ya extraído: lista estructurada de filas de Maestros presentes en el fragmento proporcionado. Si no se piden filas, devolver lista vacía []."
            )
        ),
        optionalProperties = listOf("notaValidacion", "filas")
    )

    private val systemPrompt = content {
        text(
            """
            Eres un analista documental experto en adjudicaciones docentes de la Generalitat Valenciana (GVA), especializado exclusivamente en el CUERPO DE MAESTROS.
            Analiza el texto real extraído del PDF que se te entrega y devuelve ÚNICAMENTE el JSON estricto del esquema.
            REGLAS OBLIGATORIAS:
            1. NO inventes ni reconstruyas datos, fechas, plazas ni códigos. Usa SOLO lo que aparezca en el texto del PDF.
            2. PRIVACIDAD OBLIGATORIA: PROHIBIDO devolver nombres, apellidos, DNI, NIF, NIE o cualquier dato personal de docentes en ningún campo (ni en resumen, ni en observaciones, ni en filas). Usa los listados de adjudicación/participantes ÚNICAMENTE para indicar de forma anónima si la plaza fue adjudicada (fueAdjudicada = true, situacionPlaza = ADJUDICADA) o quedó sin cubrir (NO_ADJUDICADA / DESIERTA / RETIRADA / OFERTADA).
            3. Distingue estrictamente documentos PROVISIONALES de DEFINITIVOS.
            4. Si el PDF trata exclusivamente de Secundaria u otros cuerpos distintos de Maestros, marca esMaestros = false. Si es un procedimiento de difícil cobertura (aunque sea de Maestros), marca tipoProcedimiento = DIFICIL_COBERTURA para excluirlo.
            5. Si el PDF contiene menciones a suspensión (p. ej. DANA), correcciones o discrepancia entre la fecha del nombre de archivo y el interior, anótalo en notaValidacion.
            6. Conserva las fechas en formato YYYY-MM-DD cuando sean legibles.
            7. Cuando se te pida extraer filas, incluye únicamente registros anónimos del Cuerpo de Maestros que aparezcan literalmente en el fragmento.
            """.trimIndent()
        )
    }

    private fun createModel(name: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = name,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = metadataSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = systemPrompt
        )

    private val primaryModel by lazy {
        createModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackModel by lazy {
        createModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private fun isTransient(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) || TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(HIST_AI_TAG, "Primary model timed out; failing over to flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransient(e)) throw e
            Log.w(HIST_AI_TAG, "Primary model transient error; failing over to flash-lite", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun analyzeDocument(
        entry: HistoricalUrlEntry,
        sampleText: String,
        extractRowsWithAi: Boolean
    ): AiAnalyzedDocument {
        val clipped = sampleText.take(18_000)
        val prompt = buildString {
            appendLine("Archivo: ${entry.fileName}")
            appendLine("URL original: ${entry.url}")
            appendLine("Fecha declarada en recopilación: ${entry.declaredDate}")
            appendLine("Tipo declarado en recopilación: ${entry.procedure} / ${entry.docType} / ${entry.caracter}")
            if (entry.note.isNotBlank()) {
                appendLine("Nota previa a verificar: ${entry.note}")
            }
            if (extractRowsWithAi) {
                appendLine("INSTRUCCIÓN: Extrae en el array 'filas' los registros del Cuerpo de Maestros que aparezcan literalmente en el texto.")
            } else {
                appendLine("INSTRUCCIÓN: Las filas ya se han extraído de forma determinista completa; devuelve 'filas': [] y céntrate en validar cuerpo, fechas, tipo de procedimiento, carácter, título, resumen y notas de validación.")
            }
            appendLine()
            appendLine("TEXTO EXTRAÍDO DEL PDF:")
            appendLine(clipped)
        }

        val jsonText = runWithFallback { model ->
            val buf = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) buf.append(delta)
            }
            buf.toString()
        }

        if (jsonText.isBlank()) {
            throw IllegalStateException("La IA devolvió una respuesta vacía para ${entry.fileName}.")
        }

        val json = JSONObject(jsonText)
        val rows = parseRowsArray(json.optJSONArray("filas"), entry, json)
        return AiAnalyzedDocument(
            esMaestros = json.optBoolean("esMaestros", true),
            cuerpoDocente = json.optString("cuerpoDocente", "CUERPO DE MAESTROS").trim().ifBlank { "CUERPO DE MAESTROS" },
            tipoProcedimiento = json.optString("tipoProcedimiento", entry.procedure).trim().ifBlank { entry.procedure },
            tipoDocumento = json.optString("tipoDocumento", entry.docType).trim().ifBlank { entry.docType },
            caracter = json.optString("caracter", entry.caracter).trim().ifBlank { entry.caracter },
            fechaAdjudicacion = json.optString("fechaAdjudicacion", entry.declaredDate).trim().ifBlank { entry.declaredDate },
            fechaPublicacion = json.optString("fechaPublicacion", entry.declaredDate).trim().ifBlank { entry.declaredDate },
            titulo = sanitizeNoPii(json.optString("titulo", "${entry.docType} ${entry.declaredDate}").trim()).take(140),
            resumen = sanitizeNoPii(json.optString("resumen", "").trim()).take(400),
            notaValidacion = sanitizeNoPii(json.optString("notaValidacion", entry.note).trim()).take(400),
            extractedRows = rows
        )
    }

    private fun parseRowsArray(
        arr: JSONArray?,
        entry: HistoricalUrlEntry,
        meta: JSONObject
    ): List<Map<String, Any>> {
        if (arr == null || arr.length() == 0) return emptyList()
        val effDate = meta.optString("fechaAdjudicacion", entry.declaredDate).ifBlank { entry.declaredDate }
        val pubDate = meta.optString("fechaPublicacion", effDate).ifBlank { effDate }
        val proc = meta.optString("tipoProcedimiento", entry.procedure).ifBlank { entry.procedure }
        val docType = meta.optString("tipoDocumento", entry.docType).ifBlank { entry.docType }
        val caracter = meta.optString("caracter", entry.caracter).ifBlank { entry.caracter }
        val cuerpo = meta.optString("cuerpoDocente", "CUERPO DE MAESTROS").ifBlank { "CUERPO DE MAESTROS" }

        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val specCode = obj.optString("especialidadCodigo", "").trim().uppercase()
                val lloc = obj.optString("lloc", "").trim()
                val centroCod = obj.optString("centroCodigo", "").trim()
                val centroNom = obj.optString("centroNombre", "").trim()
                val horas = obj.optDouble("horas", 0.0).takeIf { !it.isNaN() && it >= 0.0 } ?: 0.0
                val jornadaRaw = obj.optString("jornada", "").trim().uppercase()
                val jornada = when {
                    jornadaRaw.contains("PARC") -> "PARCIAL"
                    jornadaRaw.contains("COMP") -> "COMPLETA"
                    horas in 0.5..22.9 -> "PARCIAL"
                    horas >= 23.0 -> "COMPLETA"
                    else -> ""
                }
                val tipoPlaza = obj.optString("tipoPlaza", "").trim().uppercase().ifBlank { "NO ESPECIFICADO" }
                val espGrupo = when (specCode) {
                    "120" -> "INFANTIL"
                    "121" -> "INGLES"
                    "128" -> "PRIMARIA"
                    "153" -> "FPA"
                    else -> "MAESTROS_$specCode"
                }
                val dedupKey = listOf(effDate, docType, caracter, specCode, centroCod.ifBlank { centroNom }, lloc, obj.optString("numeroOrden", ""), i.toString())
                    .joinToString("|")

                add(
                    mapOf<String, Any>(
                        "dedupKey" to dedupKey,
                        "especialidadGrupo" to espGrupo,
                        "especialidadCodigo" to specCode,
                        "especialidadNombre" to obj.optString("especialidadNombre", "").trim(),
                        "cuerpo" to cuerpo,
                        "provincia" to obj.optString("provincia", "").trim(),
                        "localidad" to obj.optString("localidad", "").trim(),
                        "pedania" to "",
                        "centroCodigo" to centroCod,
                        "centroNombre" to centroNom,
                        "lloc" to lloc,
                        "nombrePuesto" to obj.optString("nombrePuesto", "").trim(),
                        "jornada" to jornada,
                        "horasRaw" to if (horas > 0.0) "$horas h" else "",
                        "horas" to horas,
                        "horasInferidaCompleta" to (horas == 0.0 && jornada == "COMPLETA"),
                        "reqLing" to "",
                        "itinerante" to false,
                        "itineranteDetalleJson" to "[]",
                        "observaciones" to sanitizeNoPii(obj.optString("observaciones", "").trim()),
                        "tipoPlaza" to tipoPlaza,
                        "esSustitucionConfirmada" to (tipoPlaza.contains("SUSTITU") || tipoPlaza.contains("SUBSTITU")),
                        "fueAdjudicada" to obj.optBoolean(
                            "fueAdjudicada",
                            docType == "ADJUDICACION_MAESTROS" || docType == "PARTICIPANTES" || docType == "ANEXO_ADJUDICACION"
                        ),
                        "esAnonimizado" to true,
                        "numeroOrden" to obj.optString("numeroOrden", "").trim(),
                        "situacionPlaza" to obj.optString("situacionPlaza", "").trim().uppercase().ifBlank {
                            if (docType == "ADJUDICACION_MAESTROS" || docType == "PARTICIPANTES" || docType == "ANEXO_ADJUDICACION") {
                                "ADJUDICADA"
                            } else {
                                "OFERTADA"
                            }
                        },
                        "tipoProcedimiento" to proc,
                        "tipoDocumento" to docType,
                        "caracter" to caracter,
                        "fechaAdjudicacion" to effDate,
                        "fechaPublicacion" to pubDate,
                        "urlOriginal" to entry.url,
                        "nombreArchivo" to entry.fileName,
                        "pdfPage" to 0,
                        "pdfRowNumber" to (i + 1)
                    )
                )
            }
        }
    }

    private fun sanitizeNoPii(text: String): String =
        text.replace(DNI_NIE_REGEX, "[redacted]").trim()

    companion object {
        private val DNI_NIE_REGEX = Regex("\\b[XYZxyz]?\\d{7,8}[A-Za-z]\\b|\\b[A-Za-z]\\d{7}[A-Za-z0-9]\\b")
    }
}
