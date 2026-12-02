package cl.oyl.ventas

import cl.oyl.common.client.NotificationType
import cl.oyl.common.client.NotificationsClient
import cl.oyl.common.error.ConflictException
import cl.oyl.common.error.ServiceUnavailableException
import cl.oyl.common.security.Role
import cl.oyl.common.security.TokenService
import com.jayway.jsonpath.JsonPath
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argThat
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@PostgresTest
class VentasApiTest(@Autowired private val mvc: MockMvc, @Autowired private val tokens: TokenService, @Autowired private val repo: OrderRepository) {
    @MockitoBean lateinit var productos: ProductosClient
    @MockitoBean lateinit var usuarios: UsuariosClient
    @MockitoBean lateinit var notifications: NotificationsClient

    private val admin by lazy { tokens.issue(1, Role.ADMINISTRADOR, "admin", "Administrador") }
    private val ana by lazy { tokens.issue(10, Role.CLIENTE, "ana", "Ana") }
    private val beto by lazy { tokens.issue(11, Role.CLIENTE, "beto", "Beto") }

    private fun MockHttpServletRequestBuilder.json(body: String) = contentType(MediaType.APPLICATION_JSON).content(body)
    private fun MockHttpServletRequestBuilder.bearer(t: String) = header("Authorization", "Bearer $t")

    @BeforeEach
    fun setUp() {
        whenever(usuarios.get(10)).thenReturn(UserInfo(10, "Ana", "Av. Siempre Viva 123"))
        whenever(usuarios.get(11)).thenReturn(UserInfo(11, "Beto", null))
        whenever(productos.reserve(any())).thenAnswer { inv ->
            @Suppress("UNCHECKED_CAST")
            (inv.arguments[0] as List<StockLine>).map { PricedLine(it.productId, "Producto ${it.productId}", 3000, it.quantity) }
        }
    }

    private fun order(token: String, mode: String = "RETIRO", qty: Int = 2): Int = JsonPath.read(
        mvc.perform(post("/api/v1/orders").bearer(token).json("""{"items":[{"productId":1,"quantity":$qty}],"deliveryMode":"$mode"}"""))
            .andExpect(status().isCreated).andReturn().response.contentAsString, "$.id",
    )

    @Test
    fun `validar carrito calcula envio y reporta faltantes`() {
        whenever(productos.validate(any())).thenReturn(StockValidation(false, 5980, listOf(StockIssue(8, "Linaza", 1, 0)), emptyList()))
        mvc.perform(post("/api/v1/cart/validate").bearer(ana).json("""{"items":[{"productId":1,"quantity":2},{"productId":8,"quantity":1}]}"""))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.valid").value(false))
            .andExpect(jsonPath("$.subtotal").value(5980))
            .andExpect(jsonPath("$.shipping").value(0))
            .andExpect(jsonPath("$.issues[0].name").value("Linaza"))
        mvc.perform(post("/api/v1/cart/validate").bearer(ana).json("""{"items":[]}"""))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
        mvc.perform(post("/api/v1/cart/validate").json("""{"items":[{"productId":1,"quantity":1}]}""")).andExpect(status().isUnauthorized)
    }

    @Test
    fun `crear pedido retiro y despacho con reglas de envio y avisos`() {
        mvc.perform(post("/api/v1/orders").bearer(ana).json("""{"items":[{"productId":1,"quantity":2}],"deliveryMode":"DESPACHO"}"""))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.number").value(org.hamcrest.Matchers.startsWith("OYL-")))
            .andExpect(jsonPath("$.status").value("PENDIENTE_VALIDACION"))
            .andExpect(jsonPath("$.subtotal").value(6000))
            .andExpect(jsonPath("$.shipping").value(2500))
            .andExpect(jsonPath("$.total").value(8500))
            .andExpect(jsonPath("$.customerName").value("Ana"))
            .andExpect(jsonPath("$.deliveryAddress").value("Av. Siempre Viva 123"))
            .andExpect(jsonPath("$.items[0].name").value("Producto 1"))
        mvc.perform(post("/api/v1/orders").bearer(ana).json("""{"items":[{"productId":1,"quantity":10}],"deliveryMode":"DESPACHO"}"""))
            .andExpect(jsonPath("$.shipping").value(0))
        verify(notifications, org.mockito.kotlin.times(2)).toAdmins(eq(NotificationType.NUEVO_PEDIDO), any(), any(), eq("orders"), any())
        verify(notifications, org.mockito.kotlin.times(2)).toUser(eq(10L), eq(NotificationType.CAMBIO_ESTADO), any(), any(), eq("orders"), any())
    }

