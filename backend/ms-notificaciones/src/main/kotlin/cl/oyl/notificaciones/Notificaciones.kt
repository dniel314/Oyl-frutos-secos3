package cl.oyl.notificaciones

import cl.oyl.common.client.InternalClientFactory
import cl.oyl.common.client.NotificationCommand
import cl.oyl.common.client.NotificationType
import cl.oyl.common.error.NotFoundException
import cl.oyl.common.security.CurrentUser
import cl.oyl.common.security.OylSecurity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.web.SecurityFilterChain
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.client.RestClient
import org.springframework.web.client.body

// ---------- Persistencia ----------
@Entity
class Notification(
    @Column(name = "user_id") var userId: Long,
    @Enumerated(EnumType.STRING) var type: NotificationType,
    var title: String,
    var message: String,
    @Column(name = "target_route") var targetRoute: String? = null,
    @Column(name = "target_id") var targetId: Long? = null,
    @Column(name = "is_read") var read: Boolean = false,
    @Column(name = "created_at") var createdAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
)

@Entity
class DeviceToken(
    @Column(name = "user_id") var userId: Long,
    @Column(unique = true, length = 512) var token: String,
    @Column(name = "updated_at") var updatedAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
)

interface NotificationRepository : JpaRepository<Notification, Long> {
    fun findAllByUserIdOrderByCreatedAtDescIdDesc(userId: Long): List<Notification>
    fun findAllByUserIdAndReadFalse(userId: Long): List<Notification>
}

interface DeviceTokenRepository : JpaRepository<DeviceToken, Long> {
    fun findByToken(token: String): DeviceToken?
    fun findAllByUserId(userId: Long): List<DeviceToken>
}

// ---------- DTO ----------
data class NotificationDto(
    val id: Long, val type: NotificationType, val title: String, val message: String, val createdAt: Instant,
    val read: Boolean, val targetRoute: String?, val targetId: Long?,
)
data class FcmTokenRequest(@field:NotBlank val token: String)

fun Notification.toDto() = NotificationDto(id!!, type, title, message, createdAt, read, targetRoute, targetId)

// ---------- Push ----------
/** Envío push. Sin credenciales de Firebase (fuera del repo) se simula escribiendo en el log. */
interface PushSender { fun send(tokens: List<String>, title: String, body: String, data: Map<String, String>) }

@Component
class LoggingPushSender : PushSender {
    private val log = LoggerFactory.getLogger(javaClass)
    override fun send(tokens: List<String>, title: String, body: String, data: Map<String, String>) {
        if (tokens.isNotEmpty()) log.info("PUSH (simulado) a {} dispositivo(s): {} — {} {}", tokens.size, title, body, data)
    }
}

/** ms-usuarios: ids de los administradores (para avisos "a todos los admin"). */
@Component
class UsuariosClient(private val factory: InternalClientFactory, @Value("\${oyl.services.usuarios-url}") baseUrl: String) {
    private val client: RestClient by lazy { factory.create(baseUrl) }

    fun adminIds(): List<Long> = factory.call("de usuarios") { client.get().uri("/internal/users/admins").retrieve().body<List<Long>>()!! }
}

// ---------- Servicio ----------
@Service
class NotificationService(
    private val notifications: NotificationRepository,
    private val devices: DeviceTokenRepository,
    private val usuarios: UsuariosClient,
    private val push: PushSender,
) {
    @Transactional
    fun create(cmd: NotificationCommand): List<Notification> {
        val targets = cmd.userId?.let { listOf(it) } ?: usuarios.adminIds()
        return targets.map { userId ->
            val n = notifications.save(Notification(userId, cmd.type, cmd.title, cmd.message, cmd.targetRoute, cmd.targetId))
            val data = buildMap { cmd.targetRoute?.let { put("route", it) }; cmd.targetId?.let { put("targetId", it.toString()) } }
            push.send(devices.findAllByUserId(userId).map { it.token }, cmd.title, cmd.message, data)
            n
        }
    }

    @Transactional(readOnly = true)
    fun list(userId: Long) = notifications.findAllByUserIdOrderByCreatedAtDescIdDesc(userId)

    @Transactional
    fun markRead(userId: Long, id: Long) {
        val n = notifications.findByIdOrNull(id)?.takeIf { it.userId == userId } ?: throw NotFoundException("Aviso")
        n.read = true
    }

    @Transactional
    fun markAllRead(userId: Long) = notifications.findAllByUserIdAndReadFalse(userId).forEach { it.read = true }

    @Transactional
    fun registerToken(userId: Long, token: String) {
        val existing = devices.findByToken(token)
        if (existing != null) {
            existing.userId = userId
            existing.updatedAt = Instant.now()
        } else {
            devices.save(DeviceToken(userId, token))
        }
    }
}

// ---------- Web ----------
@Configuration
class SecurityConfig {
    @Bean
    fun filterChain(http: HttpSecurity, oyl: OylSecurity): SecurityFilterChain = oyl.build(http) { }
}

@RestController
@RequestMapping("/api/v1")
class NotificationController(private val service: NotificationService) {
    @GetMapping("/notifications") fun list() = service.list(CurrentUser.get().id).map { it.toDto() }

    @PostMapping("/notifications/{id}/read") @ResponseStatus(HttpStatus.NO_CONTENT)
    fun read(@PathVariable id: Long) = service.markRead(CurrentUser.get().id, id)

    @PostMapping("/notifications/read-all") @ResponseStatus(HttpStatus.NO_CONTENT)
    fun readAll() = service.markAllRead(CurrentUser.get().id)

    @PostMapping("/devices/fcm-token") @ResponseStatus(HttpStatus.NO_CONTENT)
    fun token(@Valid @RequestBody r: FcmTokenRequest) = service.registerToken(CurrentUser.get().id, r.token)
}

@RestController
@RequestMapping("/internal/notifications")
class InternalNotificationController(private val service: NotificationService) {
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    fun create(@RequestBody cmd: NotificationCommand) = service.create(cmd).map { it.toDto() }
}
