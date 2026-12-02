package cl.oyl.ventas

import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.OneToMany
import jakarta.persistence.Table
import java.time.Instant
import org.springframework.data.jpa.repository.JpaRepository

enum class OrderStatus { PENDIENTE_VALIDACION, CONFIRMADO, PREPARADO, ENTREGADO, CANCELADO }
enum class DeliveryMode { RETIRO, DESPACHO }

@Entity
@Table(name = "orders")
class CustomerOrder(
    @Column(name = "user_id") var userId: Long,
    @Column(name = "customer_name") var customerName: String,
    @Enumerated(EnumType.STRING) @Column(name = "delivery_mode") var deliveryMode: DeliveryMode,
    @Column(name = "delivery_address") var deliveryAddress: String? = null,
    @Column(name = "order_number") var number: String = "",
    @Enumerated(EnumType.STRING) var status: OrderStatus = OrderStatus.PENDIENTE_VALIDACION,
    var subtotal: Long = 0,
    var shipping: Long = 0,
    var total: Long = 0,
    @Column(name = "created_at") var createdAt: Instant = Instant.now(),
    @OneToMany(mappedBy = "order", cascade = [CascadeType.ALL], orphanRemoval = true, fetch = FetchType.EAGER)
    var items: MutableList<OrderItem> = mutableListOf(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
)

@Entity
@Table(name = "order_item")
class OrderItem(
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "order_id") var order: CustomerOrder,
    @Column(name = "product_id") var productId: Long,
    var name: String,
    @Column(name = "unit_price") var unitPrice: Long,
    var quantity: Int,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
)

interface OrderRepository : JpaRepository<CustomerOrder, Long> {
    fun findAllByUserIdOrderByCreatedAtDesc(userId: Long): List<CustomerOrder>
    fun findAllByOrderByCreatedAtDesc(): List<CustomerOrder>
}

/** Reglas de negocio compartidas con la app (BusinessRules). */
object OrderRules {
    const val SHIPPING_FEE = 2_500L
    const val FREE_SHIPPING_FROM = 25_000L

    fun shipping(subtotal: Long, mode: DeliveryMode) =
        if (mode == DeliveryMode.RETIRO || subtotal >= FREE_SHIPPING_FROM) 0L else SHIPPING_FEE

    fun number(id: Long) = "OYL-%06d".format(id)

    fun canTransition(from: OrderStatus, to: OrderStatus) = when (to) {
        OrderStatus.CANCELADO -> from == OrderStatus.PENDIENTE_VALIDACION || from == OrderStatus.CONFIRMADO
        else -> from != OrderStatus.CANCELADO && from != OrderStatus.ENTREGADO && to.ordinal == from.ordinal + 1
    }
}
