package cl.oyl.usuarios

import cl.oyl.common.security.Role
import kotlin.test.Test
import kotlin.test.assertEquals
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.springframework.boot.DefaultApplicationArguments
import org.springframework.security.crypto.password.PasswordEncoder

class UnitTest {
    @Test
    fun `normaliza telefonos chilenos`() {
        assertEquals("+56 9 1234 5678", normalizePhone("912345678"))
        assertEquals("+56 9 1234 5678", normalizePhone("+56 9 1234 5678"))
        assertEquals("+56 9 1234 5678", normalizePhone("56-9-1234-5678"))
    }

    @Test
    fun `seeder no crea admin sin clave ni si esta desactivado`() {
        val repo = mock<UserRepository>()
        val enc = mock<PasswordEncoder>()
        AdminSeeder(repo, enc, "", true).run(DefaultApplicationArguments())
        AdminSeeder(repo, enc, "x", false).run(DefaultApplicationArguments())
        verify(repo, never()).save(any<UserAccount>())
        whenever(repo.existsByAliasIgnoreCase("admin")).thenReturn(true)
        AdminSeeder(repo, enc, "x", true).run(DefaultApplicationArguments())
        verify(repo, never()).save(any<UserAccount>())
        assertEquals(Role.CLIENTE, LoginRequest("a", "b").role)
    }
}
