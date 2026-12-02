package cl.oyl.common

import cl.oyl.common.client.InternalClientFactory
import cl.oyl.common.client.LoadBalancedClientConfig
import cl.oyl.common.client.NotificationType
import cl.oyl.common.client.NotificationsClient
import cl.oyl.common.error.ApiException
import cl.oyl.common.error.NotFoundException
import cl.oyl.common.error.ServiceUnavailableException
import cl.oyl.common.security.InternalProperties
import cl.oyl.common.security.InternalTokenFilter
import cl.oyl.common.security.JsonErrorWriter
import cl.oyl.common.security.JwtProperties
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.kotlinModule

class CommonUnitTest {
    private val mapper = JsonMapper.builder().addModule(kotlinModule()).build()
    private val builder = RestClient.builder()
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val factory = InternalClientFactory(
        DefaultListableBeanFactory().apply { registerSingleton("b", builder) }.getBeanProvider(RestClient.Builder::class.java),
        InternalProperties("secreto"), mapper,
    )

    @Test
    fun `secreto jwt corto falla al iniciar`() {
        assertThrows<IllegalArgumentException> { JwtProperties("corto") }
        assertEquals(12, JwtProperties("x".repeat(32)).ttlHours)
    }

    @Test
    fun `filtro interno sin token configurado rechaza`() {
        val filter = InternalTokenFilter(InternalProperties(""), JsonErrorWriter(mapper))
        val res = MockHttpServletResponse()
        filter.doFilter(MockHttpServletRequest("GET", "/internal/x").apply { requestURI = "/internal/x"; addHeader("X-Internal-Token", "") }, res, MockFilterChain())
        assertEquals(403, res.status)
        assertTrue(res.contentAsString.contains("FORBIDDEN"))
    }

    @Test
    fun `factory traduce errores remotos y caidas`() {
        val client = factory.create("http://svc")
        server.expect(requestTo("http://svc/a")).andExpect(header("X-Internal-Token", "secreto"))
            .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON).body("""{"code":"NOT_FOUND","message":"No"}"""))
        server.expect(requestTo("http://svc/b")).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).body("<html>"))
        val e1 = assertThrows<ApiException> { factory.call("x") { client.get().uri("/a").retrieve().toBodilessEntity() } }
        assertEquals("NOT_FOUND", e1.code)
        val e2 = assertThrows<ApiException> { factory.call("x") { client.get().uri("/b").retrieve().toBodilessEntity() } }
        assertEquals("REMOTE_ERROR", e2.code)
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, e2.status)
        assertThrows<ServiceUnavailableException> { factory.call("x") { throw ResourceAccessException("down") } }
        assertThrows<ServiceUnavailableException> { factory.call("x") { throw IllegalStateException("No instances available") } }
        assertThrows<NotFoundException> { factory.call("x") { throw NotFoundException("Algo") } }
        assertEquals(5, factory.call("x") { 5 })
        assertNotNull(LoadBalancedClientConfig().loadBalancedRestClientBuilder())
    }

    @Test
    fun `cliente de avisos es best effort`() {
        val notifications = NotificationsClient(factory, "http://notif")
        server.expect(requestTo("http://notif/internal/notifications")).andExpect(jsonPath("$.userId").value(5))
            .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON))
        server.expect(requestTo("http://notif/internal/notifications")).andExpect(jsonPath("$.userId").doesNotExist())
            .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE))
        assertTrue(notifications.toUser(5, NotificationType.GENERAL, "t", "m"))
        assertFalse(notifications.toAdmins(NotificationType.STOCK_BAJO, "t", "m", "admin/inventory", 1))
        server.verify()
    }
}
