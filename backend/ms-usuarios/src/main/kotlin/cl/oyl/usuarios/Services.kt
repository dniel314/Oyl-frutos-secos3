package cl.oyl.usuarios

import cl.oyl.common.error.ApiException
import cl.oyl.common.error.ConflictException
import cl.oyl.common.error.NotFoundException
import cl.oyl.common.security.Role
import cl.oyl.common.security.TokenService
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

data class AuthResult(val token: String, val user: UserAccount)

@Service
class AuthService(
    private val users: UserRepository,
    private val encoder: PasswordEncoder,
    private val tokens: TokenService,
) {
    @Transactional
    fun register(r: RegisterRequest): AuthResult {
        val alias = r.alias.trim().lowercase()
        val email = r.email.trim().lowercase()
        if (users.existsByAliasIgnoreCase(alias)) throw ConflictException("ALIAS_TAKEN", "El alias ya está en uso")
        if (users.existsByEmailIgnoreCase(email)) throw ConflictException("EMAIL_TAKEN", "El correo ya está registrado")
        val user = users.save(
            UserAccount(
                name = r.name.trim(), alias = alias, email = email, phone = normalizePhone(r.phone),
                address = r.address?.trim()?.ifBlank { null }, avatarId = r.avatarId,
                passwordHash = encoder.encode(r.password)!!, role = Role.CLIENTE,
            ),
        )
        return AuthResult(issue(user), user)
    }

    /** Alias o correo + contraseña + rol. Mensaje genérico ante cualquier fallo (no revela si existe la cuenta). */
    @Transactional(readOnly = true)
    fun login(r: LoginRequest): AuthResult {
        val login = r.login.trim()
        val user = (if ("@" in login) users.findByEmailIgnoreCase(login) else users.findByAliasIgnoreCase(login))
            ?.takeIf { it.role == r.role && encoder.matches(r.password, it.passwordHash) }
            ?: throw ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Usuario, contraseña o rol incorrectos")
        return AuthResult(issue(user), user)
    }

    private fun issue(u: UserAccount) = tokens.issue(u.id!!, u.role, u.alias, u.name)
}

@Service
class UserService(private val users: UserRepository) {
    @Transactional(readOnly = true)
    fun get(id: Long): UserAccount = users.findByIdOrNull(id) ?: throw NotFoundException("Usuario")

    @Transactional(readOnly = true)
    fun all(): List<UserAccount> = users.findAllByOrderById()

    @Transactional(readOnly = true)
    fun adminIds(): List<Long> = users.findAllByRoleOrderById(Role.ADMINISTRADOR).map { it.id!! }

    @Transactional
    fun update(id: Long, r: UpdateProfileRequest): UserAccount = get(id).apply {
        name = r.name.trim()
        phone = normalizePhone(r.phone)
        address = r.address?.trim()?.ifBlank { null }
        avatarId = r.avatarId
    }
}
