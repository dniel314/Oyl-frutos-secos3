package cl.oyl.ventas

import cl.oyl.common.client.InternalClientFactory
import cl.oyl.common.error.ApiException
import cl.oyl.common.error.ServiceUnavailableException
import cl.oyl.common.security.InternalProperties
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.kotlinModule

class ClientsTest {
    private val builder = RestClient.builder()
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val factory = InternalClientFactory(
        DefaultListableBeanFactory().apply { registerSingleton("b", builder) }.getBeanProvider(RestClient.Builder::class.java),
        InternalProperties("secreto"),
        JsonMapper.builder().addModule(kotlinModule()).build(),
    )
    private val productos = ProductosClient(factory, "http://productos")
    private val usuarios = UsuariosClient(factory, "http://usuarios")

    @Test
    fun `productos validate, reserve y release`() {
        server.expect(requestTo("http://productos/internal/stock/validate")).andExpect(header("X-Internal-Token", "secreto"))
            .andRespond(withSuccess("""{"ok":true,"subtotal":100,"issues":[],"lines":[]}""", MediaType.APPLICATION_JSON))
        server.expect(requestTo("http://productos/internal/stock/reserve"))
            .andRespond(withSuccess("""[{"productId":1,"name":"A","unitPrice":50,"quantity":2}]""", MediaType.APPLICATION_JSON))
        server.expect(requestTo("http://productos/internal/stock/release")).andExpect(method(HttpMethod.POST)).andRespond(withStatus(HttpStatus.NO_CONTENT))
        assertEquals(100, productos.validate(listOf(StockLine(1, 2))).subtotal)
        assertEquals(50, productos.reserve(listOf(StockLine(1, 2))).first().unitPrice)
        productos.release(listOf(StockLine(1, 2)))
        server.verify()
    }

    @Test
    fun `errores remotos conservan codigo y estado`() {
        server.expect(requestTo("http://productos/internal/stock/reserve"))
            .andRespond(withStatus(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON).body("""{"code":"STOCK_INSUFICIENTE","message":"Falta","details":[]}"""))
        val e = assertThrows<ApiException> { productos.reserve(listOf(StockLine(1, 2))) }
        assertEquals(HttpStatus.CONFLICT, e.status)
        assertEquals("STOCK_INSUFICIENTE", e.code)
    }

    @Test
    fun `usuarios get y servicio caido`() {
        server.expect(requestTo("http://usuarios/internal/users/5"))
            .andRespond(withSuccess("""{"id":5,"name":"Ana","alias":"ana","address":null}""", MediaType.APPLICATION_JSON))
        server.expect(requestTo("http://usuarios/internal/users/6")).andRespond { throw java.io.IOException("connection refused") }
        assertEquals("Ana", usuarios.get(5).name)
        assertThrows<ServiceUnavailableException> { usuarios.get(6) }
    }
}
