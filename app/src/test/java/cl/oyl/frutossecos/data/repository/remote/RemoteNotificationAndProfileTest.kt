package cl.oyl.frutossecos.data.repository.remote

import cl.oyl.frutossecos.core.notifications.SystemNotifier
import cl.oyl.frutossecos.data.local.entity.SessionEntity
import cl.oyl.frutossecos.data.remote.ApiException
import cl.oyl.frutossecos.data.remote.Fixtures
import cl.oyl.frutossecos.data.remote.RemoteTestBase
import cl.oyl.frutossecos.data.repository.local.NotificationPublisher
import cl.oyl.frutossecos.domain.model.Role
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RemoteNotificationAndProfileTest : RemoteTestBase() {
    private val notifier = mockk<SystemNotifier>(relaxed = true)
    private fun notifications() = RemoteNotificationRepository(db, api, NotificationPublisher(db, notifier))

    @Test fun bandeja_se_reemplaza_y_solo_avisa_los_nuevos() = runTest {
        val user = newClient("ana")
        db.sessionDao().save(SessionEntity(userId = user, role = Role.CLIENTE, token = "jwt", loggedAt = 1))
        val r = notifications()
        enqueue(200, "[${Fixtures.notification(1)},${Fixtures.notification(2, read = true)}]")
        r.refresh(user)
        assertEquals(2, r.observe(user).first().size)
        assertEquals(1, r.observeUnreadCount(user).first())
        verify(exactly = 0) { notifier.show(any(), any(), any(), any()) } // primera descarga: sin avisos del sistema

        enqueue(200, "[${Fixtures.notification(2, read = true)},${Fixtures.notification(3)}]")
        r.refresh(user)
        assertEquals(listOf(2L, 3L), r.observe(user).first().map { it.id }.sorted())
        verify(exactly = 1) { notifier.show(3, "Aviso 3", "m", "orders?id=1") }

        enqueue(204)
        r.markRead(user, 3)
        assertEquals("/api/v1/notifications/3/read", take().let { take() }.let { take() }.path)
        enqueue(204)
        r.markAllRead(user)
        assertEquals(0, r.observeUnreadCount(user).first())
    }

    @Test fun marcar_leido_sin_red_falla_y_no_cambia_la_bandeja() = runTest {
        val user = newClient("ana")
        val r = notifications()
        enqueue(200, "[${Fixtures.notification(1)}]")
        r.refresh(user)
        goOffline()
        try { r.markRead(user, 1); fail() } catch (e: ApiException) { assertTrue(e.isConnectivity) }
        assertEquals(1, r.observeUnreadCount(user).first())
    }

    @Test fun perfil_se_guarda_en_el_backend_y_lo_local_no_viaja() = runTest {
        enqueue(200, Fixtures.auth(id = 10))
        RemoteAuthRepository(db, api, tokens).login("ana", "clave1234", Role.CLIENTE)
        take()
        val profile = RemoteProfileRepository(db, api)
        val user = profile.observeUser(10).first()!!

        enqueue(200, Fixtures.user(id = 10, address = "Av. Siempre Viva 742"))
        profile.update(user.copy(address = " Av. Siempre Viva 742 "))
        val put = take()
        assertEquals("PUT", put.method)
        assertEquals("/api/v1/users/me", put.path)
        assertTrue(put.bodyText.contains("\"address\":\"Av. Siempre Viva 742\""))
        assertEquals("Av. Siempre Viva 742", profile.observeUser(10).first()!!.address)

        profile.update(profile.observeUser(10).first()!!.copy(notificationsEnabled = false))
        assertEquals(2, server.requestCount) // solo preferencias locales: sin llamada
        assertFalse(profile.observeUser(10).first()!!.notificationsEnabled)

        error(400, "VALIDATION_ERROR", "Datos inválidos", """{"phone":"El teléfono debe tener 9 dígitos (ej: +56 9 1234 5678)"}""")
        try { profile.update(user.copy(phone = "123")); fail() } catch (e: ApiException) { assertEquals(400, e.httpCode) }

        enqueue(200, Fixtures.user(id = 10, address = "Otra 1"))
        profile.refresh()
        assertEquals("Otra 1", profile.observeUser(10).first()!!.address)
        profile.update(user.copy(id = 12345)) // usuario inexistente: no hace nada
    }
}
