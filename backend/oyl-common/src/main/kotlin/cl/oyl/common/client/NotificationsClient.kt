package cl.oyl.common.client

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient

/** Tipos de aviso (mismos nombres que el enum NotificationType de la app). */
enum class NotificationType { NUEVO_PEDIDO, CAMBIO_ESTADO, STOCK_BAJO, GENERAL }

/** Cuerpo de POST /internal/notifications en ms-notificaciones. `userId = null` → a todos los administradores. */
data class NotificationCommand(
    val userId: Long?,
    val type: NotificationType,
    val title: String,
    val message: String,
    val targetRoute: String? = null,
    val targetId: Long? = null,
)

/**
 * Cliente de ms-notificaciones. Es "best effort": si el servicio de avisos está caído,
 * el pedido o el movimiento de stock igual se completan (solo se registra una advertencia).
 */
@Component
class NotificationsClient(
    factory: InternalClientFactory,
    @Value("\${oyl.services.notificaciones-url:http://ms-notificaciones}") baseUrl: String,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val client: RestClient by lazy { factory.create(baseUrl) }

    fun send(cmd: NotificationCommand): Boolean = try {
        client.post().uri("/internal/notifications").body(cmd).retrieve().toBodilessEntity()
        true
    } catch (e: Exception) {
        log.warn("No se pudo enviar el aviso '{}': {}", cmd.title, e.message)
        false
    }

    fun toUser(userId: Long, type: NotificationType, title: String, message: String, route: String? = null, targetId: Long? = null) =
        send(NotificationCommand(userId, type, title, message, route, targetId))

    fun toAdmins(type: NotificationType, title: String, message: String, route: String? = null, targetId: Long? = null) =
        send(NotificationCommand(null, type, title, message, route, targetId))
}
