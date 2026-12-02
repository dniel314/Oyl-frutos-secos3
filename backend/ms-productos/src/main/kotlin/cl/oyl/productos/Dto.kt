package cl.oyl.productos

import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Size
import java.time.Instant

data class ProductDto(
    val id: Long, val name: String, val categoryId: Long, val category: String, val description: String, val price: Long,
    val presentation: String, val weightGrams: Int, val origin: String, val imageUrl: String?, val stock: Int,
    val minStock: Int, val active: Boolean, val qrCode: String?, val updatedAt: Instant,
)

data class ProductRequest(
    @field:NotBlank(message = "El nombre es obligatorio") @field:Size(max = 80, message = "Máximo 80 caracteres") val name: String,
    val categoryId: Long,
    @field:NotBlank(message = "La descripción es obligatoria") val description: String,
    @field:Min(value = 1, message = "El precio debe ser mayor que 0") val price: Long,
    @field:NotBlank(message = "La presentación es obligatoria") val presentation: String,
    @field:Min(value = 1, message = "El peso debe ser mayor que 0") val weightGrams: Int,
    @field:NotBlank(message = "El origen es obligatorio") val origin: String,
    @field:Min(value = 0, message = "El stock no puede ser negativo") val stock: Int,
    @field:Min(value = 0, message = "El stock mínimo no puede ser negativo") val minStock: Int,
    val active: Boolean = true,
    val imageUrl: String? = null,
)

data class ActiveRequest(val active: Boolean)
data class CategoryDto(val id: Long, val name: String)
data class StoreDto(val id: Long, val name: String, val address: String, val lat: Double, val lng: Double, val hours: String, val type: StoreType)

data class MovementRequest(
    @field:NotBlank val localId: String,
    val productId: Long,
    val type: MovementType,
    @field:Min(value = 1, message = "La cantidad debe ser mayor que 0") val quantity: Int,
)
data class MovementResponse(val localId: String, val productId: Long, val type: MovementType, val quantity: Int, val resultingStock: Int, val duplicated: Boolean)

// ---- Contrato interno con ms-ventas ----
data class StockLine(val productId: Long, @field:Min(1) val quantity: Int)
data class StockRequest(@field:NotEmpty @field:Valid val items: List<StockLine>)
data class StockIssue(val productId: Long, val name: String, val requested: Int, val available: Int)
data class PricedLine(val productId: Long, val name: String, val unitPrice: Long, val quantity: Int)
data class StockValidation(val ok: Boolean, val subtotal: Long, val issues: List<StockIssue>, val lines: List<PricedLine>)

fun Product.toDto() = ProductDto(id!!, name, category.id!!, category.name, description, price, presentation, weightGrams, origin,
    imageUrl, stock, minStock, active, qrCode, updatedAt)
fun Category.toDto() = CategoryDto(id!!, name)
fun Store.toDto() = StoreDto(id!!, name, address, lat, lng, hours, type)
