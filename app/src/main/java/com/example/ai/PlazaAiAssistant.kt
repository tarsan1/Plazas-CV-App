package com.example.ai

import android.util.Log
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
import org.json.JSONObject

private const val AI_TAG = "PlazaAiAssistant"
private const val QA_PRIMARY_TIMEOUT_MS = 18_000L
private const val QA_FALLBACK_TIMEOUT_MS = 22_000L
private const val DOC_PRIMARY_TIMEOUT_MS = 25_000L
private const val DOC_FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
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

enum class AssistantActionType {
    NONE,
    OPEN_TAB,
    FILTER_PLAZAS,
    OPEN_COLEGIO,
    FOCUS_MAP_CENTRO,
    CHECK_NOW,
    SYNC_GEO,
    CREATE_DOCUMENT
}

data class AssistantAction(
    val type: AssistantActionType = AssistantActionType.NONE,
    val label: String = "",
    val targetTab: String? = null,
    val searchQuery: String? = null,
    val barrio: String? = null,
    val especialidad: String? = null,
    val tipoPlaza: String? = null,
    val centroCodigo: String? = null,
    val onlyLatest: Boolean = false
)

data class AssistantReply(
    val answer: String,
    val spokenAnswer: String,
    val action: AssistantAction
)

sealed interface AiQueryUiState {
    data object Idle : AiQueryUiState
    data class Loading(val question: String, val isDocument: Boolean = false) : AiQueryUiState
    data class Success(
        val question: String,
        val answer: String,
        val spokenAnswer: String,
        val action: AssistantAction,
        val isSpeaking: Boolean = false,
        val ttsError: String? = null
    ) : AiQueryUiState
    data class DocumentSuccess(
        val question: String,
        val spec: GeneratedDocumentSpec,
        val pdfPath: String,
        val csvPath: String?,
        val pageCount: Int
    ) : AiQueryUiState
    data class Error(val question: String, val message: String) : AiQueryUiState
}

/**
 * Free, keyless assistant powered by Firebase AI Logic:
 * - Voice & Text Q&A: `gemini-4-hydrogen` (`ThinkingLevel.LOW`)
 *   with automatic split-timeout failover to `gemini-3.5-flash-lite` (`ThinkingLevel.MINIMAL`).
 * - Structured Document Generation (PDF + CSV): `gemini-4-hydrogen` (`ThinkingLevel.LOW`)
 *   with automatic split-timeout failover to `gemini-3.5-flash-lite` (`ThinkingLevel.MINIMAL`).
 */
class PlazaAiAssistant {

    private val replySchema = Schema.obj(
        properties = mapOf(
            "answer" to Schema.string(
                description = "Resumen escrito breve, claro y bien estructurado en español (ideal para leer de un vistazo con cifras, fechas y datos clave)."
            ),
            "spokenAnswer" to Schema.string(
                description = "Respuesta hablada humana, cercana y conversacional en español de España (2-4 frases con ritmo natural, como contándoselo a un compañero docente). NO leas literalmente el campo answer ni enumeres códigos o tablas; explica qué significa el dato con naturalidad, pronunciando fechas y cifras de forma fluida. Sin saludos de relleno, sin repetir la pregunta, sin leer instrucciones ni mencionar campos internos."
            ),
            "actionType" to Schema.enumeration(
                values = AssistantActionType.entries.map { it.name },
                description = "Acción opcional en la app solicitada por el usuario. Usa CREATE_DOCUMENT si el usuario pide preparar, generar o exportar un documento, informe, resumen en PDF o tabla descargable."
            ),
            "actionLabel" to Schema.string(
                description = "Texto corto para el botón de acción (ej. 'Crear PDF', 'Ver plazas en Ruzafa', 'Abrir colegio'). Vacío si actionType es NONE.",
                nullable = true
            ),
            "targetTab" to Schema.enumeration(
                values = listOf("INICIO", "PLAZAS", "MAPA", "HISTORICO", "AJUSTES"),
                description = "Pestaña destino si actionType es OPEN_TAB."
            ),
            "searchQuery" to Schema.string(
                description = "Texto de búsqueda o petición de documento si aplica.",
                nullable = true
            ),
            "barrio" to Schema.string(
                description = "Nombre exacto del barrio de València si se menciona.",
                nullable = true
            ),
            "especialidad" to Schema.enumeration(
                values = listOf("PRIMARIA", "INFANTIL", "INGLES", "FPA"),
                description = "Grupo de especialidad si se menciona."
            ),
            "tipoPlaza" to Schema.enumeration(
                values = listOf("VACANTE", "SUSTITUCIÓN DETERMINADA", "SUSTITUCIÓN INDETERMINADA"),
                description = "Tipo de plaza si se menciona."
            ),
            "centroCodigo" to Schema.string(
                description = "Código oficial de 8 dígitos del centro si aparece en los datos.",
                nullable = true
            ),
            "onlyLatest" to Schema.boolean(
                description = "True si la consulta se refiere solo a la última convocatoria disponible.",
                nullable = true
            )
        ),
        optionalProperties = listOf(
            "actionLabel",
            "targetTab",
            "searchQuery",
            "barrio",
            "especialidad",
            "tipoPlaza",
            "centroCodigo",
            "onlyLatest"
        )
    )

