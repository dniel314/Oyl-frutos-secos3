package cl.oyl.frutossecos.data.repository.remote

import cl.oyl.frutossecos.data.remote.Fixtures
import cl.oyl.frutossecos.data.remote.RemoteTestBase
import cl.oyl.frutossecos.data.repository.AuthError
import cl.oyl.frutossecos.data.repository.AuthException
import cl.oyl.frutossecos.domain.logic.RegisterForm
import cl.oyl.frutossecos.domain.model.Role
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RemoteAuthRepositoryTest : RemoteTestBase() {
    private val form = RegisterForm("Ana Pérez", "ana", "Ana@Correo.cl", "clave1234", "912345678", "")
    private fun repo() = RemoteAuthRepository(db, api, tokens)

    private suspend fun authError(block: suspend () -> Unit): AuthException {
        try { block() } catch (e: AuthException) { return e }
        fail("se esperaba AuthException"); throw IllegalStateException()
    }

    @Test fun registro_exitoso_usa_id_del_servidor_guarda_jwt_y_queda_sincronizado() = runTest {
        seed()
        enqueue(201, Fixtures.auth(id = 10))
        val r = repo()
        val user = r.register(form, avatarId = 2)
        val req = take()
        assertEquals("/api/v1/auth/register", req.path)
        assertTrue(req.bodyText.contains("\"email\":\"ana@correo.cl\""))
        assertTrue(req.bodyText.contains("\"phone\":\"912345678\""))
        assertEquals(10L, user.id)
        assertEquals("jwt-10", tokens.token)
        assertEquals("jwt-10", r.session.first()?.token)
        assertEquals(10L, r.currentSession()?.userId)
        val stored = db.userDao().getById(10)!!
        assertTrue(stored.backendSynced)
        assertFalse(stored.passwordHash.isBlank())
    }

    @Test fun registro_traduce_errores_del_backend_y_sin_red_no_crea_cuenta() = runTest {
        val r = repo()
        error(409, "ALIAS_TAKEN", "El alias ya está en uso")
        assertEquals(AuthError.ALIAS_TAKEN, authError { r.register(form, null) }.error)
        error(409, "EMAIL_TAKEN", "El correo ya está registrado")
        assertEquals(AuthError.EMAIL_TAKEN, authError { r.register(form, null) }.error)
        error(400, "VALIDATION_ERROR", "Datos inválidos", """{"password":"La contraseña debe incluir al menos una letra y un número"}""")
        val v = authError { r.register(form, null) }
        assertEquals(AuthError.VALIDATION, v.error)
        assertEquals("La contraseña debe incluir al menos una letra y un número", v.detail)
        error(500, "INTERNAL_ERROR", "Error interno del servidor")
        val s = authError { r.register(form, null) }
        assertEquals(AuthError.SERVER, s.error)
        assertEquals("Error interno del servidor", s.detail)
        goOffline()
        assertEquals(AuthError.CONNECTION, authError { r.register(form, null) }.error)
        assertNull(db.userDao().findByAlias("ana"))
        assertNull(r.currentSession())
    }

    @Test fun login_envia_login_password_role_y_reemplaza_la_copia_local_del_admin() = runTest {
        seed() // admin local sembrado (id 1, sin sincronizar)
        enqueue(200, Fixtures.auth(id = 7, alias = "admin", role = "ADMINISTRADOR"))
        val user = repo().login(" admin ", "secreto1", Role.ADMINISTRADOR)
        val body = take().bodyText
        assertTrue(body.contains("\"login\":\"admin\""))
        assertTrue(body.contains("\"role\":\"ADMINISTRADOR\""))
        assertEquals(7L, user.id)
        assertEquals(Role.ADMINISTRADOR, user.role)
        assertNull("la fila local duplicada se reemplaza por la del servidor", db.userDao().getById(1))
    }

    @Test fun login_con_errores_http_nunca_dice_sin_conexion() = runTest {
        val r = repo()
        error(401, "INVALID_CREDENTIALS", "Usuario, contraseña o rol incorrectos")
        assertEquals(AuthError.INVALID_CREDENTIALS, authError { r.login("ana", "x", Role.CLIENTE) }.error)
        enqueue(401) // 401 sin cuerpo
        assertEquals(AuthError.INVALID_CREDENTIALS, authError { r.login("ana", "x", Role.CLIENTE) }.error)
        error(503, "SERVICE_UNAVAILABLE", "El microservicio no está disponible")
        val e = authError { r.login("ana", "x", Role.CLIENTE) }
        assertEquals(AuthError.SERVER, e.error)
        assertEquals("El microservicio no está disponible", e.detail)
        enqueue(200, Fixtures.auth(role = "ADMINISTRADOR"))
        assertEquals(AuthError.INVALID_CREDENTIALS, authError { r.login("ana", "x", Role.CLIENTE) }.error)
    }

    @Test fun sin_red_el_login_falla_con_sin_conexion_y_no_crea_sesion() = runTest {
        val r = repo()
        enqueue(200, Fixtures.auth(id = 10))
        r.login("ana", "clave1234", Role.CLIENTE)
        assertEquals(10L, r.currentSession()?.userId)
        r.logout()
        assertNull(tokens.token)
        assertNull(r.currentSession())

        goOffline()
        assertEquals(AuthError.CONNECTION, authError { r.login("ana", "clave1234", Role.CLIENTE) }.error)
        assertNull("sin red no se crea sesión, aunque la cuenta ya estuviera sincronizada", r.currentSession())
        assertNull(tokens.token)
    }

    @Test fun sesion_ya_guardada_se_restaura_al_reabrir_sin_pasar_por_login() = runTest {
        val r = repo()
        enqueue(200, Fixtures.auth(id = 10))
        r.login("ana", "clave1234", Role.CLIENTE)
        // Simula reabrir la app: hay sesión en Room, no se llama a login.
        goOffline()
        val restored = r.currentSession()
        assertEquals(10L, restored?.userId)
        assertEquals("jwt-10", restored?.token)
        assertEquals("jwt-10", tokens.token)
    }

    @Test fun relogin_conserva_datos_solo_locales() = runTest {
        val r = repo()
        enqueue(200, Fixtures.auth(id = 10))
        r.login("ana", "clave1234", Role.CLIENTE)
        val u = db.userDao().getById(10)!!
        db.userDao().update(u.copy(avatarUri = "content://foto", notificationsEnabled = false))
        enqueue(200, Fixtures.auth(id = 10))
        r.login("ana", "clave1234", Role.CLIENTE)
        val again = db.userDao().getById(10)!!
        assertEquals("content://foto", again.avatarUri)
        assertFalse(again.notificationsEnabled)
    }
}
