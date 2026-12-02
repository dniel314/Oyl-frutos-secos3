package cl.oyl.frutossecos.data.repository.remote

import cl.oyl.frutossecos.data.local.entity.CartItemEntity
import cl.oyl.frutossecos.data.local.entity.OrderEntity
import cl.oyl.frutossecos.data.remote.ApiException
import cl.oyl.frutossecos.data.remote.Fixtures
import cl.oyl.frutossecos.data.remote.RemoteTestBase
import cl.oyl.frutossecos.data.repository.EmptyCartException
import cl.oyl.frutossecos.data.repository.InvalidTransitionException
import cl.oyl.frutossecos.data.repository.StockException
import cl.oyl.frutossecos.domain.model.DeliveryMode
import cl.oyl.frutossecos.domain.model.OrderStatus
import cl.oyl.frutossecos.domain.model.Role
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RemoteOrderRepositoryTest : RemoteTestBase() {
    private var client = 0L
    private fun repo() = RemoteOrderRepository(db, api, RemoteProductRepository(db, api))

    @Before fun data() = kotlinx.coroutines.runBlocking {
        seed()
        client = newClient("ana")
        db.cartDao().upsert(CartItemEntity(client, 1, 2))
    }

    private fun enqueueCatalog() {
        enqueue(200, """[{"id":1,"name":"Frutos secos"}]""")
        enqueue(200, "[${Fixtures.product(1, stock = 8)}]")
    }

    @Test fun pedido_exitoso_se_guarda_vacia_el_carrito_y_refresca_stock() = runTest {
        enqueue(201, Fixtures.order(id = 41, userId = client))
        enqueueCatalog()
        val order = repo().placeOrder(client, DeliveryMode.RETIRO)
        val req = take()
        assertEquals("/api/v1/orders", req.path)
        assertTrue(req.bodyText.contains("\"deliveryMode\":\"RETIRO\""))
        assertTrue(req.bodyText.contains("{\"productId\":1,\"quantity\":2}"))
        assertEquals(41L, order.id)
        assertEquals("OYL-000041", order.number)
        assertTrue(db.cartDao().getLines(client).isEmpty())
        assertEquals(8, db.productDao().getById(1)!!.stock)
        assertEquals(1, repo().observeItems(41).first().size)
        assertEquals(listOf(41L), repo().observeOrders(client, Role.CLIENTE).first().map { it.id })
        assertEquals(1, repo().observePendingCount().first())
        assertNotNull(repo().observeOrder(41).first())
    }

    @Test fun stock_insuficiente_del_servidor_entrega_los_productos_afectados() = runTest {
        error(409, "STOCK_INSUFICIENTE", "No hay stock", """[{"productId":1,"name":"Almendras","requested":2,"available":1}]""")
        enqueueCatalog()
        try { repo().placeOrder(client, DeliveryMode.RETIRO); fail() } catch (e: StockException) {
            assertEquals(1, e.issues.single().available)
        }
        assertEquals(1, db.cartDao().getLines(client).size)
    }

    @Test fun stock_insuficiente_sin_detalle_usa_el_carrito() = runTest {
        error(409, "STOCK_INSUFICIENTE", "No hay stock")
        enqueue(500) // el refresco posterior del catálogo falla sin romper nada
        try { repo().placeOrder(client, DeliveryMode.RETIRO); fail() } catch (e: StockException) {
            assertEquals(1L, e.issues.single().productId)
        }
    }

    @Test fun errores_de_negocio_y_de_red_se_propagan_y_conservan_el_carrito() = runTest {
        error(400, "ADDRESS_REQUIRED", "Agrega una dirección en tu perfil para pedir despacho")
        try { repo().placeOrder(client, DeliveryMode.DESPACHO); fail() } catch (e: ApiException) {
            assertEquals("ADDRESS_REQUIRED", e.code)
        }
        goOffline()
        try { repo().placeOrder(client, DeliveryMode.RETIRO); fail() } catch (e: ApiException) { assertTrue(e.isConnectivity) }
        assertEquals(1, db.cartDao().getLines(client).size)
        assertTrue(repo().observeOrders(client, Role.CLIENTE).first().isEmpty())
    }

    @Test fun validaciones_locales_antes_de_llamar() = runTest {
        db.cartDao().clear(client)
        try { repo().placeOrder(client, DeliveryMode.RETIRO); fail() } catch (_: EmptyCartException) {}
        db.cartDao().upsert(CartItemEntity(client, 1, 999))
        try { repo().placeOrder(client, DeliveryMode.RETIRO); fail() } catch (_: StockException) {}
        assertEquals(0, server.requestCount)
    }

    @Test fun admin_descarga_todos_los_pedidos_y_cambia_estados() = runTest {
        // Pedido de un cliente que nunca entró en este teléfono (userId 99) y uno local antiguo con el mismo número.
        db.orderDao().upsertOrder(OrderEntity(500, client, "OYL-000001", OrderStatus.ENTREGADO, 1, 0, DeliveryMode.RETIRO, 1))
        enqueue(200, "[${Fixtures.order(id = 1, userId = 99)},${Fixtures.order(id = 2, userId = client, status = "CONFIRMADO")}]")
        val r = repo()
        r.refresh()
        assertEquals(setOf(1L, 2L), r.observeOrders(0, Role.ADMINISTRADOR).first().map { it.id }.toSet())
        assertEquals("#99", db.userDao().getById(99)!!.alias)
        assertNull(db.orderDao().getById(500))

        enqueue(200, Fixtures.order(id = 1, userId = 99, status = "CONFIRMADO"))
        r.updateStatus(1, OrderStatus.CONFIRMADO)
        take() // GET /orders
        assertTrue(take().bodyText.contains("\"status\":\"CONFIRMADO\""))
        assertEquals(OrderStatus.CONFIRMADO, db.orderDao().getById(1)!!.status)

        enqueue(200, Fixtures.order(id = 2, userId = client, status = "CANCELADO"))
        enqueueCatalog()
        r.updateStatus(2, OrderStatus.CANCELADO)
        assertEquals(OrderStatus.CANCELADO, db.orderDao().getById(2)!!.status)
    }

    @Test fun transiciones_invalidas() = runTest {
        enqueue(200, "[${Fixtures.order(id = 3, userId = client, status = "ENTREGADO")}]")
        val r = repo()
        r.refresh()
        try { r.updateStatus(3, OrderStatus.CONFIRMADO); fail() } catch (_: InvalidTransitionException) {}
        error(409, "INVALID_TRANSITION", "No se puede")
        try { r.updateStatus(77, OrderStatus.CONFIRMADO); fail() } catch (_: InvalidTransitionException) {}
        error(403, "FORBIDDEN", "No tienes permiso para este recurso")
        try { r.updateStatus(77, OrderStatus.CONFIRMADO); fail() } catch (e: ApiException) { assertEquals(403, e.httpCode) }
    }
}
