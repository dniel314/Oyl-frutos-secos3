package cl.oyl.frutossecos.feature

import androidx.lifecycle.SavedStateHandle
import cl.oyl.frutossecos.R
import cl.oyl.frutossecos.data.repository.AuthRepository
import cl.oyl.frutossecos.data.repository.CartRepository
import cl.oyl.frutossecos.data.repository.ProductRepository
import cl.oyl.frutossecos.domain.model.CartLine
import cl.oyl.frutossecos.domain.model.Category
import cl.oyl.frutossecos.domain.model.Product
import cl.oyl.frutossecos.domain.model.Role
import cl.oyl.frutossecos.domain.model.Session
import cl.oyl.frutossecos.feature.cart.CartViewModel
import cl.oyl.frutossecos.feature.catalog.CatalogViewModel
import cl.oyl.frutossecos.feature.catalog.ProductDetailViewModel
import cl.oyl.frutossecos.feature.scanner.ScanResult
import cl.oyl.frutossecos.feature.scanner.ScannerViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** ViewModels de compra (catálogo, detalle, carrito, escáner) sobre repositorios simulados. */
@OptIn(ExperimentalCoroutinesApi::class)
class ShoppingViewModelsTest {
    private val sess = Session(10, Role.CLIENTE, "jwt", 1)
    private val auth = mockk<AuthRepository> { every { session } returns flowOf(sess) }
    private val product = Product(1, "Almendras", 1, "d", 2990, "250 g", 250, "Chile", null, 3, 1, true, "OYL-P-0001")
    private val lines = MutableStateFlow(listOf<CartLine>())
    private val cart = mockk<CartRepository>(relaxed = true) {
        every { observeLines(10) } returns lines
        every { observeCount(10) } returns flowOf(0)
    }
    private val products = mockk<ProductRepository>(relaxed = true) {
        every { observeProduct(1) } returns flowOf(product)
        every { observeCategories() } returns flowOf(listOf(Category(1, "Frutos secos")))
        every { observeCatalog(any(), any(), any()) } returns flowOf(listOf(product))
    }

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun reset() = Dispatchers.resetMain()

    @Test fun detalle_respeta_el_stock_disponible() = runTest {
        val vm = ProductDetailViewModel(SavedStateHandle(mapOf("id" to 1L)), products, cart, auth)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        assertEquals("Frutos secos", vm.state.value.categoryName)
        vm.increment(); vm.increment(); vm.increment()
        assertEquals(3, vm.state.value.quantity)
        vm.decrement()
        assertEquals(2, vm.state.value.quantity)
        vm.addToCart()
        coVerify { cart.add(10, 1, 2) }
        assertEquals(R.string.msg_added_to_cart, vm.message.value?.res)
        lines.value = listOf(CartLine(1, "Almendras", 2990, 3, 3, null))
        assertEquals(0, vm.maxAddable())
        vm.addToCart()
        assertEquals(R.string.msg_stock_limit, vm.message.value?.res)
    }

    @Test fun catalogo_agrega_y_avisa_limite_de_stock() = runTest {
        val vm = CatalogViewModel(products, cart, auth)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        vm.onQuery("alm"); vm.onCategory(1)
        advanceTimeBy(400) // debounce de la búsqueda
        assertEquals(Role.CLIENTE, vm.state.value.role)
        assertEquals(1, vm.state.value.products.size)
        coEvery { cart.add(10, 1, 1) } returns 1
        vm.addToCart(product)
        assertEquals(R.string.msg_added_to_cart, vm.message.value?.res)
        lines.value = listOf(CartLine(1, "Almendras", 2990, 3, 3, null))
        coEvery { cart.add(10, 1, 1) } returns 3
        vm.addToCart(product)
        assertEquals(R.string.msg_stock_limit, vm.message.value?.res)
    }

    @Test fun carrito_ajusta_cantidades_y_corrige_problemas() = runTest {
        lines.value = listOf(CartLine(1, "Almendras", 2990, 5, 2, null))
        val vm = CartViewModel(auth, cart)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        val line = vm.state.value.lines.single()
        assertEquals(1, vm.state.value.issues.size)
        vm.increment(line); vm.decrement(line); vm.remove(line); vm.fixIssues()
        coVerify { cart.add(10, 1, 1); cart.setQuantity(10, 1, 4); cart.remove(10, 1); cart.setQuantity(10, 1, 2) }
    }

    @Test fun escaner_busca_por_qr_y_agrega() = runTest {
        coEvery { products.findByQr("OYL-P-0001") } returns product
        coEvery { products.findByQr("nada") } returns null
        coEvery { cart.add(10, 1, 1) } returns 1
        val vm = ScannerViewModel(auth, products, cart)
        vm.onCode("OYL-P-0001")
        assertTrue(vm.result.value is ScanResult.Found)
        vm.addToCart(product)
        assertEquals(1, vm.added.value)
        vm.reset()
        assertNull(vm.added.value)
        vm.onCode("nada")
        assertTrue(vm.result.value is ScanResult.NotFound)
    }
}
