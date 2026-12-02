package cl.oyl.notificaciones

import cl.oyl.common.client.InternalClientFactory
import cl.oyl.common.client.NotificationType
import cl.oyl.common.security.InternalProperties
import cl.oyl.common.security.Role
import cl.oyl.common.security.TokenService
import com.jayway.jsonpath.JsonPath
import kotlin.test.assertEquals
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import org.springframework.http.MediaType
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.web.client.RestClient
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.kotlinModule

@PostgresTest
class NotificacionesApiTest(@Autowired private val mvc: MockMvc, @Autowired private val tokens: TokenService) {
    @MockitoBean lateinit var usuarios: UsuariosClient
    @MockitoSpyBean lateinit var push: LoggingPushSender

    private fun MockHttpServletRequestBuilder.json(body: String) = contentType(MediaType.APPLICATION_JSON).content(body)
    private fun MockHttpServletRequestBuilder.bearer(t: String) = header("Authorization", "Bearer $t")
    private fun MockHttpServletRequestBuilder.internal() = header("X-Internal-Token", "test-internal-token")

    @Test
    fun `avisos a un usuario, lectura y push simulado`() {
        val ana = tokens.issue(20, Role.CLIENTE, "ana", "Ana")
        mvc.perform(post("/api/v1/devices/fcm-token").bearer(ana).json("""{"token":"tok-ana"}""")).andExpect(status().isNoContent)
        mvc.perform(post("/api/v1/devices/fcm-token").bearer(ana).json("""{"token":"tok-ana"}""")).andExpect(status().isNoContent)
        mvc.perform(post("/api/v1/devices/fcm-token").bearer(ana).json("""{"token":""}""")).andExpect(status().isBadRequest)
        mvc.perform(post("/internal/notifications").json("""{"userId":20,"type":"GENERAL","title":"x","message":"y"}""")).andExpect(status().isForbidden)
        repeat(2) { i ->
            mvc.perform(post("/internal/notifications").internal()
                .json("""{"userId":20,"type":"CAMBIO_ESTADO","title":"Pedido $i","message":"Nuevo estado","targetRoute":"orders","targetId":$i}"""))
                .andExpect(status().isCreated)
        }
        verify(push, org.mockito.kotlin.atLeastOnce()).send(eq(listOf("tok-ana")), any(), any(), argThat { this["route"] == "orders" })
        val body = mvc.perform(get("/api/v1/notifications").bearer(ana))
            .andExpect(status().isOk).andExpect(jsonPath("$", hasSize<Any>(2)))
            .andExpect(jsonPath("$[0].type").value("CAMBIO_ESTADO")).andExpect(jsonPath("$[0].read").value(false))
            .andReturn().response.contentAsString
        val id: Int = JsonPath.read(body, "$[0].id")
        val beto = tokens.issue(21, Role.CLIENTE, "beto", "Beto")
        mvc.perform(post("/api/v1/notifications/$id/read").bearer(beto)).andExpect(status().isNotFound)
        mvc.perform(post("/api/v1/notifications/$id/read").bearer(ana)).andExpect(status().isNoContent)
        mvc.perform(get("/api/v1/notifications").bearer(ana)).andExpect(jsonPath("$[?(@.read == true)]", hasSize<Any>(1)))
        mvc.perform(post("/api/v1/notifications/read-all").bearer(ana)).andExpect(status().isNoContent)
        mvc.perform(get("/api/v1/notifications").bearer(ana)).andExpect(jsonPath("$[?(@.read == false)]", hasSize<Any>(0)))
        mvc.perform(get("/api/v1/notifications")).andExpect(status().isUnauthorized)
    }

    @Test
    fun `aviso a administradores usa ms-usuarios`() {
        whenever(usuarios.adminIds()).thenReturn(listOf(1L, 2L))
        mvc.perform(post("/internal/notifications").internal().json("""{"userId":null,"type":"STOCK_BAJO","title":"Stock bajo","message":"Linaza: 0"}"""))
            .andExpect(status().isCreated).andExpect(jsonPath("$", hasSize<Any>(2))).andExpect(jsonPath("$[1].type").value(NotificationType.STOCK_BAJO.name))
        val admin2 = tokens.issue(2, Role.ADMINISTRADOR, "otro", "Otro")
        mvc.perform(get("/api/v1/notifications").bearer(admin2)).andExpect(jsonPath("$[0].title").value("Stock bajo"))
    }

    @Test
    fun `cliente de usuarios lee los ids de admin`() {
        val builder = RestClient.builder()
        val server = MockRestServiceServer.bindTo(builder).build()
        val factory = InternalClientFactory(
            DefaultListableBeanFactory().apply { registerSingleton("b", builder) }.getBeanProvider(RestClient.Builder::class.java),
            InternalProperties("t"), JsonMapper.builder().addModule(kotlinModule()).build(),
        )
        server.expect(requestTo("http://u/internal/users/admins")).andRespond(withSuccess("[1,5]", MediaType.APPLICATION_JSON))
        assertEquals(listOf(1L, 5L), UsuariosClient(factory, "http://u").adminIds())
        LoggingPushSender().send(emptyList(), "a", "b", emptyMap())
    }
}
