package cl.oyl.usuarios

import cl.oyl.common.security.Role
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import org.springframework.data.jpa.repository.JpaRepository

@Entity
@Table(name = "users")
class UserAccount(
    var name: String,
    @Column(unique = true) var alias: String,
    @Column(unique = true) var email: String,
    var phone: String,
    var address: String? = null,
    @Column(name = "avatar_id") var avatarId: Int? = null,
    @Column(name = "password_hash") var passwordHash: String,
    @Enumerated(EnumType.STRING) var role: Role = Role.CLIENTE,
    @Column(name = "created_at") var createdAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
)

interface UserRepository : JpaRepository<UserAccount, Long> {
    fun findByAliasIgnoreCase(alias: String): UserAccount?
    fun findByEmailIgnoreCase(email: String): UserAccount?
    fun existsByAliasIgnoreCase(alias: String): Boolean
    fun existsByEmailIgnoreCase(email: String): Boolean
    fun findAllByRoleOrderById(role: Role): List<UserAccount>
    fun findAllByOrderById(): List<UserAccount>
}
