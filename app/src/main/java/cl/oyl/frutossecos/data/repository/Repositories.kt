package cl.oyl.frutossecos.data.repository

import cl.oyl.frutossecos.domain.logic.RegisterForm
import cl.oyl.frutossecos.domain.logic.StockIssue
import cl.oyl.frutossecos.domain.model.AppNotification
import cl.oyl.frutossecos.domain.model.CartLine
import cl.oyl.frutossecos.domain.model.Category
import cl.oyl.frutossecos.domain.model.DeliveryMode
import cl.oyl.frutossecos.domain.model.MovementType
import cl.oyl.frutossecos.domain.model.Order
import cl.oyl.frutossecos.domain.model.OrderItem
import cl.oyl.frutossecos.domain.model.OrderStatus
import cl.oyl.frutossecos.domain.model.Product
import cl.oyl.frutossecos.domain.model.Role
import cl.oyl.frutossecos.domain.model.Store
import cl.oyl.frutossecos.domain.model.User
import kotlinx.coroutines.flow.Flow

/*
 * Contratos de datos. Implementaciones:
 *  - Remote (por defecto): Retrofit + OkHttp contra el API Gateway, con Room como caché.
 *  - Local: 100 % Room/SQLite (modo sin backend y pruebas JVM).
 * Las pantallas solo conocen estas interfaces.
 */

/**
 * Errores de autenticación. CONNECTION = sin red / timeout (único caso de "Sin conexión").
 * VALIDATION y SERVER llevan el mensaje real del backend en [AuthException.detail].
 */
enum class AuthError { INVALID_CREDENTIALS, ALIAS_TAKEN, EMAIL_TAKEN, CONNECTION, VALIDATION, SERVER }
class AuthException(val error: AuthError, val detail: String? = null) : Exception(detail ?: error.name)

/** Errores de negocio de pedidos e inventario. */
class StockException(val issues: List<StockIssue>) : Exception("Stock insuficiente")
class EmptyCartException : Exception("Carrito vacío")
class InvalidTransitionException : Exception("Transición de estado no permitida")

interface ProductRepository {
    fun observeCatalog(query: String = "", categoryId: Long? = null, onlyActive: Boolean = true): Flow<List<Product>>
    fun observeAll(): Flow<List<Product>>
    fun observeCategories(): Flow<List<Category>>
    fun observeProduct(id: Long): Flow<Product?>
    fun observeLowStock(): Flow<List<Product>>
    suspend fun findByQr(raw: String): Product?
    suspend fun save(draft: ProductDraft): Long
    suspend fun setActive(id: Long, active: Boolean)
    /** Descarga catálogo y categorías del backend (no-op en modo local). */
    suspend fun refresh() {}
}

data class ProductDraft(
    val id: Long? = null,
    val name: String,
    val categoryId: Long,
    val description: String,
    val price: Long,
    val presentation: String,
    val weightGrams: Int,
    val origin: String,
    val imagePath: String?,
    val stock: Int,
    val minStock: Int,
    val active: Boolean = true,
)

interface CartRepository {
    fun observeLines(userId: Long): Flow<List<CartLine>>
    fun observeCount(userId: Long): Flow<Int>
    /** Agrega [quantity] unidades respetando el stock. Devuelve la cantidad final en el carrito. */
    suspend fun add(userId: Long, productId: Long, quantity: Int = 1): Int
    suspend fun setQuantity(userId: Long, productId: Long, quantity: Int)
    suspend fun remove(userId: Long, productId: Long)
    suspend fun clear(userId: Long)
}

interface OrderRepository {
    /** Crea el pedido de forma transaccional: valida y descuenta stock, vacía el carrito y notifica. */
    suspend fun placeOrder(userId: Long, mode: DeliveryMode): Order
    fun observeOrders(userId: Long, role: Role, status: OrderStatus? = null): Flow<List<Order>>
    fun observeOrder(orderId: Long): Flow<Order?>
    fun observeItems(orderId: Long): Flow<List<OrderItem>>
    fun observePendingCount(): Flow<Int>
    suspend fun updateStatus(orderId: Long, status: OrderStatus)
    /** Descarga los pedidos visibles para la sesión (no-op en modo local). */
    suspend fun refresh() {}
}

interface InventoryRepository {
    /** Registra una entrada/salida. Devuelve el nuevo stock. */
    suspend fun adjust(productId: Long, type: MovementType, quantity: Int): Int
    fun observePendingMovements(): Flow<Int>
    /** Reenvía la cola de movimientos pendientes. Devuelve cuántos se sincronizaron. */
    suspend fun flush(): Int = 0
}

interface StoreRepository {
    fun observeStores(): Flow<List<Store>>
    suspend fun refresh() {}
}

interface NotificationRepository {
    fun observe(userId: Long): Flow<List<AppNotification>>
    fun observeUnreadCount(userId: Long): Flow<Int>
    suspend fun markRead(userId: Long, id: Long)
    suspend fun markAllRead(userId: Long)
    suspend fun refresh(userId: Long) {}
}

interface ProfileRepository {
    fun observeUser(userId: Long): Flow<User?>
    suspend fun update(user: User)
}
