package cl.oyl.common.security

import cl.oyl.common.error.ErrorResponse
import com.nimbusds.jose.jwk.source.ImmutableSecret
import jakarta.servlet.http.HttpServletResponse
import java.time.Duration
import java.time.Instant
import javax.crypto.spec.SecretKeySpec
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.jose.jws.MacAlgorithm
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.JwtEncoderParameters
import org.springframework.security.oauth2.jwt.JwsHeader
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.security.web.SecurityFilterChain
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/** Roles del sistema (mismos nombres que usa la app). */
enum class Role { CLIENTE, ADMINISTRADOR }

/** Secreto HMAC compartido por todos los microservicios: ms-usuarios firma, el resto valida. */
@ConfigurationProperties("oyl.jwt")
data class JwtProperties(val secret: String, val ttlHours: Long = 12) {
    init { require(secret.length >= 32) { "oyl.jwt.secret (OYL_JWT_SECRET) debe tener al menos 32 caracteres" } }
}

/** Usuario autenticado del request actual, leído del JWT. */
data class CurrentUser(val id: Long, val role: Role, val alias: String, val name: String) {
    val isAdmin get() = role == Role.ADMINISTRADOR

    companion object {
        fun get(): CurrentUser = from(SecurityContextHolder.getContext().authentication as JwtAuthenticationToken)

        fun from(auth: JwtAuthenticationToken): CurrentUser {
            val t = auth.token
            return CurrentUser(
                t.subject!!.toLong(),
                Role.valueOf(t.getClaimAsString("role")!!),
                t.getClaimAsString("alias") ?: "",
                t.getClaimAsString("name") ?: "",
            )
        }
    }
}

/** Emite tokens (solo lo usa ms-usuarios, pero vive aquí para que todos compartan las mismas claims). */
@Component
class TokenService(private val encoder: JwtEncoder, private val props: JwtProperties) {
    fun issue(id: Long, role: Role, alias: String, name: String): String {
        val now = Instant.now()
        val claims = JwtClaimsSet.builder()
            .issuer(ISSUER)
            .subject(id.toString())
            .issuedAt(now)
            .expiresAt(now.plus(Duration.ofHours(props.ttlHours)))
            .claim("role", role.name)
            .claim("alias", alias)
            .claim("name", name)
            .build()
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).tokenValue
    }

    companion object { const val ISSUER = "oyl-backend" }
}

/** Escribe errores de seguridad como JSON `{code, message}` (nunca un 401/403 con cuerpo vacío). */
@Component
class JsonErrorWriter(private val mapper: JsonMapper) {
    fun write(response: HttpServletResponse, status: HttpStatus, code: String, message: String) {
        response.status = status.value()
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.characterEncoding = "UTF-8"
        response.writer.write(mapper.writeValueAsString(ErrorResponse(code, message)))
    }
}

@Configuration
@EnableMethodSecurity
@EnableConfigurationProperties(JwtProperties::class, InternalProperties::class)
class CommonSecurityConfig(private val props: JwtProperties) {
    private val key get() = SecretKeySpec(props.secret.toByteArray(), "HmacSHA256")

    @Bean fun jwtEncoder(): JwtEncoder = NimbusJwtEncoder(ImmutableSecret(key))

    @Bean fun jwtDecoder(): JwtDecoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build()
}

typealias AuthRules = AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry

/**
 * Configuración base que comparten todos los microservicios. Cada servicio solo declara sus reglas:
 * `oylSecurity.build(http) { it.requestMatchers(...).permitAll() }`.
 */
@Component
class OylSecurity(private val errors: JsonErrorWriter) {
    fun build(http: HttpSecurity, rules: (AuthRules) -> Unit): SecurityFilterChain {
        http
            .csrf { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests {
                it.requestMatchers("/error", "/actuator/health", "/actuator/health/**", "/actuator/info", "/internal/**").permitAll()
                rules(it)
                it.anyRequest().authenticated()
            }
            .exceptionHandling { ex ->
                ex.authenticationEntryPoint { _, res, _ -> errors.write(res, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Debes iniciar sesión") }
                ex.accessDeniedHandler { _, res, _ -> errors.write(res, HttpStatus.FORBIDDEN, "FORBIDDEN", "No tienes permiso para este recurso") }
            }
            .oauth2ResourceServer { rs ->
                rs.jwt { it.jwtAuthenticationConverter(::toAuthentication) }
                rs.authenticationEntryPoint { _, res, _ -> errors.write(res, HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "Sesión inválida o expirada") }
            }
        return http.build()
    }

    companion object {
        fun toAuthentication(jwt: Jwt): AbstractAuthenticationToken {
            val role = jwt.getClaimAsString("role")
            return JwtAuthenticationToken(jwt, listOfNotNull(role?.let { SimpleGrantedAuthority("ROLE_$it") }), jwt.subject!!)
        }
    }
}
