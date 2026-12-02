package cl.oyl.common.error

import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.security.access.AccessDeniedException
import org.springframework.web.HttpMediaTypeNotSupportedException
import org.springframework.web.HttpRequestMethodNotSupportedException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.multipart.support.MissingServletRequestPartException
import org.springframework.web.servlet.resource.NoResourceFoundException

/**
 * Convierte cualquier excepción en JSON `{code, message, details}`.
 * Antes, un JSON mal formado terminaba en /error (no permitido) y la app recibía 401 vacío.
 */
@RestControllerAdvice
class GlobalExceptionHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    private fun body(status: HttpStatus, code: String, message: String, details: Any? = null) =
        ResponseEntity.status(status).body(ErrorResponse(code, message, details))

    @ExceptionHandler(ApiException::class)
    fun api(e: ApiException) = body(e.status, e.code, e.message, e.details)

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun invalid(e: MethodArgumentNotValidException) = body(
        HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Datos inválidos",
        e.bindingResult.fieldErrors.associate { it.field to (it.defaultMessage ?: "inválido") },
    )

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun unreadable(e: HttpMessageNotReadableException) =
        body(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "El cuerpo de la petición no es un JSON válido o le faltan campos")

    @ExceptionHandler(MethodArgumentTypeMismatchException::class, MissingServletRequestParameterException::class, MissingServletRequestPartException::class)
    fun badParam(e: Exception) = body(HttpStatus.BAD_REQUEST, "BAD_REQUEST", "Parámetro inválido o faltante")

    @ExceptionHandler(HttpRequestMethodNotSupportedException::class)
    fun method(e: HttpRequestMethodNotSupportedException) = body(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "Método no permitido")

    @ExceptionHandler(HttpMediaTypeNotSupportedException::class)
    fun media(e: HttpMediaTypeNotSupportedException) =
        body(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "Tipo de contenido no soportado (usa application/json)")

    @ExceptionHandler(NoResourceFoundException::class)
    fun notFound(e: NoResourceFoundException) = body(HttpStatus.NOT_FOUND, "NOT_FOUND", "Recurso no encontrado")

    @ExceptionHandler(AccessDeniedException::class)
    fun denied(e: AccessDeniedException) = body(HttpStatus.FORBIDDEN, "FORBIDDEN", "No tienes permiso para este recurso")

    @ExceptionHandler(DataIntegrityViolationException::class)
    fun integrity(e: DataIntegrityViolationException) = body(HttpStatus.CONFLICT, "CONFLICT", "El dato ya existe o viola una restricción")

    @ExceptionHandler(Exception::class)
    fun unexpected(e: Exception): ResponseEntity<ErrorResponse> {
        log.error("Error no controlado", e)
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Error interno del servidor")
    }
}
