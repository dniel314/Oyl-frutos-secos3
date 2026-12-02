package cl.oyl.common.error

import jakarta.servlet.RequestDispatcher
import jakarta.servlet.http.HttpServletRequest
import org.springframework.boot.webmvc.error.ErrorController
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** Reemplaza la página /error de Spring: siempre JSON `{code, message}` (y /error es público). */
@RestController
class JsonErrorController : ErrorController {
    @RequestMapping("/error")
    fun error(request: HttpServletRequest): ResponseEntity<ErrorResponse> {
        val code = (request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE) as? Int) ?: 500
        val status = HttpStatus.resolve(code) ?: HttpStatus.INTERNAL_SERVER_ERROR
        return ResponseEntity.status(status).body(ErrorResponse(codeFor(status), messageFor(status)))
    }

    companion object {
        fun codeFor(status: HttpStatus) = when (status) {
            HttpStatus.UNAUTHORIZED -> "UNAUTHORIZED"
            HttpStatus.FORBIDDEN -> "FORBIDDEN"
            HttpStatus.NOT_FOUND -> "NOT_FOUND"
            HttpStatus.BAD_REQUEST -> "BAD_REQUEST"
            else -> if (status.is5xxServerError) "INTERNAL_ERROR" else status.name
        }

        fun messageFor(status: HttpStatus) = when (status) {
            HttpStatus.UNAUTHORIZED -> "Debes iniciar sesión"
            HttpStatus.FORBIDDEN -> "No tienes permiso para este recurso"
            HttpStatus.NOT_FOUND -> "Recurso no encontrado"
            HttpStatus.BAD_REQUEST -> "Petición inválida"
            else -> if (status.is5xxServerError) "Error interno del servidor" else status.reasonPhrase
        }
    }
}
