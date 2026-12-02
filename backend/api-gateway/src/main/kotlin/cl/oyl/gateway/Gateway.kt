package cl.oyl.gateway

import java.net.ConnectException
import org.slf4j.LoggerFactory
import org.springframework.boot.webflux.error.ErrorWebExceptionHandler
import org.springframework.cloud.gateway.filter.GatewayFilterChain
import org.springframework.cloud.gateway.filter.GlobalFilter
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.core.io.buffer.DataBuffer
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono

/** Registra cada petición que pasa por el gateway (útil en la demo: muestra método, ruta, estado y tiempo). */
@Component
class RequestLogFilter : GlobalFilter, Ordered {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun filter(exchange: ServerWebExchange, chain: GatewayFilterChain): Mono<Void> {
        val start = System.nanoTime()
        val req = exchange.request
        return chain.filter(exchange).doFinally {
            val ms = (System.nanoTime() - start) / 1_000_000
            log.info("{} {} -> {} ({} ms)", req.method, req.uri.path, exchange.response.statusCode?.value(), ms)
        }
    }

    override fun getOrder() = Ordered.HIGHEST_PRECEDENCE
}

/**
 * Errores del propio gateway en JSON `{code, message}` (mismo formato que los microservicios):
 * ruta inexistente → 404, microservicio caído o sin instancias en Eureka → 503.
 */
@Component
@Order(-2)
class JsonGatewayErrorHandler : ErrorWebExceptionHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun handle(exchange: ServerWebExchange, ex: Throwable): Mono<Void> {
        val (status, code, message) = classify(ex)
        if (status.is5xxServerError) log.warn("{} {}: {}", exchange.request.method, exchange.request.uri.path, ex.message)
        val res = exchange.response
        if (res.isCommitted) return Mono.error(ex)
        res.statusCode = status
        res.headers.contentType = MediaType.APPLICATION_JSON
        val json = """{"code":"$code","message":"$message"}"""
        val buffer: DataBuffer = res.bufferFactory().wrap(json.toByteArray(Charsets.UTF_8))
        return res.writeWith(Mono.just(buffer))
    }

    companion object {
        fun classify(ex: Throwable): Triple<HttpStatus, String, String> {
            val root = generateSequence(ex) { it.cause }.last()
            return when {
                ex is ResponseStatusException && ex.statusCode.value() == 404 ->
                    Triple(HttpStatus.NOT_FOUND, "NOT_FOUND", "Ruta no encontrada en el API Gateway")
                ex is ResponseStatusException && ex.statusCode.value() == 503 ->
                    Triple(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE", "El microservicio no está disponible (aún no se registra en Eureka)")
                root is ConnectException || ex is ConnectException ->
                    Triple(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE", "El microservicio no responde")
                ex is ResponseStatusException && ex.statusCode.value() == 504 ->
                    Triple(HttpStatus.GATEWAY_TIMEOUT, "GATEWAY_TIMEOUT", "El microservicio tardó demasiado en responder")
                ex is ResponseStatusException ->
                    Triple(HttpStatus.resolve(ex.statusCode.value()) ?: HttpStatus.BAD_GATEWAY, "GATEWAY_ERROR", "Error en el API Gateway")
                else -> Triple(HttpStatus.BAD_GATEWAY, "GATEWAY_ERROR", "Error en el API Gateway")
            }
        }
    }
}
