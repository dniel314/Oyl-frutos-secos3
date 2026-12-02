package cl.oyl.frutossecos.data.repository.remote

import cl.oyl.frutossecos.data.local.OylDatabase
import cl.oyl.frutossecos.data.local.entity.NotificationEntity
import cl.oyl.frutossecos.data.local.entity.OrderEntity
import cl.oyl.frutossecos.data.local.entity.ProductEntity
import cl.oyl.frutossecos.data.local.entity.StoreEntity
import cl.oyl.frutossecos.data.local.entity.UserEntity
import cl.oyl.frutossecos.data.remote.ApiEndpoints
import cl.oyl.frutossecos.data.remote.dto.NotificationDto
import cl.oyl.frutossecos.data.remote.dto.OrderDto
import cl.oyl.frutossecos.data.remote.dto.ProductDto
import cl.oyl.frutossecos.data.remote.dto.StoreDto
import cl.oyl.frutossecos.data.remote.dto.UserDto
import cl.oyl.frutossecos.domain.model.DeliveryMode
import cl.oyl.frutossecos.domain.model.NotificationType
import cl.oyl.frutossecos.domain.model.OrderStatus
import cl.oyl.frutossecos.domain.model.Role
import cl.oyl.frutossecos.domain.model.StoreType
import java.time.Instant

/** Conversión DTO (backend) → entidades Room (caché). Valores desconocidos caen en un valor seguro. */
internal inline fun <reified E : Enum<E>> enumOr(value: String?, fallback: E): E =
    value?.let { v -> enumValues<E>().firstOrNull { it.name == v } } ?: fallback

internal fun parseInstant(value: String?, fallback: Long = System.currentTimeMillis()): Long =
    value?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: fallback

internal fun ProductDto.toEntity(existing: ProductEntity?, now: Long) = ProductEntity(
    id = id, name = name, categoryId = categoryId, description = description, price = price,
    presentation = presentation, weightGrams = weightGrams, origin = origin,
    imageUrl = ApiEndpoints.absoluteImageUrl(imageUrl),
    // La foto local del admin solo se conserva mientras el servidor no tenga una propia.
    imagePath = if (imageUrl.isNullOrBlank()) existing?.imagePath else null,
    stock = stock, minStock = minStock, active = active,
    qrCode = qrCode ?: "OYL-P-%04d".format(id), updatedAt = parseInstant(updatedAt, now),
)

internal fun StoreDto.toEntity() = StoreEntity(id, name, address, lat, lng, hours, enumOr(type, StoreType.TIENDA))

internal fun OrderDto.toEntity(now: Long) = OrderEntity(
    id = id, userId = userId, number = number,
    status = enumOr(status, OrderStatus.PENDIENTE_VALIDACION),
    total = total, shipping = shipping,
    deliveryMode = enumOr(deliveryMode, DeliveryMode.RETIRO),
    createdAt = parseInstant(createdAt, now), syncedAt = now,
)

internal fun NotificationDto.toEntity(userId: Long) = NotificationEntity(
    id = id, userId = userId, type = enumOr(type, NotificationType.GENERAL), title = title, message = message,
    createdAt = parseInstant(createdAt), read = read, targetRoute = targetRoute, targetId = targetId,
)

/**
 * Guarda el usuario del backend en Room usando el MISMO id del servidor, para que pedidos y
 * avisos (que llegan con ese userId) coincidan. Se conservan los datos solo locales
 * (foto, preferencia de avisos) y, si se entrega, la contraseña en hash para el login offline.
 */
internal suspend fun OylDatabase.cacheUser(dto: UserDto, passwordHash: Pair<String, String>? = null): UserEntity {
    val dao = userDao()
    dao.deleteConflicting(dto.id, dto.alias, dto.email)
    val existing = dao.getById(dto.id)
    val sameAccount = existing != null && existing.alias.equals(dto.alias, ignoreCase = true)
    val entity = UserEntity(
        id = dto.id, name = dto.name, alias = dto.alias, email = dto.email.lowercase(), phone = dto.phone,
        address = dto.address, avatarId = dto.avatarId,
        avatarUri = existing?.avatarUri.takeIf { sameAccount },
        passwordHash = passwordHash?.first ?: existing?.passwordHash.takeIf { sameAccount }.orEmpty(),
        salt = passwordHash?.second ?: existing?.salt.takeIf { sameAccount }.orEmpty(),
        role = enumOr(dto.role, Role.CLIENTE),
        notificationsEnabled = if (sameAccount) existing!!.notificationsEnabled else true,
        backendSynced = passwordHash != null || (sameAccount && existing!!.backendSynced),
    )
    dao.upsert(entity)
    return entity
}

/**
 * El administrador ve pedidos de clientes que nunca entraron en este teléfono: se crea una
 * fila mínima (alias "#id", imposible de registrar) para respetar la clave foránea local.
 */
internal suspend fun OylDatabase.ensureUser(id: Long, name: String) {
    if (userDao().getById(id) != null) return
    userDao().upsert(
        UserEntity(
            id = id, name = name.ifBlank { "Cliente $id" }, alias = "#$id", email = "#$id@oyl.invalid", phone = "",
            passwordHash = "", salt = "", role = Role.CLIENTE, backendSynced = false,
        )
    )
}
