package cl.oyl.usuarios

import com.jayway.jsonpath.JsonPath
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@PostgresTest
class UsuariosApiTest(@Autowired private val mvc: MockMvc) {

    private fun MockHttpServletRequestBuilder.json(body: String) = contentType(MediaType.APPLICATION_JSON).content(body)
    private fun MockHttpServletRequestBuilder.bearer(t: String) = header("Authorization", "Bearer $t")

    private fun register(alias: String, phone: String = "912345678"): String =
        JsonPath.read(
            mvc.perform(post("/api/v1/auth/register").json(
                """{"name":"Cliente $alias","alias":"$alias","email":"$alias@correo.cl","password":"clave1234","phone":"$phone"}""",
            )).andExpect(status().isCreated).andReturn().response.contentAsString,
            "$.token",
        )

    private fun login(login: String, password: String, role: String) =
        mvc.perform(post("/api/v1/auth/login").json("""{"login":"$login","password":"$password","role":"$role"}"""))

    @Test
    fun `registro publico devuelve token y usuario con telefono normalizado`() {
        mvc.perform(post("/api/v1/auth/register").json(
            """{"name":"Prueba Uno","alias":"Prueba1","email":"Prueba1@Correo.cl","password":"clave1234","phone":"+56911112222","address":"  "}""",
        ))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.token").isString)
            .andExpect(jsonPath("$.user.alias").value("prueba1"))
            .andExpect(jsonPath("$.user.email").value("prueba1@correo.cl"))
            .andExpect(jsonPath("$.user.phone").value("+56 9 1111 2222"))
            .andExpect(jsonPath("$.user.address").doesNotExist())
            .andExpect(jsonPath("$.user.role").value("CLIENTE"))
    }

    @Test
    fun `registro rechaza duplicados con codigo claro`() {
        register("ana")
        mvc.perform(post("/api/v1/auth/register").json("""{"name":"Otra","alias":"ANA","email":"otra@correo.cl","password":"clave1234","phone":"912345678"}"""))
            .andExpect(status().isConflict).andExpect(jsonPath("$.code").value("ALIAS_TAKEN"))
        mvc.perform(post("/api/v1/auth/register").json("""{"name":"Otra","alias":"otra","email":"ANA@correo.cl","password":"clave1234","phone":"912345678"}"""))
            .andExpect(status().isConflict).andExpect(jsonPath("$.code").value("EMAIL_TAKEN"))
    }

    @Test
    fun `validacion y json mal formado devuelven 400 con cuerpo (nunca 401 vacio)`() {
        mvc.perform(post("/api/v1/auth/register").json("""{"name":"X","alias":"a","email":"malo","password":"12345678","phone":"123"}"""))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.details.alias").exists())
            .andExpect(jsonPath("$.details.email").exists())
            .andExpect(jsonPath("$.details.password").exists())
            .andExpect(jsonPath("$.details.phone").exists())
        mvc.perform(post("/api/v1/auth/register").json("""{"name":"Prueba Uno","alias":"prueba1"""))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.TEXT_PLAIN).content("hola"))
            .andExpect(status().isUnsupportedMediaType).andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"))
        mvc.perform(get("/api/v1/auth/register"))
            .andExpect(status().isUnauthorized).andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
    }

    @Test
    fun `login por alias o correo y con rol`() {
        register("beto")
        login("beto", "clave1234", "CLIENTE").andExpect(status().isOk).andExpect(jsonPath("$.user.alias").value("beto"))
        login("BETO@correo.cl", "clave1234", "CLIENTE").andExpect(status().isOk)
        login("beto", "otra-clave1", "CLIENTE").andExpect(status().isUnauthorized).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
        login("beto", "clave1234", "ADMINISTRADOR").andExpect(status().isUnauthorized)
        login("nadie", "clave1234", "CLIENTE").andExpect(status().isUnauthorized)
        login("admin", "AdminTest123", "ADMINISTRADOR").andExpect(status().isOk).andExpect(jsonPath("$.user.role").value("ADMINISTRADOR"))
        // Sin rol en el cuerpo se asume CLIENTE.
        mvc.perform(post("/api/v1/auth/login").json("""{"login":"beto","password":"clave1234"}""")).andExpect(status().isOk)
    }

    @Test
    fun `perfil propio y listado solo admin`() {
        val token = register("caro")
        mvc.perform(get("/api/v1/users/me")).andExpect(status().isUnauthorized).andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
        mvc.perform(get("/api/v1/users/me").bearer("token-falso")).andExpect(status().isUnauthorized).andExpect(jsonPath("$.code").value("INVALID_TOKEN"))
        mvc.perform(get("/api/v1/users/me").bearer(token)).andExpect(status().isOk).andExpect(jsonPath("$.alias").value("caro"))
        mvc.perform(put("/api/v1/users/me").bearer(token).json("""{"name":"Carolina","phone":"9 8765 4321","address":"Av. Siempre Viva 123","avatarId":3}"""))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value("Carolina"))
            .andExpect(jsonPath("$.phone").value("+56 9 8765 4321"))
            .andExpect(jsonPath("$.avatarId").value(3))
        mvc.perform(get("/api/v1/users").bearer(token)).andExpect(status().isForbidden).andExpect(jsonPath("$.code").value("FORBIDDEN"))
        val admin: String = JsonPath.read(login("admin", "AdminTest123", "ADMINISTRADOR").andReturn().response.contentAsString, "$.token")
        mvc.perform(get("/api/v1/users").bearer(admin)).andExpect(status().isOk).andExpect(jsonPath("$[?(@.alias == 'caro')]", hasSize<Any>(1)))
    }

    @Test
    fun `endpoints internos exigen token compartido`() {
        val token = register("dani")
        val id: Int = JsonPath.read(mvc.perform(get("/api/v1/users/me").bearer(token)).andReturn().response.contentAsString, "$.id")
        mvc.perform(get("/internal/users/admins")).andExpect(status().isForbidden)
        mvc.perform(get("/internal/users/admins").header("X-Internal-Token", "malo")).andExpect(status().isForbidden)
        mvc.perform(get("/internal/users/admins").header("X-Internal-Token", "test-internal-token"))
            .andExpect(status().isOk).andExpect(jsonPath("$", hasSize<Any>(1)))
        mvc.perform(get("/internal/users/$id").header("X-Internal-Token", "test-internal-token"))
            .andExpect(status().isOk).andExpect(jsonPath("$.alias").value("dani"))
        mvc.perform(get("/internal/users/999").header("X-Internal-Token", "test-internal-token"))
            .andExpect(status().isNotFound).andExpect(jsonPath("$.code").value("NOT_FOUND"))
        mvc.perform(get("/actuator/health")).andExpect(status().isOk)
    }
}
