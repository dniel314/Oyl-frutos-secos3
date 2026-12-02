package cl.oyl.frutossecos.data.remote.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/*
 * DTOs del contrato /api/v1 del backend Kotlin (a través del API Gateway).
 * Los nombres de campo son exactamente los del JSON del servidor.
 * Las fechas llegan como ISO-8601 (String) y los enums como su nombre.
 */

// ---------- Errores: {code, message, details} ----------
@Serializable
data class ErrorDto(
    val code: String? = null,
    val message: String? = null,
    /** Objeto (VALIDATION_ERROR: campo → mensaje), lista (STOCK_INSUFICIENTE) o null. */
    val details: JsonElement? = null,
)

// ---------- ms-usuarios ----------
@Serializable
data class RegisterRequestDto(
    val name: String,
    val alias: String,
    val email: String,
    val password: String,
    val phone: String,
    val address: String? = null,
    val avatarId: Int? = null,
)

@Serializable
data class LoginRequestDto(val login: String, val password: String, val role: String)

@Serializable
data class UpdateProfileRequestDto(val name: String, val phone: String, val address: String? = null, val avatarId: Int? = null)

@Serializable
data class UserDto(
    val id: Long,
    val name: String,
    val alias: String,
    val email: String,
    val phone: String,
    val address: String? = null,
    val avatarId: Int? = null,
    val role: String,
)

@Serializable
data class AuthResponseDto(val token: String, val user: UserDto)

// ---------- ms-productos ----------
@Serializable
data class ProductDto(
    val id: Long,
    val name: String,
    val categoryId: Long,
    val category: String? = null,
    val description: String,
    val price: Long,
    val presentation: String,
    val weightGrams: Int,
    val origin: String,
    val imageUrl: String? = null,
    val stock: Int,
    val minStock: Int,
    val active: Boolean,
    val qrCode: String? = null,
    val updatedAt: String? = null,
)

@Serializable
data class ProductRequestDto(
    val name: String,
    val categoryId: Long,
    val description: String,
    val price: Long,
    val presentation: String,
    val weightGrams: Int,
    val origin: String,
    val stock: Int,
    val minStock: Int,
    val active: Boolean = true,
    val imageUrl: String? = null,
)

@Serializable
data class ActiveRequestDto(val active: Boolean)

@Serializable
data class CategoryDto(val id: Long, val name: String)

@Serializable
data class StoreDto(
    val id: Long,
    val name: String,
    val address: String,
    val lat: Double,
    val lng: Double,
    val hours: String,
    val type: String,
)

@Serializable
data class MovementRequestDto(val localId: String, val productId: Long, val type: String, val quantity: Int)

@Serializable
data class MovementResponseDto(
    val localId: String,
    val productId: Long,
    val type: String,
    val quantity: Int,
    val resultingStock: Int,
    val duplicated: Boolean = false,
)

// ---------- ms-ventas ----------
@Serializable
data class LineRequestDto(val productId: Long, val quantity: Int)

@Serializable
data class CartValidateRequestDto(val items: List<LineRequestDto>)

@Serializable
data class CreateOrderRequestDto(val items: List<LineRequestDto>, val deliveryMode: String)

@Serializable
data class StockIssueDto(val productId: Long, val name: String, val requested: Int, val available: Int)

@Serializable
data class CartValidateResponseDto(
    val valid: Boolean,
    val subtotal: Long,
    val shipping: Long,
    val total: Long,
    val issues: List<StockIssueDto> = emptyList(),
)

@Serializable
data class OrderItemDto(val productId: Long, val name: String, val unitPrice: Long, val quantity: Int)

@Serializable
data class OrderDto(
    val id: Long,
    val number: String,
    val userId: Long,
    val customerName: String = "",
    val status: String,
    val subtotal: Long = 0,
    val shipping: Long,
    val total: Long,
    val deliveryMode: String,
    val deliveryAddress: String? = null,
    val createdAt: String,
    val items: List<OrderItemDto> = emptyList(),
)

@Serializable
data class StatusRequestDto(val status: String)

// ---------- ms-notificaciones ----------
@Serializable
data class NotificationDto(
    val id: Long,
    val type: String,
    val title: String,
    val message: String,
    val createdAt: String,
    val read: Boolean,
    val targetRoute: String? = null,
    val targetId: Long? = null,
)

@Serializable
data class FcmTokenRequestDto(val token: String)

// ---------- Actuator ----------
@Serializable
data class HealthDto(val status: String = "UNKNOWN")
