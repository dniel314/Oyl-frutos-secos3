package cl.oyl.frutossecos.data.repository.remote

import androidx.room.withTransaction
import cl.oyl.frutossecos.data.local.OylDatabase
import cl.oyl.frutossecos.data.local.mapper.toDomain
import cl.oyl.frutossecos.data.remote.api.OylApi
import cl.oyl.frutossecos.data.remote.apiCall
import cl.oyl.frutossecos.data.remote.apiCallUnit
import cl.oyl.frutossecos.data.repository.NotificationRepository
import cl.oyl.frutossecos.data.repository.local.NotificationPublisher
import cl.oyl.frutossecos.domain.model.AppNotification
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Avisos de ms-notificaciones (pedidos nuevos, cambios de estado, stock bajo).
 * La bandeja local es una copia: [refresh] la reemplaza y muestra en el sistema los avisos nuevos.
 * Marcar como leído se hace primero en el servidor.
 */
@Singleton
class RemoteNotificationRepository @Inject constructor(
    private val db: OylDatabase,
    private val api: OylApi,
    private val publisher: NotificationPublisher,
) : NotificationRepository {
    private val dao = db.notificationDao()

    override fun observe(userId: Long): Flow<List<AppNotification>> = dao.observeForUser(userId).map { l -> l.map { it.toDomain() } }
    override fun observeUnreadCount(userId: Long): Flow<Int> = dao.observeUnreadCount(userId)

    override suspend fun markRead(userId: Long, id: Long) {
        apiCallUnit { api.markNotificationRead(id) }
        dao.markRead(userId, id)
    }

    override suspend fun markAllRead(userId: Long) {
        apiCallUnit { api.markAllNotificationsRead() }
        dao.markAllRead(userId)
    }

    override suspend fun refresh(userId: Long) {
        val remote = apiCall { api.notifications() }.map { it.toEntity(userId) }
        val fresh = db.withTransaction {
            val known = dao.idsForUser(userId).toSet()
            dao.deleteForUserNotIn(userId, remote.map { it.id })
            dao.upsertAll(remote)
            // En la primera descarga no se avisan los antiguos; después, solo los nuevos sin leer.
            if (known.isEmpty()) emptyList() else remote.filter { it.id !in known && !it.read }.take(MAX_ALERTS)
        }
        publisher.alertIfCurrent(fresh.map { it.id to NotificationPublisher.Pending(userId, it) })
    }

    private companion object { const val MAX_ALERTS = 3 }
}
