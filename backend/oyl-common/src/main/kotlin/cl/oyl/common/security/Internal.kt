package cl.oyl.common.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.security.MessageDigest
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/** Token compartido para llamadas servicio→servicio en las rutas /internal (el gateway nunca enruta esas rutas). */
@ConfigurationProperties("oyl.internal")
data class InternalProperties(val token: String = "")

const val INTERNAL_HEADER = "X-Internal-Token"

@Component
class InternalTokenFilter(private val props: InternalProperties, private val errors: JsonErrorWriter) : OncePerRequestFilter() {
    override fun shouldNotFilter(request: HttpServletRequest) = !request.requestURI.startsWith("/internal/")

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val given = request.getHeader(INTERNAL_HEADER) ?: ""
        val ok = props.token.isNotBlank() && MessageDigest.isEqual(given.toByteArray(), props.token.toByteArray())
        if (ok) chain.doFilter(request, response)
        else errors.write(response, HttpStatus.FORBIDDEN, "FORBIDDEN", "Llamada interna no autorizada")
    }
}
