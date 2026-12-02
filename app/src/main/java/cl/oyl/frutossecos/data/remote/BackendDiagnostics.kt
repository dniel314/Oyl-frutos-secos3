package cl.oyl.frutossecos.data.remote

import cl.oyl.frutossecos.data.remote.api.OylApi
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import retrofit2.Response

/** Estado de un servicio para la pantalla de diagnóstico. */
data class ServiceStatus(
    val endpoint: ServiceEndpoint,
    val online: Boolean,
    val latencyMs: Long,
    val detail: String,
)

/**
 * Comprueba el backend a través del API Gateway, con las mismas llamadas Retrofit de la app:
 *  - api-gateway: `/actuator/health`.
 *  - cada microservicio: una ruta pública o protegida suya. Un 401/403 también cuenta como
 *    "en línea" (el servicio respondió); 503/504 del gateway significa que no está disponible.
 */
@Singleton
class BackendDiagnostics @Inject constructor(private val api: OylApi) {

    private val probes: List<Pair<String, suspend () -> Response<*>>> = listOf(
        "api-gateway" to { api.gatewayHealth() },
        "ms-usuarios" to { api.me() },
        "ms-productos" to { api.categories() },
        "ms-ventas" to { api.orders() },
        "ms-notificaciones" to { api.notifications() },
    )

    suspend fun checkAll(): List<ServiceStatus> = coroutineScope {
        probes.map { (name, probe) -> async { check(name, probe) } }.awaitAll()
    }

    private suspend fun check(name: String, probe: suspend () -> Response<*>): ServiceStatus {
        val endpoint = ServiceEndpoint(name, ApiEndpoints.gatewayRoot)
        val started = System.nanoTime()
        val outcome = runCatching { probe() }
        val elapsed = (System.nanoTime() - started) / 1_000_000
        val response = outcome.getOrElse { return ServiceStatus(endpoint, false, elapsed, ApiErrors.fromThrowable(it).message) }
        val online = response.isSuccessful || response.code() == 401 || response.code() == 403
        val detail = if (online) "En línea" else ApiErrors.fromResponse(response).message
        return ServiceStatus(endpoint, online, elapsed, detail)
    }
}
