package cl.oyl.frutossecos.data.repository.remote

import cl.oyl.frutossecos.data.local.OylDatabase
import cl.oyl.frutossecos.data.local.entity.PendingStockMovementEntity
import cl.oyl.frutossecos.data.remote.ApiException
import cl.oyl.frutossecos.data.remote.api.OylApi
import cl.oyl.frutossecos.data.remote.apiCall
import cl.oyl.frutossecos.data.remote.dto.MovementRequestDto
import cl.oyl.frutossecos.data.repository.InventoryRepository
import cl.oyl.frutossecos.data.repository.StockException
import cl.oyl.frutossecos.domain.logic.StockIssue
import cl.oyl.frutossecos.domain.model.MovementType
import cl.oyl.frutossecos.domain.model.SyncStatus
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Inventario offline-first contra ms-productos (POST /inventory/movements, idempotente por localId).
 *
 * 1. El movimiento se guarda en la cola local (PENDIENTE) y el stock local cambia al instante.
 * 2. Se envía al backend: si responde, queda SINCRONIZADO y el stock local toma el valor oficial.
 * 3. Sin red queda PENDIENTE y [flush] lo reenvía después (el localId evita duplicarlo).
 * 4. Si el servidor lo rechaza (p. ej. stock insuficiente) queda en ERROR y se revierte el stock local.
 */
@Singleton
class RemoteInventoryRepository @Inject constructor(
    private val db: OylDatabase,
    private val api: OylApi,
) : InventoryRepository {
    private val queue = db.pendingStockMovementDao()
    private val mutex = Mutex()

    override suspend fun adjust(productId: Long, type: MovementType, quantity: Int): Int {
        require(quantity > 0) { "La cantidad debe ser mayor a 0" }
        val product = db.productDao().getById(productId) ?: throw IllegalArgumentException("Producto no existe")
        val localStock = if (type == MovementType.ENTRADA) product.stock + quantity else {
            if (quantity > product.stock) throw StockException(listOf(StockIssue(product.id, product.name, quantity, product.stock)))
            product.stock - quantity
        }
        val movement = PendingStockMovementEntity(UUID.randomUUID().toString(), productId, type, quantity, System.currentTimeMillis())
        queue.insert(movement)
        db.productDao().updateStock(productId, localStock, System.currentTimeMillis())
        return when (val result = send(movement)) {
            is Sent.Ok -> result.stock
            Sent.Offline -> localStock
            is Sent.Rejected -> {
                db.productDao().updateStock(productId, product.stock, System.currentTimeMillis())
                throw result.error
            }
        }
    }

    override fun observePendingMovements(): Flow<Int> =
        queue.observeAll().map { l -> l.count { it.syncStatus != SyncStatus.SINCRONIZADO } }

    /** Reenvía los movimientos PENDIENTE en orden. Se detiene al primer fallo de red. */
    override suspend fun flush(): Int = mutex.withLock {
        var sent = 0
        for (m in queue.getPending().filter { it.syncStatus == SyncStatus.PENDIENTE }) {
            when (send(m)) {
                is Sent.Ok -> sent++
                Sent.Offline -> break
                is Sent.Rejected -> Unit
            }
        }
        sent
    }

    private sealed interface Sent {
        data class Ok(val stock: Int) : Sent
        data object Offline : Sent
        data class Rejected(val error: ApiException) : Sent
    }

    private suspend fun send(m: PendingStockMovementEntity): Sent = try {
        val res = apiCall { api.postMovement(MovementRequestDto(m.localId, m.productId, m.type.name, m.quantity)) }
        queue.updateStatus(m.localId, SyncStatus.SINCRONIZADO)
        db.productDao().updateStock(m.productId, res.resultingStock, System.currentTimeMillis())
        Sent.Ok(res.resultingStock)
    } catch (e: ApiException) {
        if (e.isConnectivity) Sent.Offline
        else {
            queue.updateStatus(m.localId, SyncStatus.ERROR)
            Sent.Rejected(e)
        }
    }
}
