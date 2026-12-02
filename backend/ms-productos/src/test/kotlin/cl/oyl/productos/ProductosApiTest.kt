package cl.oyl.productos

import cl.oyl.common.client.NotificationType
import cl.oyl.common.client.NotificationsClient
import cl.oyl.common.security.Role
import cl.oyl.common.security.TokenService
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.startsWith
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@PostgresTest
class ProductosApiTest(
    @Autowired private val mvc: MockMvc,
    @Autowired private val tokens: TokenService,
    @Autowired private val products: ProductRepository,
) {
    @MockitoBean lateinit var notifications: NotificationsClient

    private val admin by lazy { tokens.issue(1, Role.ADMINISTRADOR, "admin", "Administrador") }
    private val client by lazy { tokens.issue(2, Role.CLIENTE, "ana", "Ana") }

    private fun MockHttpServletRequestBuilder.json(body: String) = contentType(MediaType.APPLICATION_JSON).content(body)
    private fun MockHttpServletRequestBuilder.bearer(t: String) = header("Authorization", "Bearer $t")
    private fun MockHttpServletRequestBuilder.internal() = header("X-Internal-Token", "test-internal-token")

    private fun idOf(name: String) = products.findAll().first { it.name == name }.id!!

    private fun productJson(name: String, stock: Int = 10, categoryId: Long = 1) =
        """{"name":"$name","categoryId":$categoryId,"description":"Desc","price":1500,"presentation":"Bolsa 100 g","weightGrams":100,"origin":"Chile","stock":$stock,"minStock":2}"""

    @Test
    fun `catalogo publico con filtros, qr, categorias y tiendas`() {
        mvc.perform(get("/api/v1/products")).andExpect(status().isOk).andExpect(jsonPath("$.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(11)))
        mvc.perform(get("/api/v1/products").param("q", "almendr")).andExpect(jsonPath("$[0].name").value("Almendras"))
        mvc.perform(get("/api/v1/products").param("category", "2").param("active", "true")).andExpect(jsonPath("$[0].category").value("Semillas"))
        mvc.perform(get("/api/v1/products/by-qr/ oyl-p-0001 ")).andExpect(status().isOk).andExpect(jsonPath("$.name").value("Almendras"))
        mvc.perform(get("/api/v1/products/by-qr/NOPE")).andExpect(status().isNotFound).andExpect(jsonPath("$.code").value("NOT_FOUND"))
        mvc.perform(get("/api/v1/products/1")).andExpect(jsonPath("$.qrCode").value("OYL-P-0001"))
        mvc.perform(get("/api/v1/products/abc")).andExpect(status().isBadRequest).andExpect(jsonPath("$.code").value("BAD_REQUEST"))
        mvc.perform(get("/api/v1/categories")).andExpect(jsonPath("$", hasSize<Any>(3)))
        mvc.perform(get("/api/v1/stores")).andExpect(jsonPath("$", hasSize<Any>(3))).andExpect(jsonPath("$[0].type").value("TIENDA"))
    }

    @Test
    fun `administracion de productos solo para admin`() {
        mvc.perform(post("/api/v1/products").json(productJson("Pistachos"))).andExpect(status().isUnauthorized)
        mvc.perform(post("/api/v1/products").bearer(client).json(productJson("Pistachos"))).andExpect(status().isForbidden)
        mvc.perform(post("/api/v1/products").bearer(admin).json(productJson("Pistachos")))
            .andExpect(status().isCreated).andExpect(jsonPath("$.qrCode").value(startsWith("OYL-P-")))
        val id = idOf("Pistachos")
        mvc.perform(put("/api/v1/products/$id").bearer(admin).json(productJson("Pistachos tostados", stock = 7)))
            .andExpect(status().isOk).andExpect(jsonPath("$.name").value("Pistachos tostados")).andExpect(jsonPath("$.stock").value(7))
        mvc.perform(patch("/api/v1/products/$id/active").bearer(admin).json("""{"active":false}""")).andExpect(jsonPath("$.active").value(false))
        mvc.perform(post("/api/v1/products").bearer(admin).json(productJson("X", categoryId = 99)))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.code").value("INVALID_CATEGORY"))
        mvc.perform(post("/api/v1/products").bearer(admin).json(productJson("", stock = -1)))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.details.stock").exists())
        mvc.perform(put("/api/v1/products/9999").bearer(admin).json(productJson("Y"))).andExpect(status().isNotFound)
    }

    @Test
    fun `subida de imagen`() {
        val id = idOf("Nueces")
        mvc.perform(multipart("/api/v1/products/$id/image").file(MockMultipartFile("file", "a.png", "image/png", byteArrayOf(1, 2, 3))).header("Authorization", "Bearer $admin"))
            .andExpect(status().isOk).andExpect(jsonPath("$.imageUrl").value(startsWith("/uploads/product-$id-")))
        mvc.perform(multipart("/api/v1/products/$id/image").file(MockMultipartFile("file", "a.txt", "text/plain", byteArrayOf(1))).header("Authorization", "Bearer $admin"))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.code").value("INVALID_IMAGE"))
        mvc.perform(multipart("/api/v1/products/$id/image").file(MockMultipartFile("file", "a.jpg", "image/jpeg", byteArrayOf(1))).header("Authorization", "Bearer $admin"))
            .andExpect(status().isOk)
    }

    @Test
    fun `inventario con movimientos idempotentes y aviso de stock bajo`() {
        val id = idOf("Pasas") // stock 30, mínimo 8
        mvc.perform(get("/api/v1/inventory").bearer(client)).andExpect(status().isForbidden)
        mvc.perform(get("/api/v1/inventory").param("lowStock", "true").bearer(admin))
            .andExpect(status().isOk).andExpect(jsonPath("$[?(@.name == 'Linaza')]", hasSize<Any>(1)))
        val localId = UUID.randomUUID().toString()
        val body = """{"localId":"$localId","productId":$id,"type":"SALIDA","quantity":25}"""
        mvc.perform(post("/api/v1/inventory/movements").bearer(admin).json(body))
            .andExpect(status().isCreated).andExpect(jsonPath("$.resultingStock").value(5)).andExpect(jsonPath("$.duplicated").value(false))
        mvc.perform(post("/api/v1/inventory/movements").bearer(admin).json(body))
            .andExpect(status().isOk).andExpect(jsonPath("$.duplicated").value(true))
        verify(notifications, atLeastOnce()).toAdmins(eq(NotificationType.STOCK_BAJO), any(), any(), eq("admin/inventory"), eq(id))
        mvc.perform(post("/api/v1/inventory/movements").bearer(admin).json("""{"localId":"x-${UUID.randomUUID()}","productId":$id,"type":"SALIDA","quantity":99}"""))
            .andExpect(status().isConflict).andExpect(jsonPath("$.code").value("STOCK_INSUFICIENTE")).andExpect(jsonPath("$.details[0].available").value(5))
        mvc.perform(post("/api/v1/inventory/movements").bearer(admin).json("""{"localId":"y-${UUID.randomUUID()}","productId":$id,"type":"ENTRADA","quantity":10}"""))
            .andExpect(jsonPath("$.resultingStock").value(15))
        mvc.perform(post("/api/v1/inventory/movements").bearer(admin).json("""{"localId":"z","productId":9999,"type":"ENTRADA","quantity":1}"""))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `contrato interno de stock para ms-ventas`() {
        val almendras = idOf("Almendras")
        val linaza = idOf("Linaza")
        mvc.perform(post("/internal/stock/validate").json("""{"items":[{"productId":$almendras,"quantity":1}]}""")).andExpect(status().isForbidden)
        mvc.perform(post("/internal/stock/validate").internal().json("""{"items":[{"productId":$almendras,"quantity":1},{"productId":$almendras,"quantity":1},{"productId":$linaza,"quantity":1},{"productId":9999,"quantity":1}]}"""))
            .andExpect(status().isOk).andExpect(jsonPath("$.ok").value(false))
            .andExpect(jsonPath("$.subtotal").value(2 * 2990 + 1290))
            .andExpect(jsonPath("$.issues", hasSize<Any>(2)))
        mvc.perform(post("/internal/stock/reserve").internal().json("""{"items":[{"productId":$linaza,"quantity":1}]}"""))
            .andExpect(status().isConflict).andExpect(jsonPath("$.code").value("STOCK_INSUFICIENTE"))
        mvc.perform(post("/internal/stock/reserve").internal().json("""{"items":[]}""")).andExpect(status().isBadRequest)
        mvc.perform(post("/internal/stock/reserve").internal().json("""{"items":[{"productId":$almendras,"quantity":0}]}"""))
            .andExpect(status().isBadRequest)
        val before = products.findById(almendras).get().stock
        mvc.perform(post("/internal/stock/reserve").internal().json("""{"items":[{"productId":$almendras,"quantity":2}]}"""))
            .andExpect(status().isOk).andExpect(jsonPath("$[0].unitPrice").value(2990)).andExpect(jsonPath("$[0].name").value("Almendras"))
        assertEquals(before - 2, products.findById(almendras).get().stock)
        mvc.perform(post("/internal/stock/release").internal().json("""{"items":[{"productId":$almendras,"quantity":2}]}"""))
            .andExpect(status().isNoContent)
        assertEquals(before, products.findById(almendras).get().stock)
    }

    @Test
    fun `reservas concurrentes no sobrevenden`() {
        val id = idOf("Castañas de cajú") // stock 4
        val pool = Executors.newFixedThreadPool(8)
        val results = (1..8).map {
            pool.submit(Callable {
                mvc.perform(post("/internal/stock/reserve").internal().json("""{"items":[{"productId":$id,"quantity":1}]}""")).andReturn().response.status
            })
        }.map { it.get() }
        pool.shutdown()
        assertEquals(4, results.count { it == 200 })
        assertEquals(4, results.count { it == 409 })
        assertEquals(0, products.findById(id).get().stock)
    }

    @Test
    fun `notificador de stock bajo delega en el cliente`() {
        LowStockNotifier(notifications).on(LowStockEvent(5, "Maní", 2))
        verify(notifications).toAdmins(eq(NotificationType.STOCK_BAJO), eq("Stock bajo"), any(), anyOrNull(), eq(5L))
    }
}
