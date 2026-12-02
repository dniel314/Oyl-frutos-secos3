package cl.oyl.ventas

import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotEmpty
import java.time.Instant

data class LineRequest(val productId: Long, @field:Min(value = 1, message = "La cantidad debe ser mayor que 0") val quantity: Int)
data class CartValidateRequest(@field:NotEmpty(message = "El carrito está vacío") @field:Valid val items: List<LineRequest>)
data class CreateOrderRequest(
    @field:NotEmpty(message = "El carrito está vacío") @field:Valid val items: List<LineRequest>,
    val deliveryMode: DeliveryMode,
)
data class StatusRequest(val status: OrderStatus)

data class CartValidateResponse(val valid: Boolean, val subtotal: Long, val shipping: Long, val total: Long, val issues: List<StockIssue>)

data class OrderItemDto(val productId: Long, val name: String, val unitPrice: Long, val quantity: Int)
data class OrderDto(
    val id: Long, val number: String, val userId: Long, val customerName: String, val status: OrderStatus,
    val subtotal: Long, val shipping: Long, val total: Long, val deliveryMode: DeliveryMode, val deliveryAddress: String?,
    val createdAt: Instant, val items: List<OrderItemDto>,
)

fun CustomerOrder.toDto() = OrderDto(id!!, number, userId, customerName, status, subtotal, shipping, total, deliveryMode,
    deliveryAddress, createdAt, items.map { OrderItemDto(it.productId, it.name, it.unitPrice, it.quantity) })

// ---- Contratos internos (ms-productos / ms-usuarios) ----
data class StockLine(val productId: Long, val quantity: Int)
data class StockRequest(val items: List<StockLine>)
data class StockIssue(val productId: Long, val name: String, val requested: Int, val available: Int)
data class PricedLine(val productId: Long, val name: String, val unitPrice: Long, val quantity: Int)
data class StockValidation(val ok: Boolean, val subtotal: Long, val issues: List<StockIssue>, val lines: List<PricedLine>)
data class UserInfo(val id: Long, val name: String, val address: String?)
