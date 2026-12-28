package com.example.ai

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val AI_TAG = "PlazaAiAssistant"
private const val AI_TIMEOUT_MS = 30_000L

enum class AssistantActionType {
    NONE,
    OPEN_TAB,
    FILTER_PLAZAS,
    OPEN_COLEGIO,
    FOCUS_MAP_CENTRO,
    CHECK_NOW,
    SYNC_GEO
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
    data class Loading(val question: String) : AiQueryUiState
    data class Success(
        val question: String,
        val answer: String,
        val spokenAnswer: String,
        val action: AssistantAction,
        val isSpeaking: Boolean = false,
        val ttsError: String? = null
    ) : AiQueryUiState
    data class Error(val question: String, val message: String) : AiQueryUiState
}

/**
 * Fast, free, keyless assistant powered by Firebase AI Logic (`gemini-3.5-flash-lite`, `ThinkingLevel.MINIMAL`).
 * Uses structured JSON schema output so the assistant answers accurately in Spanish and can trigger real app actions.
 */
class PlazaAiAssistant {

    private val replySchema = Schema.obj(
        properties = mapOf(
            "answer" to Schema.string(
                description = "Resumen escrito breve, claro y bien estructurado en español (ideal para leer de un vistazo con cifras, fechas y datos clave)."
            ),
            "spokenAnswer" to Schema.string(
                description = "Explicación hablada DIFERENTE al resumen escrito: más humana, cercana, conversacional y natural en español de España, sin limitarse a leer el resumen literal ni listas rígidas (2-4 frases fluidas)."
            ),
            "actionType" to Schema.enumeration(
                values = AssistantActionType.entries.map { it.name },
                description = "Acción opcional en la app solicitada por el usuario o útil como acceso rápido."
            ),
            "actionLabel" to Schema.string(
                description = "Texto corto para el botón de acción (ej. 'Ver plazas en Ruzafa', 'Abrir colegio'). Vacío si actionType es NONE.",
                nullable = true
            ),
            "targetTab" to Schema.enumeration(
                values = listOf("INICIO", "PLAZAS", "MAPA", "HISTORICO", "AJUSTES"),
                description = "Pestaña destino si actionType es OPEN_TAB."
            ),
            "searchQuery" to Schema.string(
                description = "Texto de búsqueda si el usuario pide buscar un centro o localidad.",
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

    private val model: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = replySchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = content {
                text(
                    """
                    Eres el asistente de voz y texto de la app "Plazas Docentes CV".
                    Responde SIEMPRE en español de España, generando DOS campos distintos:
                    1) "answer": un resumen ESCRITO conciso y fácil de escanear (puedes usar datos concretos, fechas, códigos y horas).
                    2) "spokenAnswer": una explicación HABLADA más humana, natural y cercana, como si se lo contaras en persona a un compañero docente en España. NO leas literalmente el resumen escrito ni enumeres símbolos o corchetes; explica la idea principal y los datos útiles de forma fluida en 2-4 frases.
                    Basarás TODAS tus cifras, fechas, centros, barrios y observaciones EXCLUSIVAMENTE en el bloque DATOS_APP recibido.
                    Si un dato no aparece o aún no hay convocatorias descargadas, dilo con honestidad y sugiere pulsar "Comprobar ahora" o importar un PDF.
                    Nunca inventes plazas ni centros. Solo existen las 4 especialidades de Maestros: 120 Infantil, 121 Inglés, 128 Primaria y 153 FPA - Maestros.
                    Distingue siempre entre VACANTE, SUSTITUCIÓN DETERMINADA y SUSTITUCIÓN INDETERMINADA.
                    Si el usuario pide una acción ("abre el mapa", "muéstrame plazas de Ruzafa", "comprueba ahora", "sincroniza colegios", "abre el historial del CEIP..."), rellena actionType y los campos opcionales correspondientes junto con un actionLabel breve.
                    """.trimIndent()
                )
            }
        )
    }

    suspend fun ask(question: String, dataSnapshot: String): Result<AssistantReply> {
        return try {
            val prompt = buildString {
                appendLine("DATOS_APP:")
                appendLine(dataSnapshot)
                appendLine("\nPREGUNTA_USUARIO:")
                appendLine(question.trim())
            }
            val jsonString = withTimeout(AI_TIMEOUT_MS) {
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
            Result.failure(Exception(e.localizedMessage ?: "Error al consultar la IA.", e))
        }
    }

    companion object {
        internal fun parseReplyJson(jsonString: String): AssistantReply {
            val obj = JSONObject(jsonString)
            val answer = obj.optString("answer", "").trim()
                .ifBlank { "No pude generar una respuesta clara con los datos actuales." }
            val spokenAnswer = obj.optString("spokenAnswer", "").trim()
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
