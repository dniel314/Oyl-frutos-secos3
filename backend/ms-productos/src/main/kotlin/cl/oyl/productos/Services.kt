package cl.oyl.productos

import cl.oyl.common.error.BadRequestException
import cl.oyl.common.error.ConflictException
import cl.oyl.common.error.NotFoundException
import java.time.Instant
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** Se publica dentro de la transacción y se envía a ms-notificaciones solo si hace commit. */
data class LowStockEvent(val productId: Long, val name: String, val stock: Int)

fun stockConflict(issues: List<StockIssue>) =
    ConflictException("STOCK_INSUFICIENTE", "No hay stock suficiente para algunos productos", issues)

@Service
class ProductService(
    private val products: ProductRepository,
    private val categories: CategoryRepository,
) {
    @Transactional(readOnly = true)
    fun search(categoryId: Long?, q: String?, active: Boolean?, lowStock: Boolean = false): List<Product> {
        val query = q?.trim().orEmpty()
        return products.findAll().asSequence()
            .filter { categoryId == null || it.category.id == categoryId }
            .filter { query.isEmpty() || it.name.contains(query, true) || it.description.contains(query, true) }
            .filter { active == null || it.active == active }
            .filter { !lowStock || it.stock <= it.minStock }
            .sortedBy { it.name }
            .toList()
    }

    @Transactional(readOnly = true)
    fun get(id: Long): Product = products.findByIdOrNull(id) ?: throw NotFoundException("Producto")

    @Transactional(readOnly = true)
    fun byQr(code: String): Product = products.findByQrCodeIgnoreCase(code.trim()) ?: throw NotFoundException("Producto")

    @Transactional(readOnly = true)
    fun categories(): List<Category> = categories.findAllByOrderById()

    @Transactional
    fun create(r: ProductRequest): Product {
        val p = products.saveAndFlush(
            Product(r.name.trim(), category(r.categoryId), r.description.trim(), r.price, r.presentation.trim(), r.weightGrams,
                r.origin.trim(), r.imageUrl, r.stock, r.minStock, r.active),
        )
        p.qrCode = qrFor(p.id!!)
        return p
    }

    @Transactional
    fun update(id: Long, r: ProductRequest): Product = get(id).apply {
        name = r.name.trim(); category = category(r.categoryId); description = r.description.trim(); price = r.price
        presentation = r.presentation.trim(); weightGrams = r.weightGrams; origin = r.origin.trim(); stock = r.stock
        minStock = r.minStock; active = r.active; r.imageUrl?.let { imageUrl = it }; updatedAt = Instant.now()
    }

    @Transactional
    fun setActive(id: Long, active: Boolean): Product = get(id).apply { this.active = active; updatedAt = Instant.now() }

    @Transactional
    fun setImage(id: Long, url: String): Product = get(id).apply { imageUrl = url; updatedAt = Instant.now() }

    private fun category(id: Long) = categories.findByIdOrNull(id) ?: throw BadRequestException("INVALID_CATEGORY", "Categoría inválida")

    companion object { fun qrFor(id: Long) = "OYL-P-%04d".format(id) }
}

@Service
class StockService(
    private val products: ProductRepository,
    private val movements: StockMovementRepository,
    private val events: ApplicationEventPublisher,
) {
    /** Revisa disponibilidad y precios sin modificar nada (validación del carrito). */
    @Transactional(readOnly = true)
    fun validate(lines: List<StockLine>): StockValidation {
        val merged = merge(lines)
        val byId = products.findAllById(merged.keys).associateBy { it.id!! }
        val issues = issuesFor(merged, byId)
        val priced = merged.mapNotNull { (id, q) -> byId[id]?.let { PricedLine(id, it.name, it.price, q) } }
        return StockValidation(issues.isEmpty(), priced.sumOf { it.unitPrice * it.quantity }, issues, priced)
    }

    /** Descuenta stock de TODOS los ítems en una transacción (o de ninguno → 409 STOCK_INSUFICIENTE). */
    @Transactional
    fun reserve(lines: List<StockLine>): List<PricedLine> {
        val merged = merge(lines)
        if (merged.isEmpty()) throw BadRequestException("EMPTY_CART", "El carrito está vacío")
        val locked = products.lockAll(merged.keys).associateBy { it.id!! }
        val issues = issuesFor(merged, locked)
        if (issues.isNotEmpty()) throw stockConflict(issues)
        return merged.map { (id, qty) ->
            val p = locked.getValue(id)
            change(p, -qty)
            PricedLine(id, p.name, p.price, qty)
        }
    }

    /** Devuelve stock (pedido cancelado o compensación si falla la creación del pedido). */
    @Transactional
    fun release(lines: List<StockLine>) {
        val merged = merge(lines)
        products.lockAll(merged.keys).forEach { p -> change(p, merged.getValue(p.id!!)) }
    }

    /** Entrada/salida manual del administrador, idempotente por `localId`. */
    @Transactional
    fun movement(r: MovementRequest): Pair<StockMovement, Boolean> {
        movements.findByLocalId(r.localId)?.let { return it to true }
        val p = products.lockAll(listOf(r.productId)).firstOrNull() ?: throw NotFoundException("Producto")
        if (r.type == MovementType.SALIDA && r.quantity > p.stock)
            throw stockConflict(listOf(StockIssue(p.id!!, p.name, r.quantity, p.stock)))
        change(p, if (r.type == MovementType.ENTRADA) r.quantity else -r.quantity)
        return movements.save(StockMovement(r.localId, p.id!!, r.type, r.quantity, p.stock)) to false
    }

    private fun change(p: Product, delta: Int) {
        val before = p.stock
        p.stock += delta
        p.updatedAt = Instant.now()
        if (before > p.minStock && p.stock <= p.minStock) events.publishEvent(LowStockEvent(p.id!!, p.name, p.stock))
    }

    private fun issuesFor(merged: Map<Long, Int>, byId: Map<Long, Product>) = merged.mapNotNull { (id, qty) ->
        val p = byId[id]
        val available = if (p == null || !p.active) 0 else p.stock
        if (qty > available) StockIssue(id, p?.name ?: "#$id", qty, available) else null
    }

    private fun merge(lines: List<StockLine>): Map<Long, Int> =
        lines.filter { it.quantity > 0 }.groupBy { it.productId }.mapValues { (_, l) -> l.sumOf { it.quantity } }.toSortedMap()
}
