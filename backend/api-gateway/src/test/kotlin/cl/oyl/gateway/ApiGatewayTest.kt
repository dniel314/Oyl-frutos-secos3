package cl.oyl.gateway

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlin.test.assertEquals
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.cloud.gateway.support.NotFoundException
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.web.server.ResponseStatusException

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiGatewayTest(@LocalServerPort private val port: Int) {
    private val client by lazy { WebTestClient.bindToServer().baseUrl("http://localhost:$port").build() }

    companion object {
        /** "Microservicio" falso que responde lo que recibió, para comprobar el enrutamiento. */
        private val stub: HttpServer = HttpServer.create(InetSocketAddress(0), 0).apply {
            createContext("/") { ex ->
                val body = """{"path":"${ex.requestURI.path}","method":"${ex.requestMethod}","auth":"${ex.requestHeaders.getFirst("Authorization") ?: ""}"}"""
                val status = if (ex.requestURI.path == "/api/v1/auth/register") 201 else 200
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(status, body.toByteArray().size.toLong())
                ex.responseBody.use { it.write(body.toByteArray()) }
            }
            start()
        }
        private val deadPort = ServerSocket(0).use { it.localPort }

        @JvmStatic
        @DynamicPropertySource
        fun props(r: DynamicPropertyRegistry) {
            val up = "http://localhost:${stub.address.port}"
            r.add("MS_USUARIOS_URI") { up }
            r.add("MS_PRODUCTOS_URI") { up }
            r.add("MS_VENTAS_URI") { up }
            r.add("MS_NOTIFICACIONES_URI") { "http://localhost:$deadPort" }
            r.add("eureka.client.enabled") { "false" }
            r.add("spring.cloud.discovery.enabled") { "false" }
        }

        @JvmStatic
        @AfterAll
        fun stop() = stub.stop(0)
    }

    @Test
    fun `enruta auth, productos y ventas conservando metodo, ruta y token`() {
        client.post().uri("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).bodyValue("{}").exchange()
            .expectStatus().isCreated.expectBody().jsonPath("$.path").isEqualTo("/api/v1/auth/register")
        client.get().uri("/api/v1/products?q=almendras").exchange()
            .expectStatus().isOk.expectBody().jsonPath("$.path").isEqualTo("/api/v1/products")
        client.patch().uri("/api/v1/orders/5/status").header("Authorization", "Bearer abc").exchange()
            .expectStatus().isOk.expectBody().jsonPath("$.method").isEqualTo("PATCH").jsonPath("$.auth").isEqualTo("Bearer abc")
    }

    @Test
    fun `rutas internas o desconocidas dan 404 json y servicio caido 503 json`() {
        client.get().uri("/internal/users/admins").exchange()
            .expectStatus().isNotFound.expectBody().jsonPath("$.code").isEqualTo("NOT_FOUND")
        client.get().uri("/api/v1/notifications").exchange()
            .expectStatus().isEqualTo(HttpStatus.SERVICE_UNAVAILABLE).expectBody().jsonPath("$.code").isEqualTo("SERVICE_UNAVAILABLE")
        client.get().uri("/actuator/health").exchange().expectStatus().isOk
    }

    @Test
    fun `clasificacion de errores`() {
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, JsonGatewayErrorHandler.classify(NotFoundException.create(false, "sin instancias")).first)
        assertEquals(HttpStatus.GATEWAY_TIMEOUT, JsonGatewayErrorHandler.classify(ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT)).first)
        assertEquals(HttpStatus.BAD_REQUEST, JsonGatewayErrorHandler.classify(ResponseStatusException(HttpStatus.BAD_REQUEST)).first)
        assertEquals(HttpStatus.BAD_GATEWAY, JsonGatewayErrorHandler.classify(IllegalStateException("x")).first)
    }
}
