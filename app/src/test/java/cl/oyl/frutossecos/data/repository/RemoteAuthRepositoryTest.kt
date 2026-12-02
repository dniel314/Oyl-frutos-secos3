package cl.oyl.frutossecos.data.repository

import cl.oyl.frutossecos.data.local.DbTestBase
import cl.oyl.frutossecos.data.local.seed.SeedData
import cl.oyl.frutossecos.data.remote.RemoteServiceFactory
import cl.oyl.frutossecos.data.remote.api.CoreApi
import cl.oyl.frutossecos.data.remote.dto.AuthResponseDto
import cl.oyl.frutossecos.data.remote.dto.CoreUserDto
import cl.oyl.frutossecos.data.remote.interceptor.TokenHolder
import cl.oyl.frutossecos.data.repository.local.LocalAuthRepository
import cl.oyl.frutossecos.data.repository.remote.RemoteAuthRepository
import cl.oyl.frutossecos.domain.logic.RegisterForm
import cl.oyl.frutossecos.domain.model.Role
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
class RemoteAuthRepositoryTest : DbTestBase() {
    private val tokens = TokenHolder()
    private val core = mockk<CoreApi>()
    private val factory = mockk<RemoteServiceFactory>(relaxed = true)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val form = RegisterForm("Ana Pérez", "ana", "Ana@Correo.cl", "clave1234", "+56 9 1111 2222", "")

    @Before
    fun stubFactory() {
        every { factory.core } returns core
        every { factory.usuarios } returns mockk(relaxed = true)
    }

    private fun repo() = RemoteAuthRepository(
        db, factory, tokens, LocalAuthRepository(db, tokens), scope,
    )

    private fun anaDto() = CoreUserDto(
        id = 10L, name = "Ana Pérez", alias = "ana", email = "ana@correo.cl",
        phone = "+56 9 1111 2222", role = "CLIENTE",
    )

    @Test
    fun registro_offline_falla_y_no_crea_usuario() = runTest {
        coEvery { core.register(any()) } throws IOException("offline")
        val r = repo()
        try {
            r.register(form, avatarId = 0)
            fail("el registro sin servidor debió fallar")
        } catch (e: AuthException) {
            assertEquals(AuthError.CONNECTION, e.error)
        }
        assertNull(db.userDao().findByAlias("ana"))
        assertNull(db.userDao().findByEmail("ana@correo.cl"))
        assertNull(r.currentSession())
    }

    @Test
    fun login_offline_de_usuario_no_sincronizado_falla() = runTest {
        seed()
        LocalAuthRepository(db, tokens).register(form, null)
        tokens.token = null
        db.sessionDao().clear()
        assertFalse(db.userDao().findByAlias("admin")!!.backendSynced)
        assertFalse(db.userDao().findByAlias("ana")!!.backendSynced)

        coEvery { core.login(any()) } throws IOException("offline")
        val r = repo()
        try {
            r.login("admin", SeedData.DEMO_ADMIN_PASSWORD, Role.ADMINISTRADOR)
            fail("el admin sembrado no debe entrar offline")
        } catch (e: AuthException) {
            assertEquals(AuthError.CONNECTION, e.error)
        }
        try {
            r.login("ana", "clave1234", Role.CLIENTE)
            fail("una cuenta solo local no debe entrar offline")
        } catch (e: AuthException) {
            assertEquals(AuthError.CONNECTION, e.error)
        }
        assertNull(r.currentSession())
    }

    @Test
    fun login_offline_de_usuario_sincronizado_funciona() = runTest {
        coEvery { core.login(any()) } returns Response.success(
            AuthResponseDto(token = "jwt-1", user = anaDto()),
        )
        val r = repo()
        val online = r.login("ana", "clave1234", Role.CLIENTE)
        assertEquals("ana", online.alias)
        assertTrue(db.userDao().findByAlias("ana")!!.backendSynced)
        r.logout()
        assertNull(r.currentSession())

        coEvery { core.login(any()) } throws IOException("offline")
        val offline = r.login("ana", "clave1234", Role.CLIENTE)
        assertEquals(online.id, offline.id)
        assertNotNull(r.currentSession())
        assertEquals(online.id, r.currentSession()?.userId)

        try {
            r.logout()
            r.login("ana", "claveIncorrecta", Role.CLIENTE)
            fail("contraseña incorrecta debe fallar también offline")
        } catch (e: AuthException) {
            assertEquals(AuthError.INVALID_CREDENTIALS, e.error)
        }
    }
}
