package cl.oyl.frutossecos.data.remote

import cl.oyl.frutossecos.data.remote.dto.ErrorDto
import cl.oyl.frutossecos.data.remote.dto.StockIssueDto
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import retrofit2.Response

/** Origen de un fallo remoto. Solo NETWORK y TIMEOUT significan "sin conexión". */
enum class ErrorKind { NETWORK, TIMEOUT, HTTP, PARSE }

/**
 * Error de una llamada Retrofit, con el `{code, message, details}` del backend cuando existe.
 * [message] siempre es un texto apto para mostrar al usuario.
 */
class ApiException(
    val kind: ErrorKind,
    val httpCode: Int? = null,
    val code: String? = null,
    override val message: String,
    val details: kotlinx.serialization.json.JsonElement? = null,
    cause: Throwable? = null,
) : Exception(message, cause) {
    val isConnectivity: Boolean get() = kind == ErrorKind.NETWORK || kind == ErrorKind.TIMEOUT

    /** Mensajes por campo de VALIDATION_ERROR (`details` = objeto campo → mensaje). */
    val fieldErrors: Map<String, String>
        get() = (details as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.let { k to it } }?.toMap().orEmpty()

    /** Productos sin stock de STOCK_INSUFICIENTE (`details` = lista de issues). */
    fun stockIssues(json: Json = ApiErrors.json): List<StockIssueDto> =
        (details as? JsonArray)?.mapNotNull { runCatching { json.decodeFromJsonElement<StockIssueDto>(it) }.getOrNull() }.orEmpty()

    /** Texto para la UI: el mensaje del servidor más el detalle de cada campo inválido. */
    val userMessage: String
        get() = if (fieldErrors.isEmpty()) message else fieldErrors.values.distinct().joinToString("\n")
}

object ApiErrors {
    const val NO_CONNECTION = "Sin conexión con el servidor. Intenta más tarde."
    const val TIMEOUT = "El servidor tardó demasiado en responder. Intenta más tarde."
    const val PARSE = "Respuesta inesperada del servidor."

    val json: Json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

    /** Mensaje por defecto según el código HTTP, si el servidor no envió uno. */
    fun defaultMessage(status: Int): String = when (status) {
        400 -> "Datos inválidos"
        401 -> "Debes iniciar sesión nuevamente"
        403 -> "No tienes permiso para esta acción"
        404 -> "Recurso no encontrado"
        409 -> "La operación entra en conflicto con los datos actuales"
        in 500..599 -> "Error en el servidor ($status). Intenta más tarde."
        else -> "Error del servidor ($status)"
    }

    /** Convierte una respuesta HTTP no exitosa en [ApiException] leyendo el cuerpo JSON de error. */
    fun fromResponse(response: Response<*>): ApiException {
        val raw = runCatching { response.errorBody()?.string() }.getOrNull()
        val dto = raw?.takeIf { it.isNotBlank() }?.let { runCatching { json.decodeFromString<ErrorDto>(it) }.getOrNull() }
        return ApiException(
            kind = ErrorKind.HTTP,
            httpCode = response.code(),
            code = dto?.code ?: "HTTP_${response.code()}",
            message = dto?.message?.takeIf { it.isNotBlank() } ?: defaultMessage(response.code()),
            details = dto?.details,
        )
    }

    /** Clasifica una excepción lanzada por Retrofit/OkHttp. */
    fun fromThrowable(t: Throwable): ApiException = when (t) {
        is ApiException -> t
        is SocketTimeoutException -> ApiException(ErrorKind.TIMEOUT, message = TIMEOUT, cause = t)
        is InterruptedIOException -> ApiException(ErrorKind.TIMEOUT, message = TIMEOUT, cause = t)
        is IOException -> ApiException(ErrorKind.NETWORK, message = NO_CONNECTION, cause = t)
        is SerializationException, is IllegalArgumentException ->
            ApiException(ErrorKind.PARSE, code = "PARSE_ERROR", message = PARSE, cause = t)
        else -> ApiException(ErrorKind.PARSE, code = "UNEXPECTED", message = t.message ?: PARSE, cause = t)
    }
}

/**
 * Ejecuta una llamada Retrofit y devuelve el cuerpo, o lanza [ApiException].
 * Para respuestas sin cuerpo (204) usa [apiCallUnit].
 */
suspend fun <T : Any> apiCall(block: suspend () -> Response<T>): T {
    val response = executeRaw(block)
    return response.body() ?: throw ApiException(ErrorKind.PARSE, response.code(), "EMPTY_BODY", ApiErrors.PARSE)
}

suspend fun apiCallUnit(block: suspend () -> Response<Unit>) {
    executeRaw(block)
}

private suspend fun <T> executeRaw(block: suspend () -> Response<T>): Response<T> {
    val response = try {
        block()
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        throw ApiErrors.fromThrowable(t)
    }
    if (!response.isSuccessful) throw ApiErrors.fromResponse(response)
    return response
}
