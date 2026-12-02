package cl.oyl.frutossecos.data.repository.remote

import androidx.room.withTransaction
import cl.oyl.frutossecos.data.local.OylDatabase
import cl.oyl.frutossecos.data.local.entity.OrderItemEntity
import cl.oyl.frutossecos.data.local.mapper.toDomain
import cl.oyl.frutossecos.data.remote.ApiException
import cl.oyl.frutossecos.data.remote.api.OylApi
import cl.oyl.frutossecos.data.remote.apiCall
import cl.oyl.frutossecos.data.remote.dto.CreateOrderRequestDto
import cl.oyl.frutossecos.data.remote.dto.LineRequestDto
import cl.oyl.frutossecos.data.remote.dto.OrderDto
import cl.oyl.frutossecos.data.remote.dto.StatusRequestDto
import cl.oyl.frutossecos.data.repository.EmptyCartException
import cl.oyl.frutossecos.data.repository.InvalidTransitionException
import cl.oyl.frutossecos.data.repository.OrderRepository
import cl.oyl.frutossecos.domain.logic.CartRules
import cl.oyl.frutossecos.domain.logic.OrderRules
import cl.oyl.frutossecos.domain.logic.StockIssue
import cl.oyl.frutossecos.data.repository.StockException
import cl.oyl.frutossecos.domain.model.DeliveryMode
import cl.oyl.frutossecos.domain.model.Order
import cl.oyl.frutossecos.domain.model.OrderItem
import cl.oyl.frutossecos.domain.model.OrderStatus
import cl.oyl.frutossecos.domain.model.Role
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Pedidos en ms-ventas. Crear y cambiar estado REQUIEREN el backend (descuenta/libera stock
 * de forma transaccional en ms-productos); Room guarda una copia para listar sin red.
 */
@Singleton
class RemoteOrderRepository @Inject constructor(
    private val db: OylDatabase,
    private val api: OylApi,
    private val products: RemoteProductRepository,
) : OrderRepository {
    private val dao = db.orderDao()
    private val mutex = Mutex()

    override suspend fun placeOrder(userId: Long, mode: DeliveryMode): Order {
        val lines = db.cartDao().getLines(userId).map { it.toDomain() }
        if (lines.isEmpty()) throw EmptyCartException()
        CartRules.issues(lines).takeIf { it.isNotEmpty() }?.let { throw StockException(it) }

        val request = CreateOrderRequestDto(lines.map { LineRequestDto(it.productId, it.quantity) }, mode.name)
        val created = try {
            apiCall { api.createOrder(request) }
        } catch (e: ApiException) {
            if (e.code == "STOCK_INSUFICIENTE") {
                runCatching { products.refresh() }
                val issues = e.stockIssues().map { StockIssue(it.productId, it.name, it.requested, it.available) }
                throw StockException(issues.ifEmpty { lines.map { StockIssue(it.productId, it.name, it.quantity, 0) } })
            }
            throw e
        }
        db.withTransaction {
            cacheInTx(listOf(created))
            db.cartDao().clear(userId)
        }
        runCatching { products.refresh() } // stock actualizado; si falla queda la caché anterior
        return dao.getById(created.id)!!.toDomain()
    }

    override fun observeOrders(userId: Long, role: Role, status: OrderStatus?): Flow<List<Order>> =
        (if (role == Role.ADMINISTRADOR) dao.observeAll(status) else dao.observeForUser(userId, status))
            .map { l -> l.map { it.toDomain() } }

    override fun observeOrder(orderId: Long): Flow<Order?> = dao.observeById(orderId).map { it?.toDomain() }
    override fun observeItems(orderId: Long): Flow<List<OrderItem>> = dao.observeItems(orderId).map { l -> l.map { it.toDomain() } }
    override fun observePendingCount(): Flow<Int> = dao.observeCountByStatus(OrderStatus.PENDIENTE_VALIDACION)

    override suspend fun updateStatus(orderId: Long, status: OrderStatus) {
        val current = dao.getById(orderId)
        if (current != null && !OrderRules.canTransition(current.status, status)) throw InvalidTransitionException()
        val updated = try {
            apiCall { api.updateOrderStatus(orderId, StatusRequestDto(status.name)) }
        } catch (e: ApiException) {
            if (e.code == "INVALID_TRANSITION") throw InvalidTransitionException()
            throw e
        }
        db.withTransaction { cacheInTx(listOf(updated)) }
        if (status == OrderStatus.CANCELADO) runCatching { products.refresh() } // stock liberado
    }

    /** Descarga los pedidos visibles para la sesión (cliente: los suyos; admin: todos). */
    override suspend fun refresh() = mutex.withLock {
        val orders = apiCall { api.orders() }
        db.withTransaction { cacheInTx(orders) }
    }

    private suspend fun cacheInTx(orders: List<OrderDto>) {
        val now = System.currentTimeMillis()
        orders.forEach { o ->
            db.ensureUser(o.userId, o.customerName)
            dao.deleteByNumberExcept(o.number, o.id) // pedidos de un modo local anterior
            dao.upsertOrder(o.toEntity(now))
            if (o.items.isNotEmpty()) {
                dao.deleteItems(o.id)
                dao.insertItems(o.items.map { OrderItemEntity(o.id, it.productId, it.name, it.unitPrice, it.quantity) })
            }
        }
    }
}
