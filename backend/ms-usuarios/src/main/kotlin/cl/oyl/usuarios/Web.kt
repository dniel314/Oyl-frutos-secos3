package cl.oyl.usuarios

import cl.oyl.common.security.CurrentUser
import cl.oyl.common.security.OylSecurity
import jakarta.validation.Valid
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Configuration
class SecurityConfig {
    @Bean fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()

    @Bean
    fun filterChain(http: HttpSecurity, oyl: OylSecurity): SecurityFilterChain = oyl.build(http) {
        // Registro y login SIEMPRE públicos (antes un error interno los convertía en 401 vacío).
        it.requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login").permitAll()
        it.requestMatchers(HttpMethod.GET, "/api/v1/users").hasRole("ADMINISTRADOR")
    }
}

@RestController
@RequestMapping("/api/v1/auth")
class AuthController(private val auth: AuthService) {
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    fun register(@Valid @RequestBody r: RegisterRequest) = auth.register(r).let { AuthResponse(it.token, it.user.toDto()) }

    @PostMapping("/login")
    fun login(@Valid @RequestBody r: LoginRequest) = auth.login(r).let { AuthResponse(it.token, it.user.toDto()) }
}

@RestController
@RequestMapping("/api/v1/users")
class UserController(private val users: UserService) {
    @GetMapping fun list() = users.all().map { it.toDto() }

    @GetMapping("/me") fun me() = users.get(CurrentUser.get().id).toDto()

    @PutMapping("/me") fun update(@Valid @RequestBody r: UpdateProfileRequest) = users.update(CurrentUser.get().id, r).toDto()
}

/** Consultas servicio→servicio (protegidas con X-Internal-Token; el gateway no las expone). */
@RestController
@RequestMapping("/internal/users")
class InternalUserController(private val users: UserService) {
    @GetMapping("/admins") fun admins() = users.adminIds()

    @GetMapping("/{id}") fun get(@PathVariable id: Long) = users.get(id).toDto()
}