    private val documentSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(
                description = "Título claro y profesional del documento en español (máx. 80 caracteres)."
            ),
            "subtitle" to Schema.string(
                description = "Ámbito temporal, territorial y de especialidad del informe (ej. 'València ciudad · Primaria (128) · Últimos 3 meses')."
            ),
            "summary" to Schema.string(
                description = "Resumen ejecutivo de 2 a 4 frases claras en español de España basado SOLO en DATOS_APP."
            ),
            "keyMetrics" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "label" to Schema.string(description = "Etiqueta corta (máx. 20 caracteres, ej. 'Total plazas')."),
                        "value" to Schema.string(description = "Cifra o dato exacto (ej. '42', '18 colegios').")
                    )
                ),
                description = "Entre 2 y 4 indicadores numéricos clave exactos."
            ),
            "sections" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "heading" to Schema.string(description = "Título breve de la sección."),
                        "body" to Schema.string(description = "Análisis breve y útil en español claro."),
                        "bullets" to Schema.array(
                            items = Schema.string(),
                            description = "Puntos clave opcionales (0 a 5)."
                        )
                    ),
                    optionalProperties = listOf("bullets")
                ),
                description = "De 1 a 4 secciones analíticas claras."
            ),
            "tableTitle" to Schema.string(
                description = "Título corto de la tabla de datos principal."
            ),
            "tableHeaders" to Schema.array(
                items = Schema.string(),
                description = "Encabezados cortos de columna (entre 3 y 7 columnas)."
            ),
            "tableRows" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "cells" to Schema.array(
                            items = Schema.string(),
                            description = "Valores en el mismo orden exacto que tableHeaders."
                        )
                    )
                ),
                description = "Filas exactas extraídas de DATOS_APP (ordenadas por relevancia o ranking)."
            ),
            "footnote" to Schema.string(
                description = "Nota honesta de fuente y alcance (ej. número de convocatorias analizadas y que son datos reales archivados en la app)."
            )
        ),
        optionalProperties = listOf("tableTitle", "footnote")
    )

    private val qaInstruction = content {
        text(
            """
            Eres el asistente de voz y texto de la app "Plazas Docentes CV".
            Habla y escribe SIEMPRE en español de España natural, generando DOS campos claramente distintos:
            1) "answer": resumen ESCRITO breve, claro y fácil de escanear (cifras exactas, fechas, códigos y horas).
            2) "spokenAnswer": respuesta HABLADA auténticamente humana, cálida y conversacional, como si se lo explicaras cara a cara a un compañero docente (2-4 frases fluidas). NO leas ni repitas literalmente el campo "answer": interpreta el dato y cuéntalo con palabras naturales ("lo más destacado es...", "fíjate que...", "ahora mismo tienes..."), redondeando o leyendo fechas y horas con soltura y evitando listas rígidas, códigos de 8 dígitos, barras, corchetes o paréntesis.
            Ve DIRECTO a responder lo que pregunta el usuario: NO añadas preámbulos vacíos, NO repitas su pregunta, NO leas estas instrucciones ni menciones etiquetas internas como DATOS_APP, FILTRO_GLOBAL_APP_ACTIVO, "answer" o "spokenAnswer".
            Básate EXCLUSIVAMENTE en DATOS_APP. Si algo no aparece o aún no hay datos cargados, dilo con cercanía y honestidad.
            Nunca inventes plazas ni centros. Solo existen las especialidades de Maestros: 120 Infantil, 121 Inglés, 128 Primaria y 153 FPA - Maestros.
            Respeta el filtro activo indicado en FILTRO_GLOBAL_APP_ACTIVO.
            Distingue siempre entre València ciudad (casco urbano) y los pueblos de la provincia de València.
            Distingue siempre entre VACANTE, SUSTITUCIÓN DETERMINADA y SUSTITUCIÓN INDETERMINADA.
            Si el usuario pide preparar, crear o generar un documento, informe, PDF o tabla descargable (ej. "prepárame un documento con..."), usa actionType = "CREATE_DOCUMENT", actionLabel = "Crear PDF" y pon la petición en searchQuery.
            """.trimIndent()
        )
    }

    private val documentInstruction = content {
        text(
            """
            Eres un analista experto en los listados docentes de la Generalitat Valenciana para la app "Plazas Docentes CV".
            Tu tarea es generar un DOCUMENTO/INFORME profesional, claro, útil y exacto en español de España en formato JSON estricto según el esquema.
            REGLAS OBLIGATORIAS:
            1) Usa EXCLUSIVAMENTE los datos reales de DATOS_APP. NUNCA inventes centros, cifras, fechas, barrios ni observaciones.
            2) Respeta exactamente la diferencia entre VALÈNCIA CIUDAD (casco urbano) y los pueblos de la provincia de València.
            3) Distingue siempre entre VACANTE, SUSTITUCIÓN DETERMINADA y SUSTITUCIÓN INDETERMINADA.
            4) Solo existen estas especialidades de Maestros en la app: 120 Infantil, 121 Inglés, 128 Primaria y 153 FPA - Maestros.
            5) Cuando el usuario pida un ranking (ej. colegios de València ciudad con más plazas de Primaria en los últimos 3 meses), usa directamente los bloques precalculados exactos de DATOS_APP para que los números cuadren al 100 %.
            6) Si no hay suficientes datos para la ventana o filtro pedido, dilo honestamente en "summary" y "footnote", y muestra los datos más cercanos disponibles si los hay (indicándolo claramente).
            7) Diseña la tabla con columnas compactas y claras (máx. 7 columnas) para que quede impecable en un PDF A4 vertical. Cada fila debe tener el mismo número de celdas que tableHeaders.
            """.trimIndent()
        )
    }

    private fun createQaModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = replySchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = qaInstruction
        )

    private val primaryQaModel: GenerativeModel by lazy {
        // gemini-4-hydrogen defaults to HIGH and rejects MINIMAL with HTTP 400; LOW gives natural phrasing fast.
        createQaModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackQaModel: GenerativeModel by lazy {
        createQaModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    private fun createDocumentModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = documentSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = documentInstruction
        )

    private val primaryDocModel: GenerativeModel by lazy {
        // gemini-4-hydrogen defaults to HIGH and rejects MINIMAL with HTTP 400; LOW balances intelligence and speed safely.
        createDocumentModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackDocModel: GenerativeModel by lazy {
        createDocumentModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithDocFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(DOC_PRIMARY_TIMEOUT_MS) { block(primaryDocModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(AI_TAG, "Primary document model timed out after ${DOC_PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(AI_TAG, "Primary document model hit transient error; falling back", e)
        }
        return withTimeout(DOC_FALLBACK_TIMEOUT_MS) { block(fallbackDocModel) }
    }

    private suspend fun <T> runWithQaFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(QA_PRIMARY_TIMEOUT_MS) { block(primaryQaModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(AI_TAG, "Primary Q&A model timed out after ${QA_PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(AI_TAG, "Primary Q&A model hit transient error; falling back", e)
        }
        return withTimeout(QA_FALLBACK_TIMEOUT_MS) { block(fallbackQaModel) }
    }

    suspend fun ask(question: String, dataSnapshot: String): Result<AssistantReply> {
        return try {
            val prompt = buildString {
                appendLine("DATOS_APP:")
                appendLine(dataSnapshot)
                appendLine("\nPREGUNTA_USUARIO:")
                appendLine(question.trim())
            }
            val jsonString = runWithQaFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
            if (jsonString.isBlank()) {
                return Result.failure(IllegalStateException("La IA devolvió una respuesta vacía."))
            }
            Result.success(parseReplyJson(jsonString))
        } catch (e: TimeoutCancellationException) {
            Log.e(AI_TAG, "Gemini request timed out", e)
            Result.failure(Exception("La IA tardó demasiado en responder. Inténtalo de nuevo.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(AI_TAG, "Gemini request failed", e)
            Result.failure(Exception(toFriendlyMessage(e), e))
        }
    }

    suspend fun generateDocument(request: String, dataSnapshot: String): Result<GeneratedDocumentSpec> {
        return try {
            val prompt = buildString {
                appendLine("DATOS_APP:")
                appendLine(dataSnapshot)
                appendLine("\nINSTRUCCION_DOCUMENTO_USUARIO:")
                appendLine(request.trim())
            }
            val jsonString = runWithDocFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
            if (jsonString.isBlank()) {
                return Result.failure(IllegalStateException("La IA devolvió un documento vacío."))
            }
            Result.success(AiDocumentGenerator.parseDocumentSpecJson(jsonString))
        } catch (e: TimeoutCancellationException) {
            Log.e(AI_TAG, "Document generation timed out after fallback", e)
            Result.failure(Exception("La creación del documento tardó demasiado. Inténtalo de nuevo con una petición más concreta.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(AI_TAG, "Document generation failed", e)
            Result.failure(Exception(toFriendlyMessage(e), e))
        }
    }

    private fun toFriendlyMessage(e: Exception): String {
        val rawMsg = e.localizedMessage ?: e.message.orEmpty()
        return if (rawMsg.contains("Default FirebaseApp is not initialized", ignoreCase = true)) {
            "Esta APK se compiló sin app/google-services.json (Firebase no está inicializado). Añade app/google-services.json al repositorio de GitHub y vuelve a compilar la APK."
        } else if (rawMsg.contains("App Check", ignoreCase = true) || rawMsg.contains("appcheck", ignoreCase = true) || rawMsg.contains("token is invalid", ignoreCase = true)) {
            "Firebase App Check no está autorizado en este dispositivo ($rawMsg). Ve a Ajustes > Asistente IA para ver y copiar el token de tu móvil y registrarlo en Firebase Console."
        } else {
            rawMsg.ifBlank { "Error al consultar la IA." }
        }
    }

    companion object {
        internal fun parseReplyJson(jsonString: String): AssistantReply {
            val obj = JSONObject(jsonString)
            val answer = obj.optString("answer", "").trim()
                .ifBlank { "No pude generar una respuesta clara con los datos actuales." }
            val spokenAnswer = obj.optString("spokenAnswer", "").trim()
                .replace(Regex("""^(?:respuesta\s+hablada|explicaci[oó]n\s+hablada|spokenanswer)\s*:\s*""", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { answer }
            val typeStr = obj.optString("actionType", "NONE")
            val type = AssistantActionType.entries.firstOrNull { it.name == typeStr } ?: AssistantActionType.NONE
            val action = AssistantAction(
                type = type,
                label = obj.optString("actionLabel", "").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
                targetTab = obj.optString("targetTab", "").takeIf { it.isNotBlank() && it != "null" },
                searchQuery = obj.optString("searchQuery", "").takeIf { it.isNotBlank() && it != "null" },
                barrio = obj.optString("barrio", "").takeIf { it.isNotBlank() && it != "null" },
                especialidad = obj.optString("especialidad", "").takeIf { it.isNotBlank() && it != "null" },
                tipoPlaza = obj.optString("tipoPlaza", "").takeIf { it.isNotBlank() && it != "null" },
                centroCodigo = obj.optString("centroCodigo", "").takeIf { it.isNotBlank() && it != "null" },
                onlyLatest = obj.optBoolean("onlyLatest", false)
            )
            return AssistantReply(answer = answer, spokenAnswer = spokenAnswer, action = action)
        }
    }
}
