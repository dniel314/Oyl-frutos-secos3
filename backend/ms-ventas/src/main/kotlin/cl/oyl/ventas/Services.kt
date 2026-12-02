package cl.oyl.ventas

import cl.oyl.common.client.NotificationType
import cl.oyl.common.client.NotificationsClient
import cl.oyl.common.error.BadRequestException
import cl.oyl.common.error.ConflictException
import cl.oyl.common.error.NotFoundException
import cl.oyl.common.security.CurrentUser
import org.slf4j.LoggerFactory
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

@Service
class OrderService(
    private val orders: OrderRepository,
    private val productos: ProductosClient,
    private val usuarios: UsuariosClient,
    private val notifications: NotificationsClient,
    private val tx: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun validate(items: List<LineRequest>, mode: DeliveryMode = DeliveryMode.RETIRO): CartValidateResponse {
        val v = productos.validate(items.map { StockLine(it.productId, it.quantity) })
        val shipping = OrderRules.shipping(v.subtotal, mode)
        return CartValidateResponse(v.ok, v.subtotal, shipping, v.subtotal + shipping, v.issues)
    }

    /**
     * Saga simple: 1) ms-productos descuenta stock de forma atómica (409 si falta),
     * 2) se guarda el pedido; si falla, se compensa liberando el stock. 3) avisos (best effort).
     */
    fun place(current: CurrentUser, items: List<LineRequest>, mode: DeliveryMode): CustomerOrder {
        val user = usuarios.get(current.id)
        if (mode == DeliveryMode.DESPACHO && user.address.isNullOrBlank())
            throw BadRequestException("ADDRESS_REQUIRED", "Agrega una dirección en tu perfil para pedir despacho")
        val lines = items.map { StockLine(it.productId, it.quantity) }
        val priced = productos.reserve(lines)
        val order = try {
            tx.execute { save(user, priced, mode) }!!
        } catch (e: Exception) {
            log.error("Fallo al guardar el pedido; se libera el stock reservado", e)
            runCatching { productos.release(priced.map { StockLine(it.productId, it.quantity) }) }
            throw e
        }
        notifications.toAdmins(NotificationType.NUEVO_PEDIDO, "Nuevo pedido ${order.number}",
            "${user.name} realizó un pedido por $${order.total}", "orders", order.id)
        notifications.toUser(user.id, NotificationType.CAMBIO_ESTADO, "Pedido ${order.number} recibido",
            "Tu pedido quedó pendiente de validación", "orders", order.id)
        return order
    }

    private fun save(user: UserInfo, priced: List<PricedLine>, mode: DeliveryMode): CustomerOrder {
        val order = CustomerOrder(user.id, user.name, mode, if (mode == DeliveryMode.DESPACHO) user.address else null)
        priced.forEach { order.items += OrderItem(order, it.productId, it.name, it.unitPrice, it.quantity) }
        order.subtotal = order.items.sumOf { it.unitPrice * it.quantity }
        order.shipping = OrderRules.shipping(order.subtotal, mode)
        order.total = order.subtotal + order.shipping
        orders.saveAndFlush(order)
        order.number = OrderRules.number(order.id!!)
        return order
    }

    fun list(current: CurrentUser, status: OrderStatus?): List<CustomerOrder> =
        (if (current.isAdmin) orders.findAllByOrderByCreatedAtDesc() else orders.findAllByUserIdOrderByCreatedAtDesc(current.id))
            .filter { status == null || it.status == status }

    fun get(current: CurrentUser, id: Long): CustomerOrder {
        val o = orders.findByIdOrNull(id) ?: throw NotFoundException("Pedido")
        if (!current.isAdmin && o.userId != current.id) throw NotFoundException("Pedido")
        return o
    }

    fun changeStatus(id: Long, to: OrderStatus): CustomerOrder {
        val o = tx.execute {
            val o = orders.findByIdOrNull(id) ?: throw NotFoundException("Pedido")
            if (!OrderRules.canTransition(o.status, to))
                throw ConflictException("INVALID_TRANSITION", "No se puede pasar de ${o.status} a $to")
            o.status = to
            o
        }!!
        if (to == OrderStatus.CANCELADO) productos.release(o.items.map { StockLine(it.productId, it.quantity) })
        notifications.toUser(o.userId, NotificationType.CAMBIO_ESTADO, "Pedido ${o.number}",
            "Nuevo estado: ${to.name.replace('_', ' ').lowercase()}", "orders", o.id)
        return o
    }
}
