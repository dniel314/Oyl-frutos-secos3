package cl.oyl.common

import cl.oyl.common.error.ConflictException
import cl.oyl.common.error.ForbiddenException
import cl.oyl.common.error.JsonErrorController
import cl.oyl.common.security.CurrentUser
import cl.oyl.common.security.OylSecurity
import cl.oyl.common.security.Role
import cl.oyl.common.security.TokenService
import jakarta.servlet.RequestDispatcher
import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@SpringBootApplication
class TestApp {
    @Bean fun chain(http: HttpSecurity, oyl: OylSecurity): SecurityFilterChain = oyl.build(http) {
        it.requestMatchers("/public/**").permitAll()
    }
}

data class Body(@field:Min(value = 1, message = "mínimo 1") val n: Int)

@RestController
class TestController {
    @GetMapping("/public/conflict") fun conflict(): String = throw ConflictException("DUP", "Duplicado", listOf(1))
    @GetMapping("/public/forbidden") fun forbidden(): String = throw ForbiddenException()
    @PostMapping("/public/body") fun body(@Valid @RequestBody b: Body) = b
    @GetMapping("/public/num/{n}") fun num(@PathVariable n: Int) = n
    @GetMapping("/public/param") fun param(@RequestParam q: String) = q
    @GetMapping("/public/integrity") fun integrity(): String = throw DataIntegrityViolationException("dup")
    @GetMapping("/public/boom") fun boom(): String = throw IllegalStateException("boom")
    @GetMapping("/me") fun me() = CurrentUser.get().also { check(!it.isAdmin) }
    @PreAuthorize("hasRole('ADMINISTRADOR')") @GetMapping("/admin") fun admin() = "ok"
    @GetMapping("/internal/ping") fun ping() = "pong"
}

@SpringBootTest(classes = [TestApp::class])
@AutoConfigureMockMvc
class CommonWebTest(@Autowired private val mvc: MockMvc, @Autowired private val tokens: TokenService, @Autowired private val decoder: JwtDecoder) {
    private fun MockHttpServletRequestBuilder.json(body: String) = contentType(MediaType.APPLICATION_JSON).content(body)
    private fun MockHttpServletRequestBuilder.bearer(t: String) = header("Authorization", "Bearer $t")
    private val client by lazy { tokens.issue(7, Role.CLIENTE, "ana", "Ana") }

    @Test
    fun `excepciones se convierten en json code-message`() {
        mvc.perform(get("/public/conflict")).andExpect(status().isConflict).andExpect(jsonPath("$.code").value("DUP")).andExpect(jsonPath("$.details[0]").value(1))
        mvc.perform(get("/public/forbidden")).andExpect(status().isForbidden).andExpect(jsonPath("$.code").value("FORBIDDEN"))
        mvc.perform(post("/public/body").json("""{"n":0}""")).andExpect(status().isBadRequest).andExpect(jsonPath("$.details.n").value("mínimo 1"))
        mvc.perform(post("/public/body").json("""{"n":""")).andExpect(status().isBadRequest).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
        mvc.perform(post("/public/body").contentType(MediaType.TEXT_PLAIN).content("x")).andExpect(status().isUnsupportedMediaType)
        mvc.perform(delete("/public/body")).andExpect(status().isMethodNotAllowed).andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
        mvc.perform(get("/public/num/abc")).andExpect(status().isBadRequest).andExpect(jsonPath("$.code").value("BAD_REQUEST"))
        mvc.perform(get("/public/param")).andExpect(status().isBadRequest)
        mvc.perform(get("/public/integrity")).andExpect(status().isConflict).andExpect(jsonPath("$.code").value("CONFLICT"))
        mvc.perform(get("/public/boom")).andExpect(status().isInternalServerError).andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
        mvc.perform(get("/public/nada")).andExpect(status().isNotFound).andExpect(jsonPath("$.code").value("NOT_FOUND"))
    }

    @Test
    fun `seguridad jwt devuelve json y expone el usuario actual`() {
        mvc.perform(get("/me")).andExpect(status().isUnauthorized).andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
        mvc.perform(get("/me").bearer("x.y.z")).andExpect(status().isUnauthorized).andExpect(jsonPath("$.code").value("INVALID_TOKEN"))
        mvc.perform(get("/me").bearer(client)).andExpect(status().isOk).andExpect(jsonPath("$.id").value(7)).andExpect(jsonPath("$.name").value("Ana"))
            .andExpect(jsonPath("$.role").value("CLIENTE"))
        mvc.perform(get("/admin").bearer(client)).andExpect(status().isForbidden).andExpect(jsonPath("$.code").value("FORBIDDEN"))
        mvc.perform(get("/admin").bearer(tokens.issue(1, Role.ADMINISTRADOR, "admin", "Admin"))).andExpect(status().isOk)
        val jwt = decoder.decode(client)
        assertEquals("oyl-backend", jwt.getClaimAsString("iss"))
        assertEquals("CLIENTE", jwt.getClaimAsString("role"))
    }

    @Test
    fun `ruta interna exige token y error controller responde json`() {
        mvc.perform(get("/internal/ping")).andExpect(status().isForbidden).andExpect(jsonPath("$.code").value("FORBIDDEN"))
        mvc.perform(get("/internal/ping").header("X-Internal-Token", "test-internal-token")).andExpect(status().isOk)
        mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 404)).andExpect(status().isNotFound).andExpect(jsonPath("$.code").value("NOT_FOUND"))
        mvc.perform(get("/error")).andExpect(status().isInternalServerError).andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
        mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 999)).andExpect(status().isInternalServerError)
    }

    @Test
    fun `codigos y mensajes del error controller`() {
        mapOf(
            HttpStatus.UNAUTHORIZED to "UNAUTHORIZED", HttpStatus.FORBIDDEN to "FORBIDDEN", HttpStatus.NOT_FOUND to "NOT_FOUND",
            HttpStatus.BAD_REQUEST to "BAD_REQUEST", HttpStatus.BAD_GATEWAY to "INTERNAL_ERROR", HttpStatus.CONFLICT to "CONFLICT",
        ).forEach { (s, c) ->
            assertEquals(c, JsonErrorController.codeFor(s))
            kotlin.test.assertTrue(JsonErrorController.messageFor(s).isNotBlank())
        }
    }
}
