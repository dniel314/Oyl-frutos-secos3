package cl.oyl.frutossecos.feature

import androidx.lifecycle.SavedStateHandle
import cl.oyl.frutossecos.R
import cl.oyl.frutossecos.data.remote.ApiErrors
import cl.oyl.frutossecos.data.remote.ApiException
import cl.oyl.frutossecos.data.remote.BackendDiagnostics
import cl.oyl.frutossecos.data.remote.ErrorKind
import cl.oyl.frutossecos.data.remote.ServiceEndpoint
import cl.oyl.frutossecos.data.remote.ServiceStatus
import cl.oyl.frutossecos.data.repository.AuthError
import cl.oyl.frutossecos.data.repository.AuthException
import cl.oyl.frutossecos.data.repository.AuthRepository
import cl.oyl.frutossecos.data.repository.CartRepository
import cl.oyl.frutossecos.data.repository.InventoryRepository
import cl.oyl.frutossecos.data.repository.InvalidTransitionException
import cl.oyl.frutossecos.data.repository.NotificationRepository
import cl.oyl.frutossecos.data.repository.OrderRepository
import cl.oyl.frutossecos.data.repository.ProductRepository
import cl.oyl.frutossecos.data.repository.ProfileRepository
import cl.oyl.frutossecos.data.repository.StockException
import cl.oyl.frutossecos.domain.logic.RegisterForm
import cl.oyl.frutossecos.domain.logic.StockIssue
import cl.oyl.frutossecos.domain.model.AppNotification
import cl.oyl.frutossecos.domain.model.DeliveryMode
import cl.oyl.frutossecos.domain.model.MovementType
import cl.oyl.frutossecos.domain.model.NotificationType
import cl.oyl.frutossecos.domain.model.Order
import cl.oyl.frutossecos.domain.model.OrderStatus
import cl.oyl.frutossecos.domain.model.Product
import cl.oyl.frutossecos.domain.model.Role
import cl.oyl.frutossecos.domain.model.Session
import cl.oyl.frutossecos.domain.model.User
import cl.oyl.frutossecos.feature.admin.AdminInventoryViewModel
import cl.oyl.frutossecos.feature.admin.AdminProductsViewModel
import cl.oyl.frutossecos.feature.auth.LoginViewModel
import cl.oyl.frutossecos.feature.auth.RegisterViewModel
import cl.oyl.frutossecos.feature.cart.CheckoutViewModel
import cl.oyl.frutossecos.feature.notifications.NotificationsViewModel
import cl.oyl.frutossecos.feature.orders.OrdersViewModel
import cl.oyl.frutossecos.feature.profile.ProfileViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * ViewModels frente a fallos remotos: "Sin conexión" solo si no hay red;
 * con error HTTP se muestra el mensaje del backend y la app nunca se cae.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelErrorHandlingTest {
    private val offline = ApiException(ErrorKind.NETWORK, message = ApiErrors.NO_CONNECTION)
    private fun http(code: String, msg: String, status: Int = 400) = ApiException(ErrorKind.HTTP, status, code, msg)

    private val sess = Session(10, Role.CLIENTE, "jwt", 1)
    private val auth = mockk<AuthRepository>(relaxed = true) {
        every { session } returns flowOf(sess)
        coEvery { currentSession() } returns sess
    }
    private val user = User(10, "Ana", "ana", "ana@correo.cl", "+56 9 1111 2222", null, 1, null, Role.CLIENTE)
    private val product = Product(1, "Almendras", 1, "d", 2990, "250 g", 250, "Chile", null, 10, 3, true, "OYL-P-0001")

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun reset() = Dispatchers.resetMain()

    @Test fun login_muestra_mensaje_del_servidor_o_sin_conexion() = runTest {
        val vm = LoginViewModel(auth)
        vm.submit()
        assertNotNull(vm.state.value.loginError)

        vm.onLogin("ana"); vm.onPassword("clave1234"); vm.onRole(Role.CLIENTE)
        coEvery { auth.login(any(), any(), any()) } throws AuthException(AuthError.SERVER, "El microservicio no está disponible")
        vm.submit()
        assertEquals(AuthError.SERVER, vm.state.value.authError)
        assertEquals("El microservicio no está disponible", vm.state.value.authMessage)
        assertEquals("", vm.state.value.password)

        vm.onPassword("clave1234")
        coEvery { auth.login(any(), any(), any()) } throws AuthException(AuthError.CONNECTION)
        vm.submit()
        assertEquals(AuthError.CONNECTION, vm.state.value.authError)
        assertNull(vm.state.value.authMessage)

        vm.onPassword("clave1234")
        coEvery { auth.login(any(), any(), any()) } returns user
        vm.submit()
        assertTrue(vm.state.value.success)
    }

    @Test fun registro_muestra_validacion_del_backend() = runTest {
        val vm = RegisterViewModel(auth)
        vm.submit()
        assertTrue(vm.state.value.errors.isNotEmpty())
        val form = RegisterForm("Ana Pérez", "ana", "ana@correo.cl", "clave1234", "912345678", "")
        vm.update("name") { form }
        vm.onAvatar(3)
        coEvery { auth.register(any(), 3) } throws AuthException(AuthError.VALIDATION, "El correo no es válido")
        vm.submit()
        assertEquals(AuthError.VALIDATION, vm.state.value.authError)
        assertEquals("El correo no es válido", vm.state.value.authMessage)
        coEvery { auth.register(any(), 3) } returns user
        vm.submit()
        assertTrue(vm.state.value.success)
        assertNull(vm.state.value.authMessage)
    }

    @Test fun checkout_distingue_sin_red_error_del_servidor_y_stock() = runTest {
        val cart = mockk<CartRepository> { every { observeLines(10) } returns flowOf(emptyList()) }
        val profile = mockk<ProfileRepository> { every { observeUser(10) } returns flowOf(user) }
        val orders = mockk<OrderRepository>()
        val order = Order(1, 10, "OYL-000001", OrderStatus.PENDIENTE_VALIDACION, 5000, 0, DeliveryMode.RETIRO, 1)

        coEvery { orders.placeOrder(10, any()) } throws offline
        val vm = CheckoutViewModel(auth, cart, profile, orders)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        vm.confirm()
        assertEquals(R.string.error_no_connection, vm.message.value?.res)
        assertNull(vm.state.value.placed)

        coEvery { orders.placeOrder(10, any()) } throws http("ADDRESS_REQUIRED", "Agrega una dirección en tu perfil para pedir despacho")
        vm.onMode(DeliveryMode.DESPACHO)
        vm.confirm()
        assertEquals(R.string.msg_plain, vm.message.value?.res)
        assertEquals("Agrega una dirección en tu perfil para pedir despacho", vm.message.value?.arg)

        coEvery { orders.placeOrder(10, any()) } throws StockException(listOf(StockIssue(1, "Almendras", 2, 0)))
        vm.confirm()
        assertEquals(R.string.checkout_stock_error, vm.message.value?.res)
        assertEquals(1, vm.state.value.issues.size)

        coEvery { orders.placeOrder(10, any()) } returns order
        vm.confirm()
        assertEquals(order, vm.state.value.placed)
    }

    @Test fun pedidos_refrescan_al_abrir_y_muestran_errores() = runTest {
        val orders = mockk<OrderRepository>(relaxed = true) {
            every { observeOrders(any(), any(), any()) } returns flowOf(emptyList())
            coEvery { refresh() } throws http("FORBIDDEN", "No tienes permiso para este recurso", 403)
        }
        val vm = OrdersViewModel(SavedStateHandle(mapOf("id" to "5")), auth, orders)
        assertEquals("No tienes permiso para este recurso", vm.message.value?.arg)
        assertEquals(5L, vm.selectedId.value)

        coEvery { orders.refresh() } throws offline
        vm.message.value = null
        vm.refresh()
        assertNull("sin red se usa la copia local sin aviso", vm.message.value)

        val order = Order(5, 10, "OYL-000005", OrderStatus.PENDIENTE_VALIDACION, 1, 0, DeliveryMode.RETIRO, 1)
        coEvery { orders.updateStatus(5, any()) } throws offline
        vm.advance(order)
        assertEquals(R.string.error_no_connection, vm.message.value?.res)
        coEvery { orders.updateStatus(5, any()) } throws InvalidTransitionException()
        vm.cancel(order)
        assertEquals(R.string.orders_invalid_transition, vm.message.value?.res)
        coEvery { orders.updateStatus(5, any()) } returns Unit
        vm.advance(order)
        assertEquals(R.string.orders_status_updated, vm.message.value?.res)
        vm.advance(order.copy(status = OrderStatus.ENTREGADO)) // sin siguiente estado: no hace nada
        coVerify(exactly = 3) { orders.updateStatus(5, any()) }
    }

    @Test fun avisos_refrescan_y_marcan_con_manejo_de_errores() = runTest {
        val n = AppNotification(1, NotificationType.GENERAL, "t", "m", 1, false, null, null)
        val repo = mockk<NotificationRepository>(relaxed = true) {
            every { observe(10) } returns flowOf(listOf(n))
            coEvery { refresh(10) } throws http("INTERNAL_ERROR", "Error interno del servidor", 500)
        }
        val vm = NotificationsViewModel(auth, repo)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        assertEquals("Error interno del servidor", vm.message.value?.arg)
        assertEquals(1, vm.state.value.items.size)
        coEvery { repo.markRead(10, 1) } throws offline
        vm.markRead(n)
        assertEquals(R.string.error_no_connection, vm.message.value?.res)
        vm.markAll()
        coVerify { repo.markAllRead(10) }
    }

    @Test fun perfil_y_diagnostico() = runTest {
        val profile = mockk<ProfileRepository>(relaxed = true) { every { observeUser(10) } returns flowOf(user) }
        val diagnostics = mockk<BackendDiagnostics> {
            coEvery { checkAll() } returns listOf(ServiceStatus(ServiceEndpoint("api-gateway", "http://x/"), true, 3, "En línea"))
        }
        val vm = ProfileViewModel(auth, profile, diagnostics)
        vm.checkServices()
        assertEquals(1, vm.services.value?.size)
        assertFalse(vm.checking.value)
        assertTrue(vm.backendEnabled)

        vm.save(user, "", "1", "", null)
        assertTrue(vm.errors.value.isNotEmpty())
        coEvery { profile.update(any()) } throws http("VALIDATION_ERROR", "Datos inválidos")
        vm.save(user, "Ana", "912345678", "Calle 1", 2)
        assertEquals("Datos inválidos", vm.message.value?.arg)
        vm.setNotifications(user, false)
        coEvery { profile.update(any()) } returns Unit
        vm.save(user, "Ana", "912345678", "Calle 1", 2)
        assertEquals(R.string.profile_saved, vm.message.value?.res)
    }

    @Test fun admin_productos_e_inventario_muestran_errores_del_servidor() = runTest {
        val products = mockk<ProductRepository>(relaxed = true) {
            every { observeAll() } returns flowOf(listOf(product))
            every { observeCategories() } returns flowOf(emptyList())
            coEvery { setActive(1, false) } throws offline
            coEvery { save(any()) } throws http("INVALID_CATEGORY", "Categoría inválida")
        }
        val vm = AdminProductsViewModel(SavedStateHandle(), mockk(relaxed = true), products)
        vm.toggleActive(product)
        assertEquals(R.string.error_no_connection, vm.message.value?.res)
        vm.edit(product)
        vm.save()
        assertEquals("Categoría inválida", vm.message.value?.arg)
        coEvery { products.save(any()) } returns 1L
        vm.save()
        assertEquals(R.string.admin_product_saved, vm.message.value?.res)

        val inventory = mockk<InventoryRepository> {
            every { observePendingMovements() } returns flowOf(0)
            coEvery { adjust(1, MovementType.ENTRADA, 2) } throws http("VALIDATION_ERROR", "La cantidad debe ser mayor que 0")
            coEvery { adjust(1, MovementType.SALIDA, 2) } throws StockException(emptyList())
            coEvery { adjust(1, MovementType.ENTRADA, 3) } returns 13
        }
        val inv = AdminInventoryViewModel(SavedStateHandle(), products, inventory)
        assertTrue(inv.adjust(product, MovementType.ENTRADA, "2"))
        assertEquals("La cantidad debe ser mayor que 0", inv.message.value?.arg)
        assertTrue(inv.adjust(product, MovementType.SALIDA, "2"))
        assertEquals(R.string.inventory_not_enough, inv.message.value?.res)
        assertTrue(inv.adjust(product, MovementType.ENTRADA, "3"))
        assertEquals(R.string.inventory_adjusted, inv.message.value?.res)
        assertFalse(inv.adjust(product, MovementType.ENTRADA, "x"))
    }

}
