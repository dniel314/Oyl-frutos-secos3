package cl.oyl.frutossecos.data.remote

import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackendDiagnosticsTest : RemoteTestBase() {

    @Test fun cada_servicio_se_prueba_por_el_gateway_y_401_cuenta_como_en_linea() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/actuator/health" -> json(200, """{"status":"UP"}""")
                "/api/v1/users/me" -> json(401, """{"code":"UNAUTHORIZED","message":"Debes iniciar sesión"}""")
                "/api/v1/categories" -> json(200, "[]")
                "/api/v1/orders" -> json(503, """{"code":"SERVICE_UNAVAILABLE","message":"El microservicio no está disponible"}""")
                else -> json(403, "")
            }
        }
        val result = BackendDiagnostics(api).checkAll().associateBy { it.endpoint.name }
        assertEquals(listOf("api-gateway", "ms-usuarios", "ms-productos", "ms-ventas", "ms-notificaciones"), result.keys.toList())
        assertTrue(result.getValue("api-gateway").online)
        assertTrue(result.getValue("ms-usuarios").online)
        assertTrue(result.getValue("ms-productos").online)
        assertTrue(result.getValue("ms-notificaciones").online)
        val ventas = result.getValue("ms-ventas")
        assertFalse(ventas.online)
        assertEquals("El microservicio no está disponible", ventas.detail)
        assertEquals("En línea", result.getValue("api-gateway").detail)
    }

    @Test fun sin_servidor_todos_quedan_sin_conexion() = runTest {
        goOffline()
        val result = BackendDiagnostics(api).checkAll()
        assertEquals(5, result.size)
        assertTrue(result.none { it.online })
        assertTrue(result.all { it.detail == ApiErrors.NO_CONNECTION })
    }
}
