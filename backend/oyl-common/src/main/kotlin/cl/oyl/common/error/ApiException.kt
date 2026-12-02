package cl.oyl.common.error

import org.springframework.http.HttpStatus

/** Cuerpo de TODA respuesta de error del backend: la app lo lee para mostrar el mensaje real. */
data class ErrorResponse(val code: String, val message: String, val details: Any? = null)

/** Error de negocio con estado HTTP, código estable (para la app) y mensaje en español. */
open class ApiException(
    val status: HttpStatus,
    val code: String,
    override val message: String,
    val details: Any? = null,
) : RuntimeException(message)

class NotFoundException(what: String) : ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "$what no encontrado")

class BadRequestException(code: String, message: String) : ApiException(HttpStatus.BAD_REQUEST, code, message)

class ConflictException(code: String, message: String, details: Any? = null) :
    ApiException(HttpStatus.CONFLICT, code, message, details)

class ForbiddenException : ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "No tienes permiso para este recurso")

class ServiceUnavailableException(service: String) :
    ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE", "El servicio $service no está disponible")
