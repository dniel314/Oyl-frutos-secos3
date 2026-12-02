package cl.oyl.frutossecos.data.sync

import cl.oyl.frutossecos.data.remote.ApiErrors
import cl.oyl.frutossecos.data.remote.ApiException
import cl.oyl.frutossecos.data.remote.ErrorKind
import cl.oyl.frutossecos.data.repository.AuthRepository
import cl.oyl.frutossecos.data.repository.InventoryRepository
import cl.oyl.frutossecos.data.repository.NotificationRepository
import cl.oyl.frutossecos.data.repository.OrderRepository
import cl.oyl.frutossecos.data.repository.ProductRepository
import cl.oyl.frutossecos.data.repository.StoreRepository
import cl.oyl.frutossecos.domain.model.Role
import cl.oyl.frutossecos.domain.model.Session
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackendSyncTest {
    private val sessionFlow = MutableStateFlow<Session?>(null)
    private val auth = mockk<AuthRepository> {
        every { session } returns sessionFlow
        coEvery { currentSession() } answers { sessionFlow.value }
    }
    private val products = mockk<ProductRepository>(relaxed = true)
    private val stores = mockk<StoreRepository>(relaxed = true)
    private val orders = mockk<OrderRepository>(relaxed = true)
    private val notifications = mockk<NotificationRepository>(relaxed = true)
    private val inventory = mockk<InventoryRepository>(relaxed = true)
    private val sync = BackendSync(auth, products, stores, orders, notifications, inventory)

    @Test fun sin_sesion_solo_sincroniza_lo_publico() = runTest {
        assertTrue(sync.syncAll().ok)
        coVerify { products.refresh(); stores.refresh() }
        coVerify(exactly = 0) { orders.refresh() }
    }

    @Test fun admin_sincroniza_todo_y_reporta_fallos_sin_lanzar() = runTest {
        sessionFlow.value = Session(1, Role.ADMINISTRADOR, "jwt", 1)
        val offline = ApiException(ErrorKind.NETWORK, message = ApiErrors.NO_CONNECTION)
        coEvery { products.refresh() } throws offline
        coEvery { orders.refresh() } throws ApiException(ErrorKind.HTTP, 500, "X", "y")
        val report = sync.syncAll()
        assertEquals(listOf("catalogo", "pedidos"), report.failed)
        assertTrue(report.firstError === offline)
        coVerify { inventory.flush(); notifications.refresh(1) }
    }

    @Test fun cliente_no_reenvia_inventario_y_sesion_offline_no_pide_datos_privados() = runTest {
        sessionFlow.value = Session(2, Role.CLIENTE, "jwt", 1)
        sync.syncAll()
        coVerify(exactly = 0) { inventory.flush() }
        coVerify(exactly = 1) { orders.refresh() }
        sessionFlow.value = Session(2, Role.CLIENTE, null, 1)
        sync.syncAll()
        coVerify(exactly = 1) { orders.refresh() }
    }

    @Test fun start_sincroniza_al_cambiar_la_sesion_y_periodicamente() = runTest {
        sync.start(backgroundScope, periodMs = 1_000)
        runCurrent()
        coVerify(exactly = 1) { products.refresh() }
        sessionFlow.value = Session(3, Role.CLIENTE, "jwt", 1)
        runCurrent()
        coVerify(exactly = 2) { products.refresh() }
        coVerify(exactly = 1) { orders.refresh() }
        advanceTimeBy(1_001)
        coVerify(exactly = 3) { products.refresh() }
    }
}