    @Test
    fun `despacho sin direccion, admin no compra y stock insuficiente`() {
        mvc.perform(post("/api/v1/orders").bearer(beto).json("""{"items":[{"productId":1,"quantity":1}],"deliveryMode":"DESPACHO"}"""))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.code").value("ADDRESS_REQUIRED"))
        mvc.perform(post("/api/v1/orders").bearer(admin).json("""{"items":[{"productId":1,"quantity":1}],"deliveryMode":"RETIRO"}"""))
            .andExpect(status().isForbidden)
        whenever(productos.reserve(any())).thenThrow(ConflictException("STOCK_INSUFICIENTE", "No hay stock", listOf(StockIssue(1, "Almendras", 5, 2))))
        mvc.perform(post("/api/v1/orders").bearer(beto).json("""{"items":[{"productId":1,"quantity":5}],"deliveryMode":"RETIRO"}"""))
            .andExpect(status().isConflict).andExpect(jsonPath("$.code").value("STOCK_INSUFICIENTE")).andExpect(jsonPath("$.details[0].available").value(2))
        whenever(usuarios.get(11)).thenThrow(ServiceUnavailableException("de usuarios"))
        mvc.perform(post("/api/v1/orders").bearer(beto).json("""{"items":[{"productId":1,"quantity":1}],"deliveryMode":"RETIRO"}"""))
            .andExpect(status().isServiceUnavailable).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
        mvc.perform(post("/api/v1/orders").bearer(beto).json("""{"items":[{"productId":1,"quantity":1}],"deliveryMode":"VOLANDO"}"""))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
    }

    @Test
    fun `listado y detalle respetan el duenio, admin ve todo y cambia estados`() {
        val anaOrder = order(ana)
        val betoOrder = order(beto)
        mvc.perform(get("/api/v1/orders").bearer(ana)).andExpect(jsonPath("$[?(@.id == $betoOrder)]", hasSize<Any>(0)))
        mvc.perform(get("/api/v1/orders/$betoOrder").bearer(ana)).andExpect(status().isNotFound)
        mvc.perform(get("/api/v1/orders/$anaOrder").bearer(ana)).andExpect(status().isOk)
        mvc.perform(get("/api/v1/orders").bearer(admin)).andExpect(jsonPath("$[?(@.id == $betoOrder)]", hasSize<Any>(1)))
        mvc.perform(get("/api/v1/orders").param("status", "PENDIENTE_VALIDACION").bearer(admin)).andExpect(status().isOk)
        mvc.perform(get("/api/v1/orders/999999").bearer(admin)).andExpect(status().isNotFound)

        mvc.perform(patch("/api/v1/orders/$anaOrder/status").bearer(ana).json("""{"status":"CONFIRMADO"}""")).andExpect(status().isForbidden)
        mvc.perform(patch("/api/v1/orders/$anaOrder/status").bearer(admin).json("""{"status":"ENTREGADO"}"""))
            .andExpect(status().isConflict).andExpect(jsonPath("$.code").value("INVALID_TRANSITION"))
        listOf("CONFIRMADO", "PREPARADO", "ENTREGADO").forEach { s ->
            mvc.perform(patch("/api/v1/orders/$anaOrder/status").bearer(admin).json("""{"status":"$s"}""")).andExpect(jsonPath("$.status").value(s))
        }
        mvc.perform(patch("/api/v1/orders/$anaOrder/status").bearer(admin).json("""{"status":"CANCELADO"}""")).andExpect(status().isConflict)
        mvc.perform(patch("/api/v1/orders/$betoOrder/status").bearer(admin).json("""{"status":"CANCELADO"}"""))
            .andExpect(jsonPath("$.status").value("CANCELADO"))
        verify(productos).release(argThat { size == 1 && first().quantity == 2 })
        mvc.perform(patch("/api/v1/orders/999999/status").bearer(admin).json("""{"status":"CONFIRMADO"}""")).andExpect(status().isNotFound)
    }

    @Test
    fun `si falla guardar el pedido se libera el stock`() {
        val service = OrderService(
            org.mockito.kotlin.mock<OrderRepository> { on { saveAndFlush(any<CustomerOrder>()) } doThrow IllegalStateException("db caída") },
            productos, usuarios, notifications,
            org.springframework.transaction.support.TransactionTemplate(org.mockito.kotlin.mock<org.springframework.transaction.PlatformTransactionManager> {
                on { getTransaction(anyOrNull()) } doReturn org.springframework.transaction.support.SimpleTransactionStatus()
            }),
        )
        org.junit.jupiter.api.assertThrows<IllegalStateException> {
            service.place(cl.oyl.common.security.CurrentUser(10, Role.CLIENTE, "ana", "Ana"), listOf(LineRequest(1, 2)), DeliveryMode.RETIRO)
        }
        verify(productos).release(argThat { first().quantity == 2 })
        verify(notifications, never()).toAdmins(any(), any(), any(), anyOrNull(), anyOrNull())
        kotlin.test.assertEquals(0, repo.findAll().count { it.userId == 999L })
    }

    @Test
    fun `reglas de negocio`() {
        kotlin.test.assertEquals(0, OrderRules.shipping(1000, DeliveryMode.RETIRO))
        kotlin.test.assertEquals(2500, OrderRules.shipping(1000, DeliveryMode.DESPACHO))
        kotlin.test.assertEquals(0, OrderRules.shipping(25000, DeliveryMode.DESPACHO))
        kotlin.test.assertEquals("OYL-000042", OrderRules.number(42))
        kotlin.test.assertTrue(OrderRules.canTransition(OrderStatus.CONFIRMADO, OrderStatus.CANCELADO))
        kotlin.test.assertFalse(OrderRules.canTransition(OrderStatus.CANCELADO, OrderStatus.CONFIRMADO))
        kotlin.test.assertFalse(OrderRules.canTransition(OrderStatus.PREPARADO, OrderStatus.CANCELADO))
    }
}
