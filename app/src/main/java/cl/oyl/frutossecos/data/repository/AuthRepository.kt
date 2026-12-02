package cl.oyl.frutossecos.data.repository

import cl.oyl.frutossecos.domain.logic.RegisterForm
import cl.oyl.frutossecos.domain.model.Role
import cl.oyl.frutossecos.domain.model.Session
import cl.oyl.frutossecos.domain.model.User
import kotlinx.coroutines.flow.Flow

/** Sesión y autenticación. En modo remoto, registro y login siempre exigen el backend. */
interface AuthRepository {
    val session: Flow<Session?>
    /** Registra un Cliente e inicia sesión. Lanza [AuthException] si alias/correo ya existen o no hay conexión. */
    suspend fun register(form: RegisterForm, avatarId: Int?): User
    /** Lanza [AuthException] (credenciales, validación, servidor o sin conexión). En modo remoto no hay login offline. */
    suspend fun login(login: String, password: String, role: Role): User
    suspend fun currentSession(): Session?
    suspend fun logout()
}
