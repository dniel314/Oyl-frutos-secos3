package cl.oyl.frutossecos.data.sync

import cl.oyl.frutossecos.data.remote.ApiException
import cl.oyl.frutossecos.data.repository.AuthRepository
import cl.oyl.frutossecos.data.repository.InventoryRepository
import cl.oyl.frutossecos.data.repository.NotificationRepository
import cl.oyl.frutossecos.data.repository.OrderRepository
import cl.oyl.frutossecos.data.repository.ProductRepository
import cl.oyl.frutossecos.data.repository.StoreRepository
import cl.oyl.frutossecos.domain.model.Role
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Resultado de una sincronización: qué partes fallaron y el mensaje del primer error. */
data class SyncReport(val failed: List<String> = emptyList(), val firstError: ApiException? = null) {
    val ok: Boolean get() = failed.isEmpty()
}

/**
 * Sincroniza la caché Room con el backend usando los repositorios (todas las llamadas son Retrofit).
 * - Catálogo y tiendas: siempre (son públicos).
 * - Pedidos y avisos: solo con sesión; la cola de inventario solo para administradores.
 * Nunca lanza: cada parte que falla queda en el [SyncReport] y la app sigue con la caché.
 */
@Singleton
class BackendSync @Inject constructor(
    private val auth: AuthRepository,
    private val products: ProductRepository,
    private val stores: StoreRepository,
    private val orders: OrderRepository,
    private val notifications: NotificationRepository,
    private val inventory: InventoryRepository,
) {
    suspend fun syncAll(): SyncReport {
        val failed = mutableListOf<String>()
        var first: ApiException? = null
        suspend fun step(name: String, block: suspend () -> Unit) {
            try { block() } catch (e: ApiException) { failed += name; if (first == null) first = e }
        }
        step("catalogo") { products.refresh() }
        step("tiendas") { stores.refresh() }
        val session = auth.currentSession()
        if (session?.token != null) {
            if (session.role == Role.ADMINISTRADOR) step("inventario") { inventory.flush() }
            step("pedidos") { orders.refresh() }
            step("avisos") { notifications.refresh(session.userId) }
        }
        return SyncReport(failed, first)
    }

    /** Sincroniza al iniciar, en cada cambio de sesión y luego cada [periodMs] mientras viva el proceso. */
    fun start(scope: CoroutineScope, periodMs: Long = DEFAULT_PERIOD_MS) {
        scope.launch {
            auth.session.map { it?.userId to it?.token }.distinctUntilChanged().collect { syncAll() }
        }
        scope.launch {
            while (isActive) {
                delay(periodMs)
                syncAll()
            }
        }
    }

    companion object { const val DEFAULT_PERIOD_MS = 45_000L }
}
