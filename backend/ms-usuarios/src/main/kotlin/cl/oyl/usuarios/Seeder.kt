package cl.oyl.usuarios

import cl.oyl.common.security.Role
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/** Crea el administrador demo (alias `admin`) una sola vez. La clave viene de OYL_ADMIN_PASSWORD (.env). */
@Component
class AdminSeeder(
    private val users: UserRepository,
    private val encoder: PasswordEncoder,
    @Value("\${oyl.demo-admin-password}") private val adminPassword: String,
    @Value("\${oyl.demo-seed:true}") private val demoSeed: Boolean,
) : ApplicationRunner {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    override fun run(args: ApplicationArguments) {
        if (!demoSeed || users.existsByAliasIgnoreCase("admin")) return
        if (adminPassword.isBlank()) {
            log.warn("OYL_ADMIN_PASSWORD vacío: no se crea el administrador demo")
            return
        }
        users.save(
            UserAccount("Administrador", "admin", "admin@admin.cl", "+56 9 1234 1234", "Santiago", null,
                encoder.encode(adminPassword)!!, Role.ADMINISTRADOR),
        )
        log.info("Administrador demo creado (alias admin)")
    }
}
