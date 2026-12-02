package cl.oyl.frutossecos.data.remote

import cl.oyl.frutossecos.data.remote.dto.LoginRequestDto
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import mockwebserver3.MockResponse
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.Response

/** Cliente Retrofit + OkHttp: rutas, JWT, y traducción de errores HTTP vs. sin conexión. */
@RunWith(RobolectricTestRunner::class)
class ApiClientTest : RemoteTestBase() {

    private suspend fun failure(block: suspend () -> Any?): ApiException {
        try { block() } catch (e: ApiException) { return e }
        fail("se esperaba ApiException"); throw IllegalStateException()
    }

    @Test fun login_envia_campo_login_a_la_ruta_del_gateway_sin_token() = runTest {
        tokens.token = "jwt-viejo"
        enqueue(200, Fixtures.auth())
        val res = apiCall { api.login(LoginRequestDto("ana", "clave1234", "CLIENTE")) }
        assertEquals("jwt-10", res.token)
        val req = take()
        assertEquals("POST", req.method)
        assertEquals("/api/v1/auth/login", req.path)
        assertTrue(req.bodyText.contains("\"login\":\"ana\""))
        assertNull("auth/ es público: no se envía el JWT", req.headers["Authorization"])
    }

    @Test fun rutas_protegidas_llevan_bearer_y_tokens_locales_no() = runTest {
        tokens.token = "jwt-1"
        enqueue(200, "[]")
        apiCall { api.orders(status = "CONFIRMADO") }
        val req = take()
        assertEquals("Bearer jwt-1", req.headers["Authorization"])
        assertEquals("/api/v1/orders?status=CONFIRMADO", req.path)

        tokens.token = "local-123"
        enqueue(200, "[]")
        apiCall { api.notifications() }
        assertNull(take().headers["Authorization"])
    }

    @Test fun error_de_validacion_trae_mensajes_por_campo() = runTest {
        error(400, "VALIDATION_ERROR", "Datos inválidos", """{"phone":"El teléfono debe tener 9 dígitos"}""")
        val e = failure { apiCall { api.me() } }
        assertEquals(ErrorKind.HTTP, e.kind)
        assertEquals(400, e.httpCode)
        assertEquals("VALIDATION_ERROR", e.code)
        assertFalse(e.isConnectivity)
        assertEquals(mapOf("phone" to "El teléfono debe tener 9 dígitos"), e.fieldErrors)
        assertEquals("El teléfono debe tener 9 dígitos", e.userMessage)
    }

    @Test fun stock_insuficiente_trae_la_lista_de_productos() = runTest {
        error(409, "STOCK_INSUFICIENTE", "No hay stock", """[{"productId":8,"name":"Linaza","requested":2,"available":0}]""")
        val e = failure { apiCall { api.me() } }
        assertEquals(1, e.stockIssues().size)
        assertEquals(8L, e.stockIssues().first().productId)
        assertEquals("No hay stock", e.userMessage)
        assertTrue(e.fieldErrors.isEmpty())
    }

    @Test fun http_sin_cuerpo_no_es_sin_conexion() = runTest {
        // El bug original: 401 con cuerpo vacío se mostraba como "Sin conexión".
        for ((status, msg) in listOf(401 to "Debes iniciar sesión nuevamente", 403 to "No tienes permiso para esta acción",
            404 to "Recurso no encontrado", 409 to "La operación entra en conflicto con los datos actuales",
            503 to "Error en el servidor (503). Intenta más tarde.", 418 to "Error del servidor (418)", 400 to "Datos inválidos")) {
            enqueue(status)
            val e = failure { apiCall { api.me() } }
            assertEquals(ErrorKind.HTTP, e.kind)
            assertEquals("HTTP_$status", e.code)
            assertEquals(msg, e.message)
        }
        enqueue(500, "<html>no json</html>")
        assertEquals("Error en el servidor (500). Intenta más tarde.", failure { apiCall { api.me() } }.message)
    }

    @Test fun sin_servidor_es_network_y_lento_es_timeout() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body("{}").headersDelay(3, TimeUnit.SECONDS).build())
        val slow = failure { apiCall { api.me() } }
        assertEquals(ErrorKind.TIMEOUT, slow.kind)
        assertTrue(slow.isConnectivity)

        server.close() // backend realmente apagado
        val off = failure { apiCall { api.me() } }
        assertEquals(ErrorKind.NETWORK, off.kind)
        assertEquals(ApiErrors.NO_CONNECTION, off.message)
    }

    @Test fun cuerpo_invalido_o_vacio_es_error_de_formato() = runTest {
        enqueue(200, """{"id":"no-numero"}""")
        assertEquals(ErrorKind.PARSE, failure { apiCall { api.me() } }.kind)
        enqueue(204)
        assertEquals("EMPTY_BODY", failure { apiCall { api.me() } }.code)
        enqueue(204)
        apiCallUnit { api.markAllNotificationsRead() }
        take(); take()
        assertEquals("/api/v1/notifications/read-all", take().path)
    }

    @Test fun validar_carrito_lee_valid_e_issues() = runTest {
        enqueue(200, """{"valid":false,"subtotal":7270,"shipping":0,"total":7270,"issues":[{"productId":8,"name":"Linaza","requested":1,"available":0}]}""")
        val res = apiCall { api.validateCart(cl.oyl.frutossecos.data.remote.dto.CartValidateRequestDto(listOf(cl.oyl.frutossecos.data.remote.dto.LineRequestDto(8, 1)))) }
        assertFalse(res.valid)
        assertEquals(7270L, res.total)
        assertEquals(0, res.issues.single().available)
        assertEquals("/api/v1/cart/validate", take().path)
        enqueue(204)
        apiCallUnit { api.registerDevice(cl.oyl.frutossecos.data.remote.dto.FcmTokenRequestDto("tok")) }
        assertEquals("/api/v1/devices/fcm-token", take().path)
    }

    @Test fun clasificacion_de_excepciones() {
        assertEquals(ErrorKind.TIMEOUT, ApiErrors.fromThrowable(SocketTimeoutException()).kind)
        assertEquals(ErrorKind.NETWORK, ApiErrors.fromThrowable(IOException()).kind)
        assertEquals(ErrorKind.PARSE, ApiErrors.fromThrowable(SerializationException("x")).kind)
        assertEquals("boom", ApiErrors.fromThrowable(IllegalStateException("boom")).message)
        val same = ApiException(ErrorKind.HTTP, 400, "X", "m")
        assertTrue(ApiErrors.fromThrowable(same) === same)
        assertEquals(ErrorKind.HTTP, ApiErrors.fromResponse(Response.error<Unit>(502, "".toResponseBody())).kind)
    }

    @Test fun urls_de_imagen_se_resuelven_contra_el_gateway() {
        assertNull(ApiEndpoints.absoluteImageUrl(null))
        assertNull(ApiEndpoints.absoluteImageUrl(" "))
        assertEquals("https://x/y.jpg", ApiEndpoints.absoluteImageUrl("https://x/y.jpg"))
        assertEquals(ApiEndpoints.gatewayRoot + "uploads/a.jpg", ApiEndpoints.absoluteImageUrl("/uploads/a.jpg"))
        assertTrue(ApiEndpoints.baseUrl.endsWith(":8080/api/v1/"))
        assertEquals("api-gateway", ApiEndpoints.gateway.name)
    }
}
