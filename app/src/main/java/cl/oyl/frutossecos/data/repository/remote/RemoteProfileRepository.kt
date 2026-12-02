package cl.oyl.frutossecos.data.repository.remote

import cl.oyl.frutossecos.data.local.OylDatabase
import cl.oyl.frutossecos.data.local.mapper.toDomain
import cl.oyl.frutossecos.data.remote.api.OylApi
import cl.oyl.frutossecos.data.remote.apiCall
import cl.oyl.frutossecos.data.remote.dto.UpdateProfileRequestDto
import cl.oyl.frutossecos.data.repository.ProfileRepository
import cl.oyl.frutossecos.domain.model.User
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Perfil: nombre, teléfono, dirección y avatar se guardan en ms-usuarios (PUT /users/me);
 * la dirección es la que usa ms-ventas para los pedidos con despacho.
 * La foto elegida y la preferencia de avisos son solo del teléfono.
 */
@Singleton
class RemoteProfileRepository @Inject constructor(
    private val db: OylDatabase,
    private val api: OylApi,
) : ProfileRepository {
    override fun observeUser(userId: Long): Flow<User?> = db.userDao().observeById(userId).map { it?.toDomain() }

    override suspend fun update(user: User) {
        val current = db.userDao().getById(user.id) ?: return
        val address = user.address?.trim()?.ifBlank { null }
        val serverChanged = current.name != user.name.trim() || current.phone != user.phone.trim() ||
            current.address != address || current.avatarId != user.avatarId
        var updated = current
        if (serverChanged) {
            val dto = apiCall { api.updateMe(UpdateProfileRequestDto(user.name.trim(), user.phone.trim(), address, user.avatarId)) }
            updated = updated.copy(name = dto.name, phone = dto.phone, address = dto.address, avatarId = dto.avatarId)
        }
        db.userDao().update(updated.copy(avatarUri = user.avatarUri, notificationsEnabled = user.notificationsEnabled))
    }

    /** Trae el perfil oficial del servidor (por ejemplo, después de iniciar sesión en otro equipo). */
    suspend fun refresh() {
        db.cacheUser(apiCall { api.me() })
    }
}
